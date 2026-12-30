package io.github.tycho991.openframe.core.display

import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.platform.RawBrightness
import io.github.tycho991.openframe.core.settings.BrightnessMode
import io.github.tycho991.openframe.core.settings.BrightnessSettings
import io.github.tycho991.openframe.core.settings.DimMode
import io.github.tycho991.openframe.core.settings.DisplayScheduleSettings
import io.github.tycho991.openframe.core.settings.FramePlace
import io.github.tycho991.openframe.core.settings.Settings
import io.github.tycho991.openframe.core.store.JsonStore
import io.github.tycho991.openframe.core.testing.FakeDisplayPower
import io.github.tycho991.openframe.core.testing.FakeScreenBrightness
import io.github.tycho991.openframe.core.testing.TestClock
import io.github.tycho991.openframe.core.testing.Window
import io.github.tycho991.openframe.core.testing.withWindows
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

private val DIMMED = Window("07:00", "22:00", "20:30")

/**
 * Design decisions 4 to 6 of `sun-dimming`: the controller writes each step of a fade, pauses on a change on the
 * device, and keeps the day brightness across restarts. The frame stands at 51° N 10° E in Europe/Berlin; on
 * 21 December 2026, a Monday, the sun sets at about 16:16 and civil dusk ends at about 16:56.
 */
class FadeControllerTest {
    @TempDir
    lateinit var dir: File

    private val zone = ZoneId.of("Europe/Berlin")
    private var scope = TestScope()
    private val clock = TestClock(at("2026-12-21T12:00"), zone)
    private val power = FakeDisplayPower()
    private val screen = FakeScreenBrightness(value = RawBrightness(128, auto = false))
    private val place = FramePlace("Sample", null, null, null, 51.0, 10.0)
    private val sun =
        DisplayScheduleSettings(
            enabled = true,
            dimLevel = 20,
            dimMode = DimMode.SUN,
            place = place,
        ).withWindows(weekdays = DIMMED, weekend = DIMMED)
    private val settings =
        MutableStateFlow(Settings(name = "Frame", displaySchedule = sun, brightness = BrightnessSettings(BrightnessMode.MANUAL, 80)))
    private val log = AppLog(clock)
    private val snapshots get() = JsonStore(File(dir, "brightness-restore.json"), StoredBrightnessSnapshot.serializer(), scope, log)
    private lateinit var controller: DisplayController

    @BeforeEach
    fun create() {
        controller = controller()
    }

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private fun controller() =
        DisplayController(scope, power, settings, clock, log, brightness = screen, snapshots = snapshots, storeBrightness = { level ->
            settings.value = settings.value.copy(brightness = BrightnessSettings(BrightnessMode.MANUAL, level))
        })

    @AfterEach
    fun stop() = scope.cancel()

    private fun start() {
        controller.start()
        scope.runCurrent()
    }

    /** Moves time on in steps of a second, so that every tick sees its own moment. */
    private fun until(local: String) {
        val end = at(local)
        while (clock.now() < end) {
            clock.advance(Duration.ofSeconds(1))
            scope.advanceTimeBy(1_000)
            scope.runCurrent()
        }
    }

    private fun change(block: (Settings) -> Settings) {
        settings.value = block(settings.value)
        scope.runCurrent()
    }

    private fun set(level: Int): DisplayState {
        val r = scope.async { controller.set(null, level) }
        scope.runCurrent()
        return r.getCompleted()
    }

    private fun restart() {
        runBlocking { snapshots.flush() }
        scope.cancel()
        scope = TestScope()
        controller = controller()
        start()
    }

    private fun raw(level: Int) = RawBrightness(BrightnessScale.toRaw(level), auto = false)

    private fun policy(): Int =
        (
            BrightnessPolicy
                .decide(BrightnessInputs(settings.value.brightness, settings.value.displaySchedule, true, null, null), clock.now(), zone)
                .target as BrightnessTarget.Raw
        ).value

    private fun writesBetween(block: () -> Unit): List<RawBrightness> {
        val before = screen.writes.size
        block()
        return screen.writes.drop(before)
    }

    // Smooth fades

    @Test
    fun `The evening fade writes each new value in small steps and never the same value twice`() {
        start()
        val fade = writesBetween { until("2026-12-21T17:00") }
        assertEquals(raw(20), screen.current)
        assertTrue(fade.size > 100, "a step at least every few seconds: ${fade.size} writes")
        fade.zipWithNext().forEach { (a, b) ->
            assertTrue(b.value < a.value, "each write is a new, lower value: $a then $b")
            assertTrue(a.value - b.value <= 2, "no jump: $a then $b")
        }
    }

    @Test
    fun `Restart during a fade`() {
        start()
        until("2026-12-21T16:36")
        restart()
        until("2026-12-21T16:37")
        assertEquals(policy(), screen.current.value, "the value the fade calls for now")
        until("2026-12-21T16:40")
        assertEquals(policy(), screen.current.value, "and on from there")
    }

    // Changes on the device

    @Test
    fun `Quick settings during the evening fade`() {
        start()
        until("2026-12-21T16:30")
        screen.onDevice(raw(50))
        val held = writesBetween { until("2026-12-21T16:55") }
        assertEquals(emptyList<RawBrightness>(), held)
        assertEquals(raw(50), screen.current)
        until("2026-12-21T16:58")
        assertEquals(raw(20), screen.current, "the dim level at the end of civil dusk")
    }

    @Test
    fun `Quick settings during a fixed fade`() {
        change { it.copy(displaySchedule = it.displaySchedule.copy(dimMode = DimMode.FIXED)) }
        start()
        until("2026-12-21T20:40")
        screen.onDevice(raw(60))
        until("2026-12-21T20:59:30")
        assertEquals(raw(60), screen.current)
        until("2026-12-21T21:01")
        assertEquals(raw(20), screen.current)
    }

    // Dim period by the sun

    @Test
    fun `Power button at night`() {
        start()
        until("2026-12-21T22:01")
        assertFalse(power.screenOn)
        until("2026-12-21T23:00")
        power.powerButton()
        scope.runCurrent()
        assertTrue(power.screenOn)
        assertEquals(raw(20), screen.current)
    }

    @Test
    fun `Home Assistant during the evening fade`() {
        start()
        until("2026-12-21T16:30")
        val s = set(35)
        assertEquals(raw(35), screen.current)
        assertEquals(35, s.brightness.level)
        val night = writesBetween { until("2026-12-22T08:20") }
        assertEquals(emptyList<RawBrightness>(), night, "no fade on, through the night")
        assertEquals(BrightnessSettings(BrightnessMode.MANUAL, 80), settings.value.brightness)
        until("2026-12-22T08:25")
        assertEquals(raw(80), screen.current, "the day brightness from sunrise")
    }

    @Test
    fun `Light-sensor automation by day`() {
        start()
        set(60)
        assertEquals(BrightnessSettings(BrightnessMode.MANUAL, 60), settings.value.brightness)
        until("2026-12-21T16:10")
        val fade = writesBetween { until("2026-12-21T16:20") }
        assertTrue(fade.first().value in raw(60).value - 2..raw(60).value, "the evening fade starts from 60 %: ${fade.first()}")
    }

    // Day brightness

    @Test
    fun `Automatic by day`() {
        change { it.copy(brightness = BrightnessSettings(BrightnessMode.AUTO, 80)) }
        screen.onDevice(RawBrightness(140, auto = true))
        start()
        until("2026-12-21T16:10")
        screen.onDevice(RawBrightness(140, auto = true))
        val fade = writesBetween { until("2026-12-21T17:00") }
        assertEquals(140, fade.first().value, "from Android's automatic value at sunset")
        assertEquals(raw(20), screen.current)
        until("2026-12-22T08:30")
        assertTrue(screen.current.auto, "the automatic brightness is on again after sunrise")
    }

    @Test
    fun `Restart at night`() {
        change { it.copy(brightness = BrightnessSettings()) }
        start()
        until("2026-12-21T16:10")
        screen.onDevice(RawBrightness(179, auto = true))
        until("2026-12-21T17:00")
        assertEquals(raw(20), screen.current)
        until("2026-12-22T02:00")
        restart()
        until("2026-12-22T08:15")
        assertTrue(screen.current.value in raw(20).value + 1 until 179, "the morning fade rises towards 70 %: ${screen.current}")
        until("2026-12-22T08:30")
        assertEquals(RawBrightness(179, auto = true), screen.current, "Android's setting from before the evening")
    }

    // Dimming changed during a dim period

    @Test
    fun `Mode sun chosen at night`() {
        change {
            it.copy(
                displaySchedule =
                    it.displaySchedule
                        .copy(
                            dimMode = DimMode.FIXED,
                        ).withWindows(weekdays = Window("07:00", "22:00"), weekend = DIMMED),
            )
        }
        start()
        until("2026-12-21T18:16")
        assertEquals(raw(80), screen.current)
        change { it.copy(displaySchedule = it.displaySchedule.copy(dimMode = DimMode.SUN)) }
        until("2026-12-21T18:17")
        assertEquals(raw(20), screen.current)
    }

    @Test
    fun `Back to fixed at night`() {
        change { it.copy(displaySchedule = it.displaySchedule.withWindows(weekdays = Window("07:00", "22:00"), weekend = DIMMED)) }
        start()
        until("2026-12-21T18:00")
        assertEquals(raw(20), screen.current)
        change { it.copy(displaySchedule = it.displaySchedule.copy(dimMode = DimMode.FIXED)) }
        until("2026-12-21T18:01")
        assertEquals(raw(80), screen.current)
    }

    // Fade at the dim time

    @Test
    fun `Woken later that night`() {
        change {
            it.copy(
                displaySchedule =
                    it.displaySchedule
                        .copy(
                            dimMode = DimMode.FIXED,
                        ).withWindows(weekdays = Window("07:00", "22:00", "21:50"), weekend = DIMMED),
            )
        }
        start()
        until("2026-12-21T21:55")
        assertTrue(screen.current.value in raw(20).value + 1 until raw(80).value)
        until("2026-12-21T23:00")
        assertFalse(power.screenOn)
        power.powerButton()
        scope.runCurrent()
        assertEquals(raw(20), screen.current)
    }

    // Sun times in the display state

    @Test
    fun `The display state reports today's sun times only in mode sun`() {
        start()
        val sunTimes = controller.state.value.brightness.sun!!
        assertTrue(Duration.between(at("2026-12-21T08:21"), sunTimes.sunrise).abs() < Duration.ofMinutes(1), "${sunTimes.sunrise}")
        assertTrue(Duration.between(at("2026-12-21T16:16"), sunTimes.sunset).abs() < Duration.ofMinutes(1), "${sunTimes.sunset}")
        change { it.copy(displaySchedule = it.displaySchedule.copy(dimMode = DimMode.FIXED)) }
        until("2026-12-21T12:01")
        assertEquals(null, controller.state.value.brightness.sun)
    }
}
