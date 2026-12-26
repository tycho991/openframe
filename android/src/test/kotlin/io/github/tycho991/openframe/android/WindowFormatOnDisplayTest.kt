package io.github.tycho991.openframe.android

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Looper
import io.github.tycho991.openframe.core.FrameCore
import io.github.tycho991.openframe.core.library.PixelSize
import io.github.tycho991.openframe.core.settings.Orientation
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/**
 * Spec `slideshow-display`, "Format the system keeps" (design decision 2 of `render-for-window-size`). Robolectric does
 * not turn the window when the display asks for another orientation, which is what a large screen of Android 16 does:
 * the window stays in landscape (`land`) while `portrait` is configured. The light core has a screen of 1024 × 600.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "land")
class WindowFormatOnDisplayTest {
    private val app = RuntimeEnvironment.getApplication() as FrameApp
    private lateinit var core: FrameCore

    private val landscape = PixelSize(1024, 600)
    private val portrait = PixelSize(600, 1024)

    @After
    fun stop() {
        if (::core.isInitialized) runBlocking { core.stop() }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun waitFor(
        message: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + 5000
        while (!condition()) {
            assertTrue("Timed out: $message", System.currentTimeMillis() < deadline)
            idle()
            Thread.sleep(20)
        }
    }

    /** A display on a core whose stored settings say `portrait`, attached and asking the system for portrait. */
    private fun portraitDisplay(): ActivityController<DisplayActivity> {
        val dir = File(app.cacheDir, "window-core-${System.nanoTime()}")
        File(dir, "state").mkdirs()
        File(dir, "state/settings.json").writeText("""{"values":{"orientation":"portrait"}}""")
        core = TestCore.create(dir)
        app.coreFactory = { core }
        runBlocking { core.start() }
        assertEquals(Orientation.PORTRAIT, core.settings.settings.value.orientation)
        val service = Robolectric.buildService(FrameService::class.java).create().get()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, FrameService::class.java), service.onBind(null))
        val controller = Robolectric.buildActivity(DisplayActivity::class.java).setup()
        waitFor("portrait requested") { controller.get().requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT }
        return controller
    }

    @Test
    fun `A window kept in landscape while portrait is configured is reported after the settle time`() {
        portraitDisplay()
        assertEquals(Orientation.PORTRAIT, core.shownOrientation.value)
        assertEquals("a rotation may still be under way", portrait, core.shownScreen())
        idleFor(1_500)
        assertEquals(portrait, core.shownScreen())
        idleFor(600)
        assertEquals("the window has kept landscape for 2 s", landscape, core.shownScreen())
        waitFor("shown orientation") { core.shownOrientation.value == Orientation.LANDSCAPE }
    }

    @Test
    fun `A stopped display reports nothing`() {
        val controller = portraitDisplay()
        controller.pause().stop()
        idleFor(3_000)
        assertEquals("the display is off: the configured orientation applies", portrait, core.shownScreen())
    }
}
