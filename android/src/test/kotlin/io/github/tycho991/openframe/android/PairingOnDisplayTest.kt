package io.github.tycho991.openframe.android

import android.content.ComponentName
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import io.github.tycho991.openframe.R
import io.github.tycho991.openframe.core.FrameCore
import io.github.tycho991.openframe.core.http.ServerState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration

/**
 * Spec `admin-access` › Code only while shown on the frame › Local-only mode (design decision 9 of
 * `android-platform-fixes`); Requested code in an open hint; spec `slideshow-display` › Pause button in the hint (design
 * decisions 1 and 2 of `android-review-fixes-2`). The display binds the real [FrameService], which hands out a light core with an empty
 * library and no paired device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PairingOnDisplayTest {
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

    private fun display(): DisplayActivity = displayController().get()

    private fun displayController(): ActivityController<DisplayActivity> {
        core = TestCore.create(File(app.cacheDir, "pairing-core-${System.nanoTime()}"))
        app.coreFactory = { core }
        runBlocking { core.start() }
        val service = Robolectric.buildService(FrameService::class.java).create().get()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, FrameService::class.java), service.onBind(null))
        val controller = Robolectric.buildActivity(DisplayActivity::class.java).setup()
        idle()
        return controller
    }

    /** A single tap, in the middle by default, which shows or hides the hint once the double-tap timeout has passed. */
    private fun tap(
        activity: DisplayActivity,
        x: Float = 160f,
        y: Float = 100f,
    ) {
        val time = SystemClock.uptimeMillis()
        activity.dispatchTouchEvent(MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0))
        activity.dispatchTouchEvent(MotionEvent.obtain(time, time + 50, MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    @Test
    fun `No pairing code in local-only mode`() {
        val activity = display()
        val emptyCode = activity.findViewById<TextView>(R.id.empty_code)
        val emptyQr = activity.findViewById<TextView>(R.id.empty_qr)
        waitFor("code in the empty state") { core.pairing.display.value.code != null }
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.empty_state).visibility)
        assertEquals(View.VISIBLE, emptyCode.visibility)

        core.setLocalOnly(true)
        waitFor("code withdrawn") { core.pairing.display.value.code == null }
        assertNull(core.pairing.display.value.url)
        assertEquals(View.GONE, emptyCode.visibility)
        assertEquals(View.GONE, emptyQr.visibility)

        core.setLocalOnly(false)
        waitFor("code again") { core.pairing.display.value.code != null }
        assertNotNull(core.pairing.display.value.code)
        assertEquals(View.VISIBLE, emptyCode.visibility)
    }

    @Test
    fun `A hint hiding itself after the display stopped creates no code`() {
        // As on Android: unbinding does not call onServiceDisconnected, the display keeps its core.
        shadowOf(app).setUnbindServiceCallsOnServiceDisconnected(false)
        val controller = displayController()
        val activity = controller.get()
        waitFor("code in the empty state") { core.pairing.display.value.code != null }
        tap(activity)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.hint).visibility)
        controller.pause().stop()
        idle()
        assertNull("nothing shows pairing once the display stopped", core.pairing.display.value.code)
        // The hint's auto-hide (8 seconds) is due while a system screen covers the display.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertNull(core.pairing.display.value.code)
        assertFalse(core.pairing.display.value.codeLocked)
    }

    private fun hint(activity: DisplayActivity) = activity.findViewById<View>(R.id.hint).visibility

    private fun idleFor(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    /** What `POST /pairing/code` does. */
    private fun requestCode() {
        waitFor("server up") { core.serverState.value is ServerState.Running }
        val port = (core.serverState.value as ServerState.Running).port
        val connection = URL("http://127.0.0.1:$port/api/v1/pairing/code").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        assertEquals(204, connection.responseCode)
        waitFor("request reached the display") { core.pairing.display.value.requested }
        idle()
    }

    /** `admin-access` › Requested code in an open hint › Hint already open. */
    @Test
    fun `A requested code stays in a hint that a tap opened`() {
        val activity = display()
        tap(activity)
        assertEquals(View.VISIBLE, hint(activity))
        requestCode()
        idleFor(60)
        assertEquals("the tap's 8 seconds no longer count", View.VISIBLE, hint(activity))
    }

    /** `admin-access` › Requested code in an open hint › Hint opened again. */
    @Test
    fun `A hint opened again during a request stays up`() {
        val activity = display()
        requestCode()
        assertEquals(View.VISIBLE, hint(activity))
        tap(activity)
        assertEquals("a tap still closes it", View.GONE, hint(activity))
        tap(activity)
        assertEquals(View.VISIBLE, hint(activity))
        idleFor(60)
        assertEquals(View.VISIBLE, hint(activity))
    }

    /** `admin-access` › Request code on the frame: also the second time, after a tap closed the hint of the first. */
    @Test
    fun `A second request opens the hint that a tap closed`() {
        val activity = display()
        requestCode()
        tap(activity)
        assertEquals(View.GONE, hint(activity))
        requestCode()
        waitFor("hint open again") { hint(activity) == View.VISIBLE }
        idleFor(60)
        assertEquals("the second hint stays up as well", View.VISIBLE, hint(activity))
    }

    @Test
    fun `A hint without a request still hides itself`() {
        val activity = display()
        tap(activity)
        assertEquals(View.VISIBLE, hint(activity))
        idleFor(10)
        assertEquals(View.GONE, hint(activity))
    }

    /** `slideshow-display` › Pause button in the hint, both scenarios. */
    @Test
    fun `Pause keeps the hint, a tap next to it closes it`() {
        val activity = display()
        requestCode()
        val pause = activity.findViewById<Button>(R.id.hint_pause)
        val (left, top) = IntArray(2).also(pause::getLocationInWindow)
        assertTrue("the button is laid out", pause.width > 0 && pause.height > 0)
        tap(activity, left + pause.width / 2f, top + pause.height / 2f)
        waitFor("paused") { core.slideshow.paused.value }
        idle()
        assertEquals("Resume", pause.text.toString())
        assertEquals(View.VISIBLE, hint(activity))
        tap(activity)
        assertEquals(View.GONE, hint(activity))
    }
}
