package io.github.tycho991.openframe.core.testing

import io.github.tycho991.openframe.core.settings.DisplayDay
import io.github.tycho991.openframe.core.settings.DisplayScheduleSettings
import io.github.tycho991.openframe.core.settings.DisplayWeek
import io.github.tycho991.openframe.core.settings.ScheduleConversion
import java.time.DayOfWeek

/**
 * The former schedule's two windows, for tests written against them: the week they convert to (spec
 * `display-schedule` › Schedule stored before the weekly plan), so that these tests keep their times.
 */
typealias Window = ScheduleConversion.Window

val WEEKDAYS = Window("07:00", "22:00")
val WEEKEND = Window("08:00", "23:00")

/** The schedule with the week that [weekdays] and [weekend] convert to. */
fun DisplayScheduleSettings.withWindows(
    weekdays: Window = WEEKDAYS,
    weekend: Window = WEEKEND,
): DisplayScheduleSettings = copy(week = ScheduleConversion.convert(weekdays, weekend).week)

/** A week with [days] as given and every other day without windows. */
fun weekOf(vararg days: Pair<DayOfWeek, DisplayDay>): DisplayWeek {
    val given = days.toMap()
    return DisplayWeek.of(DayOfWeek.entries.associateWith { given[it] ?: DisplayDay() })
}

/** A day with [windows] and [dim]. */
fun day(
    vararg windows: String,
    dim: String? = null,
) = DisplayDay(windows.toList(), dim)
