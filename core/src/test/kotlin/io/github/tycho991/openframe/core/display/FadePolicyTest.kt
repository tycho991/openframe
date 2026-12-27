package io.github.tycho991.openframe.core.display

import io.github.tycho991.openframe.core.platform.RawBrightness
import io.github.tycho991.openframe.core.settings.BrightnessMode
import io.github.tycho991.openframe.core.settings.BrightnessSettings
import io.github.tycho991.openframe.core.settings.DimMode
import io.github.tycho991.openframe.core.settings.DisplayScheduleSettings
import io.github.tycho991.openframe.core.settings.FramePlace
import io.github.tycho991.openframe.core.testing.Window
import io.github.tycho991.openframe.core.testing.withWindows
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

private val DIMMED = Window("07:00", "22:00", "20:30")

/**
 * Design decisions 2 and 3 of `sun-dimming`: the fades of both dim modes as a pure function of the instant. The
 * frame stands at 51° N 10° E in Europe/Berlin, where on 21 December the sun sets at about 16:16 and civil dusk ends
 * at about 16:56.
 */
class FadePolicyTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val place = FramePlace("Sample", null, null, null, 51.0, 10.0)
    private val manual = BrightnessSettings(BrightnessMode.MANUAL, 80)
    private val sun =
        DisplayScheduleSettings(
            enabled = true,
            dimLevel = 20,
            dimMode = DimMode.SUN,
            place = place,
        ).withWindows(weekdays = DIMMED, weekend = DIMMED)
    private val fixed = sun.copy(dimMode = DimMode.FIXED)

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private fun decide(
        local: String,
        schedule: DisplayScheduleSettings = sun,
        brightness: BrightnessSettings = manual,
        override: BrightnessOverride? = null,
        snapshot: RawBrightness? = null,
        zone: ZoneId = this.zone,
    ) = BrightnessPolicy.decide(BrightnessInputs(brightness, schedule, true, override, snapshot), at(local), zone)

    private fun raw(level: Int) = BrightnessScale.toRaw(level)

    private fun BrightnessDecision.raw(): Int =
        when (val t = target) {
            is BrightnessTarget.Raw -> t.value
            is BrightnessTarget.Level -> raw(t.level)
            else -> error("no level: $t")
        }

    private fun assertBetween(
        d: BrightnessDecision,
        message: String,
    ) {
        assertTrue(d.fading, "$message: fading")
        assertTrue(d.raw() in raw(20) + 1 until raw(80), "$message: ${d.target}")
    }

    // Brightness by the sun

    @Test
    fun `Winter evening`() {
        assertEquals(BrightnessTarget.Level(80), decide("2026-12-21T16:10").target)
        assertFalse(decide("2026-12-21T16:10").dimmed)
        assertEquals(BrightnessTarget.Level(80), decide("2026-12-21T16:14").target, "until about 16:16")
        assertBetween(decide("2026-12-21T16:18"), "after sunset")
        assertBetween(decide("2026-12-21T16:54"), "before the end of dusk")
        assertEquals(BrightnessTarget.Level(20), decide("2026-12-21T16:58").target, "from about 16:56")
        assertTrue(decide("2026-12-21T16:58").dimmed)
        assertTrue(decide("2026-12-21T16:18").dimmed, "the dim period starts at sunset")
    }

    @Test
    fun `The evening fade falls step by step and each step is a small ratio`() {
        var last = raw(80)
        var time = at("2026-12-21T16:15")
        val end = at("2026-12-21T17:00")
        while (time < end) {
            val d = BrightnessPolicy.decide(BrightnessInputs(manual, sun, true, null, null), time, zone)
            val now = d.raw()
            assertTrue(now <= last, "falls at $time: $now after $last")
            assertTrue(now >= last * 0.97 - 1, "a step of 5 seconds stays small at $time: $now after $last")
            last = now
            time = time.plusSeconds(5)
        }
        assertEquals(raw(20), last)
    }

    @Test
    fun `Winter morning`() {
        assertEquals(BrightnessTarget.Level(20), decide("2026-12-22T07:00").target)
        assertTrue(decide("2026-12-22T07:00").dimmed)
        assertEquals(BrightnessTarget.Level(20), decide("2026-12-22T07:40").target, "until about 07:42")
        assertBetween(decide("2026-12-22T07:45"), "after dawn")
        assertTrue(decide("2026-12-22T07:45").dimmed, "the dim period lasts until sunrise")
        assertBetween(decide("2026-12-22T08:19"), "before sunrise")
        assertEquals(BrightnessTarget.Level(80), decide("2026-12-22T08:24").target, "from about 08:22")
        assertFalse(decide("2026-12-22T08:24").dimmed)
    }

    @Test
    fun `Summer evening`() {
        assertEquals(BrightnessTarget.Level(80), decide("2026-06-21T21:36").target)
        assertBetween(decide("2026-06-21T21:45"), "begins at about 21:39")
    }

    @Test
    fun `Sun does not set`() {
        val north = sun.copy(place = FramePlace("North", null, null, null, 70.0, 25.0))
        for (time in listOf("2026-06-21T00:30", "2026-06-21T12:00", "2026-06-21T23:59")) {
            val d = decide(time, north, zone = ZoneId.of("Europe/Helsinki"))
            assertEquals(BrightnessTarget.Level(80), d.target, time)
            assertFalse(d.dimmed, time)
        }
    }

    @Test
    fun `The polar night dims from the last sunset and keeps its edge`() {
        val north = sun.copy(place = FramePlace("North", null, null, null, 70.0, 25.0))
        val helsinki = ZoneId.of("Europe/Helsinki")
        val a = BrightnessPolicy.decide(BrightnessInputs(manual, north, true, null, null), Instant.parse("2026-12-21T10:16:00Z"), helsinki)
        val b = BrightnessPolicy.decide(BrightnessInputs(manual, north, true, null, null), Instant.parse("2026-12-21T10:16:05Z"), helsinki)
        assertTrue(a.dimmed)
        assertEquals(a.dimStart, b.dimStart)
        assertEquals(a.edge, b.edge)
        assertTrue(a.dimStart!! < Instant.parse("2026-12-01T00:00:00Z"), "the sun set weeks ago: ${a.dimStart}")
    }

    @Test
    fun `The edge stays the same through a fade`() {
        val a = decide("2026-12-21T16:20")
        val b = decide("2026-12-21T16:40")
        assertEquals(a.edge, b.edge)
        assertNotEquals(a.target, b.target)
        assertNotEquals(a.edge, decide("2026-12-21T17:00").edge, "civil dusk ends the fade")
        assertNotEquals(decide("2026-12-21T16:10").edge, a.edge, "sunset starts it")
    }

    @Test
    fun `The fade starts from Android's value in modes system and auto`() {
        val snapshot = RawBrightness(140, auto = true)
        for (mode in listOf(BrightnessMode.SYSTEM, BrightnessMode.AUTO)) {
            val brightness = BrightnessSettings(mode, 80)
            val start = decide("2026-12-21T16:16:30", brightness = brightness, snapshot = snapshot)
            assertTrue(start.raw() in 130..140, "$mode: ${start.target}")
            assertEquals(BrightnessTarget.Level(20), decide("2026-12-21T17:00", brightness = brightness, snapshot = snapshot).target)
        }
        assertEquals(
            BrightnessTarget.Restore(snapshot),
            decide("2026-12-22T08:30", brightness = BrightnessSettings(), snapshot = snapshot).target,
        )
        assertEquals(
            BrightnessTarget.Auto,
            decide("2026-12-22T08:30", brightness = BrightnessSettings(BrightnessMode.AUTO, 80), snapshot = snapshot).target,
        )
    }

    // Dim period by the sun

    @Test
    fun `A level from a client holds from the evening fade until sunrise`() {
        val sunset = decide("2026-12-21T16:30").dimStart!!
        val override = BrightnessOverride(35, sunset, 1)
        for (time in listOf("2026-12-21T16:30", "2026-12-21T23:00", "2026-12-22T07:00", "2026-12-22T08:00")) {
            assertEquals(BrightnessTarget.Level(35), decide(time, override = override).target, time)
            assertFalse(decide(time, override = override).fading, time)
        }
        assertEquals(BrightnessTarget.Level(80), decide("2026-12-22T08:30", override = override).target, "the day brightness from sunrise")
    }

    @Test
    fun `The schedule switched off does not dim by the sun`() {
        assertEquals(BrightnessTarget.Level(80), decide("2026-12-21T23:00", sun.copy(enabled = false)).target)
    }

    // Fade at the dim time

    @Test
    fun `Half way`() {
        assertEquals(BrightnessTarget.Level(80), decide("2026-12-21T20:29", fixed).target)
        assertEquals(BrightnessTarget.Raw(raw(80)), decide("2026-12-21T20:30", fixed).target, "the fade starts at the day brightness")
        assertBetween(decide("2026-12-21T20:45", fixed), "20:45")
        assertEquals(BrightnessTarget.Level(20), decide("2026-12-21T21:00", fixed).target)
        assertTrue(decide("2026-12-21T20:45", fixed).dimmed)
    }

    @Test
    fun `Off time inside the fade`() {
        val late = fixed.withWindows(weekdays = Window("07:00", "22:00", "21:50"), weekend = DIMMED)
        assertBetween(decide("2026-12-21T21:55", late), "fading at 21:55")
        assertEquals(BrightnessTarget.Level(20), decide("2026-12-21T23:00", late).target, "woken later that night")
    }

    @Test
    fun `Dim time ignored in mode sun`() {
        val d = decide("2026-06-22T20:30")
        assertEquals(BrightnessTarget.Level(80), d.target)
        assertFalse(d.dimmed)
    }

    @Test
    fun `A client's level ends the fixed fade too`() {
        val override = BrightnessOverride(60, at("2026-12-21T20:30"), 1)
        assertEquals(BrightnessTarget.Level(60), decide("2026-12-21T20:40", fixed, override = override).target)
        assertEquals(BrightnessTarget.Level(60), decide("2026-12-21T21:30", fixed, override = override).target)
    }

    // Smooth fades

    @Test
    fun `Fade near the low end`() {
        val low = fixed.copy(dimLevel = 5)
        assertEquals(20, BrightnessScale.toLevel(decide("2026-12-21T20:45", low).raw()))
    }

    @Test
    fun `Equal ratios in equal times`() {
        assertEquals(51, BrightnessPolicy.interpolate(204, 13, 0.5))
        assertEquals(204, BrightnessPolicy.interpolate(204, 13, 0.0))
        assertEquals(13, BrightnessPolicy.interpolate(204, 13, 1.0))
        assertEquals(1, BrightnessPolicy.interpolate(0, 1, 0.5), "a raw value of 0 counts as 1")
    }

    // DST

    @Test
    fun `A DST night in mode sun keeps one dim period`() {
        val evening = decide("2026-10-24T20:00")
        assertTrue(evening.dimmed)
        for (time in listOf("2026-10-25T01:59", "2026-10-25T02:30", "2026-10-25T03:30", "2026-10-25T06:00")) {
            assertEquals(evening.dimStart, decide(time).dimStart, time)
            assertEquals(BrightnessTarget.Level(20), decide(time).target, time)
        }
        assertFalse(decide("2026-10-25T09:00").dimmed)
        val spring = decide("2026-03-28T22:00")
        assertEquals(spring.dimStart, decide("2026-03-29T03:30").dimStart)
    }

    @Test
    fun `A DST night in mode fixed keeps the dim level`() {
        val late = fixed.withWindows(weekdays = DIMMED, weekend = Window("08:00", "03:00", "01:00"))
        assertBetween(decide("2026-10-25T01:15", late), "fading after the dim time")
        assertEquals(BrightnessTarget.Level(20), decide("2026-10-25T02:30", late).target, "in the doubled hour")
        val spring = fixed.withWindows(weekdays = DIMMED, weekend = Window("08:00", "04:00", "01:30"))
        assertBetween(decide("2026-03-29T01:45", spring), "before the gap")
        assertEquals(BrightnessTarget.Level(20), decide("2026-03-29T03:15", spring).target, "after the gap")
    }
}
