package io.github.tycho991.openframe.core.display

import io.github.tycho991.openframe.core.settings.DisplayDay
import io.github.tycho991.openframe.core.settings.DisplayScheduleSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * A stretch of time in which the schedule wants the display [on] or off, from [start] until [end]. `null` is
 * unbounded: a schedule whose windows all cover the whole day is one endless on period.
 */
data class Period(
    val on: Boolean,
    val start: Instant?,
    val end: Instant?,
)

/** A stretch of an on period in which the schedule dims, from a day's dim time to the end of its on period. */
data class DimPeriod(
    val start: Instant,
    val end: Instant,
)

/**
 * When the schedule wants the display on (spec `display-schedule` › Periods of the schedule). Pure, so that it is
 * tested without time passing.
 *
 * Each window of a day is an on stretch from its start to its end; `00:00` is the start of the day and `24:00` the
 * start of the next, so windows that touch across midnight are one period. Stretches that touch or overlap are merged,
 * so that no switching time lies between them. Other local times are resolved with [ZonedDateTime.of]: a time in the
 * gap of the spring DST change moves forward by the gap's length, not to the gap's end (02:30 becomes 03:30 in
 * Europe/Berlin), and one in the doubled hour of the autumn change takes the earlier offset. This holds for the dim
 * times alike.
 */
object DisplaySchedule {
    /**
     * Days around the moment that are looked at. Unless every day is on all day (one endless period), a week has an off
     * moment, so no on period is longer than a week. The only window of a week can be left out once, in the hour the spring
     * DST change skips ([stretches]), so on periods are at most two weeks apart.
     */
    private const val SEARCH_DAYS = 15L

    fun periodAt(
        at: ZonedDateTime,
        settings: DisplayScheduleSettings,
    ): Period {
        if (settings.week.days.all { it.wholeDay() }) return Period(true, null, null)
        val instant = at.toInstant()
        var previousEnd: Instant? = null
        for ((start, end) in onPeriods(at, settings)) {
            if (instant < start) return Period(false, previousEnd, start)
            if (instant < end) return Period(true, start, end)
            previousEnd = end
        }
        // Not reached: the search covers more than two weeks, and every valid week has a window.
        return Period(false, previousEnd, null)
    }

    private fun onPeriods(
        at: ZonedDateTime,
        settings: DisplayScheduleSettings,
    ): List<Pair<Instant, Instant>> {
        val today = at.toLocalDate()
        return merge((-SEARCH_DAYS..SEARCH_DAYS).flatMap { stretches(today.plusDays(it), settings, at.zone) })
    }

    /**
     * The dim period around [at], `null` outside one (spec `display-schedule` › Dim periods). It runs from the dim time
     * of the day on which it lies to the end of the on period it lies in, but ends at the midnight before a next day
     * that is on all day.
     */
    fun dimAt(
        at: ZonedDateTime,
        settings: DisplayScheduleSettings,
    ): DimPeriod? {
        val instant = at.toInstant()
        val today = at.toLocalDate()
        for (date in listOf(today.minusDays(1), today)) {
            val dim = LocalTime.parse(settings.week.day(date.dayOfWeek).dim ?: continue)
            val dimStart = ZonedDateTime.of(date, dim, at.zone).toInstant()
            val period = containing(dimStart, at, settings) ?: continue
            val nextDay = date.plusDays(1)
            val nextStart = nextDay.atStartOfDay(at.zone).toInstant()
            val end =
                if (period.second > nextStart && settings.week.day(nextDay.dayOfWeek).wholeDay()) nextStart else period.second
            if (instant >= dimStart && instant < end) return DimPeriod(dimStart, end)
        }
        return null
    }

    /** The merged on period that holds [moment]; an endless week ends a dim period at the next midnight's whole day. */
    private fun containing(
        moment: Instant,
        at: ZonedDateTime,
        settings: DisplayScheduleSettings,
    ): Pair<Instant, Instant>? {
        if (settings.week.days.all { it.wholeDay() }) {
            val date = ZonedDateTime.ofInstant(moment, at.zone).toLocalDate()
            return date.atStartOfDay(at.zone).toInstant() to date.plusDays(2).atStartOfDay(at.zone).toInstant()
        }
        return onPeriods(ZonedDateTime.ofInstant(moment, at.zone), settings).firstOrNull { moment >= it.first && moment < it.second }
    }

    /**
     * The off period around [at] if a dim period ended where it starts, `null` otherwise (spec `display-schedule` ›
     * Dimmed during the night).
     */
    fun nightAfterDim(
        at: ZonedDateTime,
        settings: DisplayScheduleSettings,
    ): Period? {
        val period = periodAt(at, settings)
        val start = period.start
        if (period.on || start == null) return null
        val before = dimAt(ZonedDateTime.ofInstant(start.minusMillis(1), at.zone), settings) ?: return null
        return if (before.end == start) period else null
    }

    /**
     * The on stretches of the windows of [date]. A window whose start lies in the spring DST gap and moves to or past
     * its end (02:30 to 03:15 becomes 03:30 to 03:15 in Europe/Berlin) is left out for that day.
     */
    private fun stretches(
        date: LocalDate,
        settings: DisplayScheduleSettings,
        zone: ZoneId,
    ): List<Pair<Instant, Instant>> =
        settings.week.day(date.dayOfWeek).ranges().mapNotNull { r ->
            val start = moment(date, r.first, zone)
            val end = moment(date, r.last + 1, zone)
            if (end > start) start to end else null
        }

    /** [minutes] after the start of [date]; 0 is the start of the day and 1440 the start of the next. */
    private fun moment(
        date: LocalDate,
        minutes: Int,
        zone: ZoneId,
    ): Instant =
        when (minutes) {
            0 -> date.atStartOfDay(zone).toInstant()
            DisplayDay.MINUTES_PER_DAY -> date.plusDays(1).atStartOfDay(zone).toInstant()
            else -> ZonedDateTime.of(date, LocalTime.of(minutes / 60, minutes % 60), zone).toInstant()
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
