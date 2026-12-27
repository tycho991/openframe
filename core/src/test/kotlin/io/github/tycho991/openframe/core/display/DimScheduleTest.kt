package io.github.tycho991.openframe.core.display

import io.github.tycho991.openframe.core.settings.DisplayScheduleSettings
import io.github.tycho991.openframe.core.settings.DisplayWeek
import io.github.tycho991.openframe.core.testing.Window
import io.github.tycho991.openframe.core.testing.day
import io.github.tycho991.openframe.core.testing.withWindows
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Spec `display-schedule` › Dim periods and Dimmed during the night. 2026-10-21 is a Wednesday. */
class DimScheduleTest {
    private val utc = ZoneId.of("UTC")
    private val berlin = ZoneId.of("Europe/Berlin")
    private val defaults = DisplayScheduleSettings(enabled = true)

    private fun at(
        local: String,
        zone: ZoneId = utc,
    ): ZonedDateTime = ZonedDateTime.of(LocalDateTime.parse(local), zone)

    private fun instant(
        local: String,
        zone: ZoneId = utc,
    ): Instant = at(local, zone).toInstant()

    private fun dim(
        start: String,
        end: String,
        zone: ZoneId = utc,
    ) = DimPeriod(instant(start, zone), instant(end, zone))

    @Test
    fun `Weekday evening`() {
        val s = defaults.withWindows(weekdays = Window("07:00", "22:00", "20:30"))
        assertNull(DisplaySchedule.dimAt(at("2026-10-21T20:29"), s))
        assertEquals(dim("2026-10-21T20:30", "2026-10-21T22:00"), DisplaySchedule.dimAt(at("2026-10-21T20:30"), s))
        assertEquals(dim("2026-10-21T20:30", "2026-10-21T22:00"), DisplaySchedule.dimAt(at("2026-10-21T21:59"), s))
        assertNull(DisplaySchedule.dimAt(at("2026-10-21T22:00"), s))
    }

    @Test
    fun `Dim time after midnight in a window across midnight`() {
        val s = defaults.withWindows(weekdays = Window("07:00", "01:00", "00:30"))
        assertNull(DisplaySchedule.dimAt(at("2026-10-21T23:59"), s))
        assertEquals(dim("2026-10-22T00:30", "2026-10-22T01:00"), DisplaySchedule.dimAt(at("2026-10-22T00:45"), s))
        val before = defaults.withWindows(weekdays = Window("07:00", "01:00", "23:30"))
        assertEquals(dim("2026-10-21T23:30", "2026-10-22T01:00"), DisplaySchedule.dimAt(at("2026-10-22T00:45"), before))
    }

    @Test
    fun `Whole-day window dims to the end of the day`() {
        val s = defaults.withWindows(weekend = Window("08:00", "08:00", "21:00"))
        assertEquals(dim("2026-10-24T21:00", "2026-10-25T00:00"), DisplaySchedule.dimAt(at("2026-10-24T23:00"), s))
        assertNull(DisplaySchedule.dimAt(at("2026-10-25T00:00"), s))
        assertEquals(dim("2026-10-25T21:00", "2026-10-26T00:00"), DisplaySchedule.dimAt(at("2026-10-25T21:00"), s))
    }

    @Test
    fun `Friday's dim period followed by a weekend window`() {
        val s = defaults.withWindows(weekdays = Window("07:00", "01:00", "23:00"), weekend = Window("08:00", "23:00"))
        assertEquals(dim("2026-10-23T23:00", "2026-10-24T01:00"), DisplaySchedule.dimAt(at("2026-10-24T00:30"), s))
        assertNull(DisplaySchedule.dimAt(at("2026-10-24T22:30"), s))
        assertEquals(
            Period(false, instant("2026-10-24T01:00"), instant("2026-10-24T08:00")),
            DisplaySchedule.nightAfterDim(at("2026-10-24T03:00"), s),
        )
        assertNull(DisplaySchedule.nightAfterDim(at("2026-10-25T03:00"), s))
    }

    @Test
    fun `Dim time in the DST gap moves forward by the gap's length`() {
        // 2026-03-29 is a Sunday; in Berlin 02:00 to 03:00 does not exist.
        val s = defaults.withWindows(weekend = Window("01:00", "04:00", "02:30"))
        assertNull(DisplaySchedule.dimAt(at("2026-03-29T03:15", berlin), s))
        assertEquals(dim("2026-03-29T03:30", "2026-03-29T04:00", berlin), DisplaySchedule.dimAt(at("2026-03-29T03:45", berlin), s))
    }

    @Test
    fun `Dim time moved past the end by the DST gap gives no dim period`() {
        // 2026-03-29 is a Sunday; the dim time 02:30 becomes 03:30, after the off time 03:20.
        val s = defaults.withWindows(weekend = Window("01:00", "03:20", "02:30"))
        assertNull(DisplaySchedule.dimAt(at("2026-03-29T03:10", berlin), s))
        assertNull(DisplaySchedule.dimAt(at("2026-03-29T03:19", berlin), s))
        assertEquals(
            Period(true, instant("2026-03-29T01:00", berlin), instant("2026-03-29T03:20", berlin)),
            DisplaySchedule.periodAt(at("2026-03-29T03:19", berlin), s),
        )
    }

    @Test
    fun `Night after a dimmed evening`() {
        val s = defaults.withWindows(weekdays = Window("07:00", "22:00", "20:30"))
        assertEquals(
            Period(false, instant("2026-10-21T22:00"), instant("2026-10-22T07:00")),
            DisplaySchedule.nightAfterDim(at("2026-10-21T23:00"), s),
        )
        assertNull(DisplaySchedule.nightAfterDim(at("2026-10-21T21:00"), s))
    }

    @Test
    fun `Night after an undimmed evening`() {
        assertNull(DisplaySchedule.nightAfterDim(at("2026-10-21T23:00"), defaults))
        val weekendOnly = defaults.withWindows(weekend = Window("08:00", "23:00", "22:00"))
        assertNull(DisplaySchedule.nightAfterDim(at("2026-10-21T23:00"), weekendOnly))
        assertEquals(instant("2026-10-24T23:00"), DisplaySchedule.nightAfterDim(at("2026-10-25T01:00"), weekendOnly)?.start)
    }

    // Spec `display-schedule` › Dim periods, with days of the week.

    @Test
    fun `Dimmed across midnight`() {
        val s =
            defaults.copy(
                week = defaults.week.copy(friday = day("07:00-24:00", dim = "22:00"), saturday = day("00:00-01:00", "09:00-23:00")),
            )
        assertEquals(dim("2026-10-23T22:00", "2026-10-24T01:00"), DisplaySchedule.dimAt(at("2026-10-24T00:30"), s))
        assertNull(DisplaySchedule.dimAt(at("2026-10-24T09:00"), s))
    }

    @Test
    fun `Whole days on`() {
        val whole = day("00:00-24:00")
        val s = defaults.copy(week = DisplayWeek(day("00:00-24:00", dim = "21:00"), whole, whole, whole, whole, whole, whole))
        assertEquals(dim("2026-10-19T21:00", "2026-10-20T00:00"), DisplaySchedule.dimAt(at("2026-10-19T23:00"), s))
        assertNull(DisplaySchedule.dimAt(at("2026-10-20T00:00"), s))
        assertNull(DisplaySchedule.dimAt(at("2026-10-20T21:00"), s))
    }

    @Test
    fun `Dimmed to the end of a next day that is not on all day`() {
        // Saturday is on from 00:00 to 23:00, continuing Friday's evening: the dim period lasts until the display goes off.
        val s = defaults.copy(week = defaults.week.copy(friday = day("07:00-24:00", dim = "22:00"), saturday = day("00:00-23:00")))
        assertEquals(dim("2026-10-23T22:00", "2026-10-24T23:00"), DisplaySchedule.dimAt(at("2026-10-24T12:00"), s))
    }

    @Test
    fun `Dim time on the night tail`() {
        val s =
            defaults.copy(
                week = defaults.week.copy(monday = day("07:00-24:00"), tuesday = day("00:00-01:00", "07:00-22:00", dim = "00:30")),
            )
        assertNull(DisplaySchedule.dimAt(at("2026-10-20T00:15"), s))
        assertEquals(dim("2026-10-20T00:30", "2026-10-20T01:00"), DisplaySchedule.dimAt(at("2026-10-20T00:45"), s))
        assertNull(DisplaySchedule.dimAt(at("2026-10-20T21:00"), s))
    }
}
