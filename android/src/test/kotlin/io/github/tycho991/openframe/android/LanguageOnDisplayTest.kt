package io.github.tycho991.openframe.android

import android.content.ComponentName
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Looper
import android.widget.TextView
import io.github.tycho991.openframe.R
import io.github.tycho991.openframe.core.FrameCore
import io.github.tycho991.openframe.core.platform.PlatformInfo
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
import org.robolectric.annotation.Config
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Spec `slideshow-display`: Change of Android's language (design decision 3 of `android-review-fixes-2`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "en-rUS")
class LanguageOnDisplayTest {
    private val app = RuntimeEnvironment.getApplication() as FrameApp
    private lateinit var core: FrameCore

    /** The system's language as [AndroidPlatformInfo] reads it. */
    private class SystemLanguage(
        base: PlatformInfo = TestCore.Platform(),
    ) : PlatformInfo by base {
        @Suppress("DEPRECATION")
        override val systemLocale: Locale get() = Resources.getSystem().configuration.locale
    }

    @After
    fun stop() {
        if (::core.isInitialized) runBlocking { core.stop() }
    }

    private fun display(language: String): DisplayActivity {
        val dir = File(app.cacheDir, "language-core-${System.nanoTime()}")
        File(dir, "state").mkdirs()
        File(dir, "state/settings.json").writeText("""{"values":{"language":"$language"}}""")
        core = TestCore.create(dir, platform = SystemLanguage())
        app.coreFactory = { core }
        runBlocking { core.start() }
        val service = Robolectric.buildService(FrameService::class.java).create().get()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, FrameService::class.java), service.onBind(null))
        val activity = Robolectric.buildActivity(DisplayActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        return activity
    }

    /** Android switches to German: first the system's resources, then the activity hears of it. */
    private fun switchToGerman(activity: DisplayActivity) {
        RuntimeEnvironment.setQualifiers("+de-rDE")
        assertEquals("de", core.platform.systemLocale.language)
        activity.onConfigurationChanged(Configuration(activity.resources.configuration).apply { setLocale(Locale.GERMANY) })
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun texts(activity: DisplayActivity) =
        listOf(R.id.empty_title, R.id.hint_code_label, R.id.hint_pause, R.id.hint_qr).map {
            activity.findViewById<TextView>(it).text.toString()
        }

    private fun assertWeekday(
        activity: DisplayActivity,
        locale: Locale,
    ) {
        val date = activity.findViewById<TextView>(R.id.clock_date).text.toString()
        assertTrue(date, SimpleDateFormat("EEEE", locale).format(Date()) in date)
    }

    private val english = listOf("No photos yet", "Pairing code", "Pause", "Scan with your phone")
    private val german = listOf("Noch keine Fotos", "Kopplungscode", "Pause", "Mit dem Handy scannen")

    /** `slideshow-display` › Change of Android's language › Language `auto`. */
    @Test
    fun `With auto the texts and the clock follow Android's language`() {
        val activity = display("auto")
        assertEquals(english, texts(activity))
        assertWeekday(activity, Locale.US)
        switchToGerman(activity)
        assertEquals(german, texts(activity))
        assertTrue(activity.findViewById<TextView>(R.id.empty_body).text.startsWith("Öffne "))
        assertWeekday(activity, Locale.GERMANY)
    }

    /** `slideshow-display` › Change of Android's language › Language chosen. */
    @Test
    fun `A chosen language stays`() {
        val activity = display("en")
        switchToGerman(activity)
        assertEquals(english, texts(activity))
        assertWeekday(activity, Locale.US)
    }
}
