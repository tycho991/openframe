package io.github.tycho991.openframe.core.settings

import io.github.tycho991.openframe.core.display.DimPeriod
import io.github.tycho991.openframe.core.display.Period
import io.github.tycho991.openframe.core.testing.Window
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The former schedule: a window for weekdays and one for the weekend. */
data class FormerSchedule(
    val weekdays: Window,
    val weekend: Window,
)

/**
 * The arithmetic of the schedule before `weekly-display-schedule`, kept unchanged to compare the converted week with
 * (design decision 6 and its risk; `ScheduleConversionTest`).
 */
object FormerDisplaySchedule {
    /**
     * Days around the moment that are looked at. Two days in a row with the same window always have an off time
     * between them, so no on period is longer than the five weekdays plus the edges of a weekend.
     */
    private const val SEARCH_DAYS = 8L

    fun periodAt(
        at: ZonedDateTime,
        settings: FormerSchedule,
    ): Period {
        if (wholeDay(settings.weekdays) && wholeDay(settings.weekend)) return Period(true, null, null)
        val instant = at.toInstant()
        val today = at.toLocalDate()
        val on = merge((-SEARCH_DAYS..SEARCH_DAYS).mapNotNull { onPeriod(today.plusDays(it), settings, at.zone) })
        var previousEnd: Instant? = null
        for ((start, end) in on) {
            if (instant < start) return Period(false, previousEnd, start)
            if (instant < end) return Period(true, start, end)
            previousEnd = end
        }
        // Not reached: the search covers more than a week, and every week has on periods.
        return Period(false, previousEnd, null)
    }

    /**
     * The dim period around [at], `null` outside one (spec `display-schedule` › Dim periods). It belongs to the period
     * of the day on which an on period starts, before periods that touch are merged: where it ends, the next day's
     * brightness begins, even if the display stays on.
     */
    fun dimAt(
        at: ZonedDateTime,
        settings: FormerSchedule,
    ): DimPeriod? {
        val instant = at.toInstant()
        val today = at.toLocalDate()
        for (date in listOf(today.minusDays(1), today)) {
            val window = windowOf(date, settings)
            val dim = LocalTime.parse(window.dim ?: continue)
            val (start, end) = onPeriod(date, settings, at.zone) ?: continue
            val on = LocalTime.parse(window.on)
            val off = LocalTime.parse(window.off)
            // Before the on time on a window across midnight, the dim time lies on the next day.
            val dimDate = if (off < on && dim < on) date.plusDays(1) else date
            val dimStart = ZonedDateTime.of(dimDate, dim, at.zone).toInstant()
            if (dimStart < start || dimStart >= end) continue
            if (instant >= dimStart && instant < end) return DimPeriod(dimStart, end)
        }
        return null
    }

    /**
     * The off period around [at] if a dim period ended where it starts, `null` otherwise (spec `display-schedule` ›
     * Dimmed during the night).
     */
    fun nightAfterDim(
        at: ZonedDateTime,
        settings: FormerSchedule,
    ): Period? {
        val period = periodAt(at, settings)
        val start = period.start
        if (period.on || start == null) return null
        val before = dimAt(ZonedDateTime.ofInstant(start.minusMillis(1), at.zone), settings) ?: return null
        return if (before.end == start) period else null
    }

    fun windowOf(
        date: LocalDate,
        settings: FormerSchedule,
    ): Window =
        when (date.dayOfWeek) {
            DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> settings.weekend
            else -> settings.weekdays
        }

    private fun wholeDay(window: Window) = window.on == window.off

    /**
     * The on period that starts on [date], `null` if it is empty: the on time lies in the spring DST gap and moves to
     * or past the off time (02:30 to 03:15 becomes 03:30 to 03:15 in Europe/Berlin). That day then has no on period.
     */
    private fun onPeriod(
        date: LocalDate,
        settings: FormerSchedule,
        zone: ZoneId,
    ): Pair<Instant, Instant>? {
        val window = windowOf(date, settings)
        val on = LocalTime.parse(window.on)
        val off = LocalTime.parse(window.off)
        val start: Instant
        val end: Instant
        when {
            on == off -> {
                start = date.atStartOfDay(zone).toInstant()
                end = date.plusDays(1).atStartOfDay(zone).toInstant()
            }

            off > on -> {
                start = ZonedDateTime.of(date, on, zone).toInstant()
                end = ZonedDateTime.of(date, off, zone).toInstant()
            }

            else -> {
                start = ZonedDateTime.of(date, on, zone).toInstant()
                end = ZonedDateTime.of(date.plusDays(1), off, zone).toInstant()
            }
        }
        return if (end > start) start to end else null
    }

    private fun merge(periods: List<Pair<Instant, Instant>>): List<Pair<Instant, Instant>> {
        val merged = ArrayList<Pair<Instant, Instant>>()
        for (p in periods.sortedBy { it.first }) {
            val last = merged.lastOrNull()
            if (last != null && p.first <= last.second) {
                merged[merged.size - 1] = last.first to maxOf(last.second, p.second)
            } else {
                merged += p
            }
        }
        return merged
    }
}
