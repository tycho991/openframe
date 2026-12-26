package io.github.tycho991.openframe.android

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

/** Spec `kiosk-host`: Notification of the foreground service. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ServiceNotificationTest {
    private val app = RuntimeEnvironment.getApplication() as FrameApp
    private lateinit var core: FrameCore

    @After
    fun stop() {
        if (::core.isInitialized) runBlocking { core.stop() }
    }

    /** `kiosk-host` › Notification of the foreground service › Restart withdrawn. */
    @Test
    fun `Scheduling and withdrawing the display restart leave the notification working`() {
        core = TestCore.create(File(app.cacheDir, "notification-core-${System.nanoTime()}"))
        app.coreFactory = { core }
        runBlocking { core.start() }
        val service = Robolectric.buildService(FrameService::class.java).create().get()
        val open = shadowOf(service).lastForegroundNotification?.contentIntent
        assertNotNull(open)

        FrameApp.scheduleRestart(app, FrameApp.RESTART_DELAY_MS)
        FrameApp.cancelRestart(app)

        assertFalse("the notification's intent is not the restart's", shadowOf(open).isCanceled)
        val target = shadowOf(open).savedIntent
        assertEquals(DisplayActivity::class.java.name, target.component?.className)
    }
}
