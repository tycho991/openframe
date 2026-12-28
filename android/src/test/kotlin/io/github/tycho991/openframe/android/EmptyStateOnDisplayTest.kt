package io.github.tycho991.openframe.android

import android.content.ComponentName
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.tycho991.openframe.R
import io.github.tycho991.openframe.core.FrameCore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Spec `slideshow-display`: QR code next to the text of the empty state, Empty state in local-only mode (design
 * decisions 5 and 6 of `android-review-fixes-2`). Native graphics, so that texts have their real width.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmptyStateOnDisplayTest {
    private val app = RuntimeEnvironment.getApplication() as FrameApp
    private lateinit var core: FrameCore

    @After
    fun stop() {
        if (::core.isInitialized) runBlocking { core.stop() }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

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

    /** A new frame with its state under [dir]; the photo folder is `photos` in it. */
    private fun display(dir: File = File(app.cacheDir, "empty-core-${System.nanoTime()}")): DisplayActivity {
        core = TestCore.create(dir)
        app.coreFactory = { core }
        runBlocking { core.start() }
        val service = Robolectric.buildService(FrameService::class.java).create().get()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, FrameService::class.java), service.onBind(null))
        val activity = Robolectric.buildActivity(DisplayActivity::class.java).setup().get()
        val qr = activity.findViewById<View>(R.id.empty_qr)
        waitFor("pairing in the empty state") { qr.visibility == View.VISIBLE && qr.width > 0 }
        return activity
    }

    /** Where [id] stands inside the root view, not clipped. */
    private fun bounds(
        activity: DisplayActivity,
        id: Int,
    ): Rect {
        val view = activity.findViewById<View>(id)
        return Rect(0, 0, view.width, view.height).also {
            activity.findViewById<ViewGroup>(R.id.root).offsetDescendantRectToMyCoords(view, it)
        }
    }

    private fun assertQrBesideText(activity: DisplayActivity) {
        val root = activity.findViewById<View>(R.id.root)
        val screen = Rect(0, 0, root.width, root.height)
        val qr = bounds(activity, R.id.empty_qr)
        val text = bounds(activity, R.id.empty_text)
        val code =
            activity
                .findViewById<TextView>(R.id.empty_qr)
                .compoundDrawables[1]
                .bounds
        assertTrue("QR code $code at its full size in $qr", qr.width() >= code.width() && qr.height() >= code.height())
        assertTrue("QR code $qr on the screen $screen", screen.contains(qr))
        assertTrue("text $text on the screen $screen", screen.contains(text))
        assertFalse("text $text and QR code $qr side by side", Rect.intersects(text, qr))
    }

    /** `slideshow-display` › QR code next to the text of the empty state › Small landscape screen. */
    @Test
    @Config(qualifiers = "w683dp-h400dp-land-hdpi")
    fun `The QR code is complete on a small landscape screen`() {
        assertQrBesideText(display())
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun `On a large landscape screen text and QR code stay centred together`() {
        val activity = display()
        assertQrBesideText(activity)
        val state = bounds(activity, R.id.empty_state)
        assertTrue("no wider than its content: $state", state.width() < 1100)
        assertEquals(1280 - state.right, state.left)
    }

    @Test
    @Config(qualifiers = "w400dp-h683dp-port-hdpi")
    fun `In portrait the QR code stands above the text`() {
        val activity = display()
        assertQrBesideText(activity)
        assertTrue(bounds(activity, R.id.empty_qr).bottom <= bounds(activity, R.id.empty_text).top)
    }

    private fun body(activity: DisplayActivity) = activity.findViewById<TextView>(R.id.empty_body).text.toString()

    /** `slideshow-display` › Empty state in local-only mode › Folder for USB. */
    @Test
    fun `Local-only mode names the folder for USB, not a missing network`() {
        val activity = display()
        core.setLocalOnly(true)
        waitFor("local only in the empty state") { "Local only is on" in body(activity) }
        assertTrue(body(activity), core.photoFolder.path in body(activity))
        assertFalse(body(activity), "No network" in body(activity))
    }

    /** `slideshow-display` › Empty state in local-only mode › No folder for USB. */
    @Test
    @Config(qualifiers = "de")
    fun `Local-only mode without a folder for USB says how to switch it off`() {
        // TestCore's language is English, so the frame's own setting decides; the internal folder is below filesDir.
        val activity = display(File(app.filesDir, "empty-core-${System.nanoTime()}"))
        core.setLocalOnly(true)
        waitFor("local only in the empty state") { "Local only is on" in body(activity) }
        assertTrue(body(activity), "switch “Local only” off in the menu" in body(activity))
        assertFalse(body(activity), "No network" in body(activity))
    }
}
