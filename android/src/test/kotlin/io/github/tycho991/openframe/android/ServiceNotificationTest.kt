package io.github.tycho991.openframe.android

import android.app.Notification
import io.github.tycho991.openframe.core.FrameCore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Spec `kiosk-host`: Notification of the foreground service, Text of the notification. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ServiceNotificationTest {
    private val app = RuntimeEnvironment.getApplication() as FrameApp
    private lateinit var core: FrameCore

    @After
    fun stop() {
        if (::core.isInitialized) runBlocking { core.stop() }
    }

    private fun notification(): Notification? {
        core = TestCore.create(File(app.cacheDir, "notification-core-${System.nanoTime()}"))
        app.coreFactory = { core }
        runBlocking { core.start() }
        val service = Robolectric.buildService(FrameService::class.java).create().get()
        return shadowOf(service).lastForegroundNotification
    }

    /** `kiosk-host` › Text of the notification › Local-only mode: one text for every state, so it names none. */
    @Test
    fun `The text claims no address`() {
        val extras = notification()!!.extras
        assertEquals("openframe is running", extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Shows photos and runs the admin page.", extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    /** `kiosk-host` › Notification of the foreground service › Restart withdrawn. */
    @Test
    fun `Scheduling and withdrawing the display restart leave the notification working`() {
        val open = notification()?.contentIntent
        assertNotNull(open)

        FrameApp.scheduleRestart(app, FrameApp.RESTART_DELAY_MS)
        FrameApp.cancelRestart(app)

        assertFalse("the notification's intent is not the restart's", shadowOf(open).isCanceled)
        val target = shadowOf(open).savedIntent
        assertEquals(DisplayActivity::class.java.name, target.component?.className)
    }
}
