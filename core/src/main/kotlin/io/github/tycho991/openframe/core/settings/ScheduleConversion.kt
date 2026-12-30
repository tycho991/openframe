package io.github.tycho991.openframe.core.settings

import io.github.tycho991.openframe.core.http.ApiJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.DayOfWeek

/**
 * Turns a display schedule stored with a window for weekdays and one for the weekend into the week (spec
 * `display-schedule` › Schedule stored before the weekly plan; design decision 6 of `weekly-display-schedule`).
 */
object ScheduleConversion {
    /** A window of the former schedule: on and off time as `HH:MM`, and the dim time or `null`. */
    data class Window(
        val on: String,
        val off: String,
        val dim: String? = null,
    )

    /** The week and what the conversion could not keep. */
    data class Result(
        val week: DisplayWeek,
        val dropped: List<String>,
    )

    private val DEFAULT_WEEKDAYS = Window("07:00", "22:00")
    private val DEFAULT_WEEKEND = Window("08:00", "23:00")

    /**
     * The stored settings' values with `displaySchedule.weekdays`/`weekend` replaced by `week`, or the values
     * unchanged if there is nothing to convert. A stored `week` wins over stored windows. [warn] gets what was dropped.
     */
    fun convertStored(
        values: JsonObject,
        warn: (String) -> Unit,
    ): JsonObject {
        val schedule = values["displaySchedule"] as? JsonObject ?: return values
        if ("weekdays" !in schedule && "weekend" !in schedule) return values
        val rest = schedule.filterKeys { it != "weekdays" && it != "weekend" }
        val converted =
            if ("week" in schedule) {
                rest
            } else {
                val result = convert(window(schedule["weekdays"]) ?: DEFAULT_WEEKDAYS, window(schedule["weekend"]) ?: DEFAULT_WEEKEND)
                result.dropped.forEach(warn)
                rest + ("week" to ApiJson.encodeToJsonElement(DisplayWeek.serializer(), result.week))
            }
        return JsonObject(values + ("displaySchedule" to JsonObject(converted)))
    }

    /**
     * The week with the same switching and dim times: a window becomes a window on each of its days, equal on and off
     * times the whole day, and a window across midnight a window to `24:00` and one from `00:00` on the next day. A dim
     * time goes to the day on which it lies; a day that gets two keeps the one of the window that starts on that day.
     * A dim time the week cannot hold (at the very start of a day's first window) is dropped, and one whose dim period would
     * end later than before, as the on period goes on into the next day's window (design decision 8 of
     * `core-review-fixes-2`).
     */
    fun convert(
        weekdays: Window,
        weekend: Window,
    ): Result {
        val windows = DayOfWeek.entries.associateWith { ArrayList<IntRange>() }
        val ownDim = HashMap<DayOfWeek, FormerDim>()
        val tailDim = HashMap<DayOfWeek, FormerDim>()
        val dropped = ArrayList<String>()
        for (day in DayOfWeek.entries) {
            val w = if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) weekend else weekdays
            val on = DisplayDay.minutes(w.on)
            val off = DisplayDay.minutes(w.off)
            val dim = w.dim?.let(DisplayDay::minutes)
            val next = day.plus(1)
            when {
                on == off -> {
                    windows.getValue(day) += 0 until DisplayDay.MINUTES_PER_DAY
                    if (dim != null) ownDim[day] = FormerDim(dim, DisplayDay.MINUTES_PER_DAY)
                }

                on < off -> {
                    windows.getValue(day) += on until off
                    if (dim != null) ownDim[day] = FormerDim(dim, off)
                }

                else -> {
                    windows.getValue(day) += on until DisplayDay.MINUTES_PER_DAY
                    if (off > 0) windows.getValue(next) += 0 until off
                    when {
                        dim == null -> Unit

                        dim > on -> ownDim[day] = FormerDim(dim, DisplayDay.MINUTES_PER_DAY + off)

                        // The start of the next day is no dim time there: the last minute of this day is.
                        dim == 0 -> ownDim[day] = FormerDim(DisplayDay.MINUTES_PER_DAY - 1, DisplayDay.MINUTES_PER_DAY + off)

                        else -> tailDim[next] = FormerDim(dim, off)
                    }
                }
            }
        }
        val mergedWindows = windows.mapValues { merge(it.value) }
        val days =
            DayOfWeek.entries.associateWith { day ->
                val merged = mergedWindows.getValue(day)
                val own = ownDim[day]
                val tail = tailDim[day]
                if (own != null && tail != null) {
                    dropped += "${DisplayWeek.key(day)}: dim time ${DisplayDay.time(tail.at)} dropped, ${DisplayDay.time(own.at)} kept"
                }
                val former = own ?: tail
                val dim = former?.let { DisplayDay.time(it.at) }
                val result = DisplayDay(merged.map { DisplayDay.window(it.first, it.last + 1) }, dim)
                when {
                    !result.dimFits() -> {
                        dropped += "${DisplayWeek.key(day)}: dim time $dim dropped, it lies at the start of a window"
                        result.copy(dim = null)
                    }

                    former != null && dimEnd(day, former.at, mergedWindows) > former.end -> {
                        dropped += "${DisplayWeek.key(day)}: dim time $dim dropped, it would last into the next day's window"
                        result.copy(dim = null)
                    }

                    else -> {
                        result
                    }
                }
            }
        return Result(DisplayWeek.of(days), dropped)
    }

    /** A dim time of the former schedule at a minute of its day and the end of its window, in minutes from that day's start. */
    private class FormerDim(
        val at: Int,
        val end: Int,
    )

    /**
     * Where the dim period from [at] on [day] ends in the week of [windows], in minutes from the start of [day], as
     * `DisplaySchedule.dimAt` has it: at the end of the on period, or at the midnight before a next day that is on all day.
     */
    private fun dimEnd(
        day: DayOfWeek,
        at: Int,
        windows: Map<DayOfWeek, List<IntRange>>,
    ): Int {
        val end = windows.getValue(day).first { at in it }.last + 1
        if (end < DisplayDay.MINUTES_PER_DAY) return end
        val tail = windows.getValue(day.plus(1)).firstOrNull()?.takeIf { it.first == 0 } ?: return end
        return if (tail.last + 1 == DisplayDay.MINUTES_PER_DAY) end else end + tail.last + 1
    }

    private fun merge(ranges: List<IntRange>): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (r in ranges.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last + 1) out[out.size - 1] = last.first..maxOf(last.last, r.last) else out += r
        }
        return out
    }

    private fun window(value: kotlinx.serialization.json.JsonElement?): Window? {
        val o = (value as? JsonObject) ?: return null

        fun text(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(DisplayDay.TIME::matches)
        val on = text("on") ?: return null
        val off = text("off") ?: return null
        return Window(on, off, text("dim"))
    }
}
