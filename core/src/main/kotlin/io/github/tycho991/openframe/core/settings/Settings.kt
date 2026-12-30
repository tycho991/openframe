package io.github.tycho991.openframe.core.settings

import io.github.tycho991.openframe.core.platform.PlatformInfo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.util.Locale

@Serializable
enum class Order {
    @SerialName("shuffle")
    SHUFFLE,

    @SerialName("chronological")
    CHRONOLOGICAL,
}

@Serializable
enum class Transition {
    @SerialName("fade")
    FADE,

    @SerialName("slide")
    SLIDE,

    @SerialName("none")
    NONE,
}

@Serializable
enum class FillMode {
    /** Crops at most [io.github.tycho991.openframe.core.library.Presentation.AUTO_MAX_CROP], the rest becomes borders. */
    @SerialName("auto")
    AUTO,

    @SerialName("fill")
    FILL,

    @SerialName("fit")
    FIT,
}

@Serializable
enum class Orientation {
    @SerialName("landscape")
    LANDSCAPE,

    @SerialName("portrait")
    PORTRAIT,
}

/** A corner of the screen, for the clock and for the caption. */
@Serializable
enum class Corner {
    @SerialName("top-left")
    TOP_LEFT,

    @SerialName("top-right")
    TOP_RIGHT,

    @SerialName("bottom-left")
    BOTTOM_LEFT,

    @SerialName("bottom-right")
    BOTTOM_RIGHT,
}

@Serializable
enum class ClockFormat {
    @SerialName("24h")
    H24,

    @SerialName("12h")
    H12,
}

@Serializable
enum class FrameLanguage {
    @SerialName("auto")
    AUTO,

    @SerialName("de")
    DE,

    @SerialName("en")
    EN,
    ;

    /**
     * The locale of the frame's texts, its clock's date and its place names: `auto` follows the system, otherwise the
     * chosen language applies.
     */
    fun locale(platform: PlatformInfo): Locale =
        when (this) {
            AUTO -> platform.systemLocale
            DE -> Locale.GERMAN
            EN -> Locale.ENGLISH
        }
}

@Serializable
data class ClockSettings(
    val enabled: Boolean = true,
    val position: Corner = Corner.BOTTOM_RIGHT,
    val sizePercent: Int = 100,
    val format: ClockFormat = ClockFormat.H24,
)

/**
 * The caption over the photo (spec `slideshow-display`, "Caption over the photo"): it always shows the comment; the
 * album title and the place are switched on here. It may share its corner with the clock.
 */
@Serializable
data class CaptionSettings(
    val albumTitle: Boolean = false,
    val place: Boolean = false,
    val position: Corner = Corner.BOTTOM_LEFT,
)

/**
 * One day of the display schedule (spec `display-schedule` › Schedule settings): up to [MAX_WINDOWS] on [windows] as
 * `HH:MM-HH:MM` within the day, the end up to `24:00`, and the time from which the schedule dims, `null` for none.
 */
@Serializable
data class DisplayDay(
    val windows: List<String> = emptyList(),
    val dim: String? = null,
) {
    /** The windows in minutes of the day, sorted by start; a window that does not parse is left out. */
    fun ranges(): List<IntRange> = windows.mapNotNull(::range).sortedBy { it.first }

    /** The windows, merged where they touch or overlap, in minutes of the day, the end exclusive. */
    fun merged(): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (r in ranges()) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last + 1) {
                out[out.size - 1] = last.first..maxOf(last.last, r.last)
            } else {
                out += r
            }
        }
        return out
    }

    /** The windows cover the whole day. */
    fun wholeDay(): Boolean = merged().singleOrNull()?.let { it.first == 0 && it.last == MINUTES_PER_DAY - 1 } ?: false

    /** The dim time lies after the start and before the end of one of the windows (spec `display-schedule` › Dim settings). */
    fun dimFits(): Boolean {
        val d = dim ?: return true
        val m = minutes(d)
        return ranges().any { m > it.first && m <= it.last }
    }

    companion object {
        const val MAX_WINDOWS = 4
        const val MINUTES_PER_DAY = 24 * 60
        val TIME = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")
        val WINDOW = Regex("^(([01]\\d|2[0-3]):[0-5]\\d)-(([01]\\d|2[0-3]):[0-5]\\d|24:00)$")

        fun minutes(time: String): Int = time.substring(0, 2).toInt() * 60 + time.substring(3, 5).toInt()

        fun time(minutes: Int): String = "${(minutes / 60).toString().padStart(2, '0')}:${(minutes % 60).toString().padStart(2, '0')}"

        /** The window as minutes of the day, the end exclusive (`06:00-08:00` is 360..479); `null` if it is not one. */
        fun range(window: String): IntRange? {
            val m = WINDOW.matchEntire(window) ?: return null
            val start = minutes(m.groupValues[1])
            val end = minutes(m.groupValues[3])
            return if (start < end) start until end else null
        }

        fun window(
            start: Int,
            end: Int,
        ): String = "${time(start)}-${time(end)}"
    }
}

/** The days of the display schedule from Monday to Sunday (spec `display-schedule` › Schedule settings). */
@Serializable
data class DisplayWeek(
    val monday: DisplayDay = WORKDAY,
    val tuesday: DisplayDay = WORKDAY,
    val wednesday: DisplayDay = WORKDAY,
    val thursday: DisplayDay = WORKDAY,
    val friday: DisplayDay = WORKDAY,
    val saturday: DisplayDay = WEEKEND,
    val sunday: DisplayDay = WEEKEND,
) {
    fun day(day: DayOfWeek): DisplayDay =
        when (day) {
            DayOfWeek.MONDAY -> monday
            DayOfWeek.TUESDAY -> tuesday
            DayOfWeek.WEDNESDAY -> wednesday
            DayOfWeek.THURSDAY -> thursday
            DayOfWeek.FRIDAY -> friday
            DayOfWeek.SATURDAY -> saturday
            DayOfWeek.SUNDAY -> sunday
        }

    fun with(
        day: DayOfWeek,
        value: DisplayDay,
    ): DisplayWeek =
        when (day) {
            DayOfWeek.MONDAY -> copy(monday = value)
            DayOfWeek.TUESDAY -> copy(tuesday = value)
            DayOfWeek.WEDNESDAY -> copy(wednesday = value)
            DayOfWeek.THURSDAY -> copy(thursday = value)
            DayOfWeek.FRIDAY -> copy(friday = value)
            DayOfWeek.SATURDAY -> copy(saturday = value)
            DayOfWeek.SUNDAY -> copy(sunday = value)
        }

    val days: List<DisplayDay> get() = DayOfWeek.entries.map(::day)

    companion object {
        val WORKDAY = DisplayDay(listOf("07:00-22:00"))
        val WEEKEND = DisplayDay(listOf("08:00-23:00"))

        /** The JSON key of [day], `monday` to `sunday`. */
        fun key(day: DayOfWeek): String = day.name.lowercase(Locale.ROOT)

        fun of(days: Map<DayOfWeek, DisplayDay>): DisplayWeek =
            DayOfWeek.entries.fold(DisplayWeek()) { w, d -> w.with(d, days.getValue(d)) }
    }
}

/** What the schedule dims by (spec `display-schedule` › Dim mode). */
@Serializable
enum class DimMode {
    /** From each day's dim time, fading over 30 minutes. */
    @SerialName("fixed")
    FIXED,

    /** By the sun's elevation at the frame's place. */
    @SerialName("sun")
    SUN,
}

/**
 * Where the frame stands (spec `display-schedule` › Place of the frame), as a place search result: names in the
 * language in which it was chosen, coordinates in degrees. It stays on the frame; the log never names it.
 */
@Serializable
data class FramePlace(
    val name: String,
    val region: String?,
    val country: String?,
    val countryCode: String?,
    val latitude: Double,
    val longitude: Double,
) {
    companion object {
        /** Characters of the name, the region and the country. */
        const val NAME_MAX_LENGTH = 200
        val LATITUDE = -90..90
        val LONGITUDE = -180..180
        val COUNTRY_CODE = Regex("^[A-Z]{2}$")
    }
}

/** The display schedule (spec `display-schedule`), apart from the arithmetic in `display.DisplaySchedule`. */
@Serializable
data class DisplayScheduleSettings(
    val enabled: Boolean = false,
    val week: DisplayWeek = DisplayWeek(),
    val wakeMinutes: Int = 5,
    /** Brightness in percent at night. */
    val dimLevel: Int = 20,
    val dimMode: DimMode = DimMode.FIXED,
    /** Needed for [DimMode.SUN]. */
    val place: FramePlace? = null,
) {
    companion object {
        val WAKE_MINUTES = 1..120
        val DIM_LEVEL = 1..100
    }
}

/** How the frame sets the brightness (spec `display-brightness` › Modes of the brightness). */
@Serializable
enum class BrightnessMode {
    /** Android's brightness is left alone, except while the schedule dims. */
    @SerialName("system")
    SYSTEM,

    @SerialName("manual")
    MANUAL,

    /** Android's automatic brightness, only with a light sensor. */
    @SerialName("auto")
    AUTO,
}

@Serializable
data class BrightnessSettings(
    val mode: BrightnessMode = BrightnessMode.SYSTEM,
    /** Brightness in percent for [BrightnessMode.MANUAL]. */
    val level: Int = 80,
) {
    companion object {
        val LEVEL = 1..100
    }
}

/** What the device allows for the brightness, checked when a client changes the mode. */
data class BrightnessSupport(
    /** openframe may modify system settings. */
    val available: Boolean,
    /** The device has a light sensor. */
    val autoSupported: Boolean,
)

/**
 * The frame's settings as the API delivers them. The default values are
 * documented in spec `frame-settings`. The "local only" mode is not part
 * of them, see [SettingsRepository.localOnly].
 */
@Serializable
data class Settings(
    val name: String,
    val intervalSeconds: Int = 30,
    val order: Order = Order.SHUFFLE,
    val transition: Transition = Transition.FADE,
    val transitionDurationMs: Int = 1500,
    val fillMode: FillMode = FillMode.AUTO,
    val orientation: Orientation = Orientation.LANDSCAPE,
    val clock: ClockSettings = ClockSettings(),
    val caption: CaptionSettings = CaptionSettings(),
    val language: FrameLanguage = FrameLanguage.AUTO,
    val cacheBudgetMb: Int = 1000,
    val displaySchedule: DisplayScheduleSettings = DisplayScheduleSettings(),
    /** The frame checks GitHub for a new version by itself (spec `app-update`, "Automatic check"). */
    val autoUpdateCheck: Boolean = true,
    val brightness: BrightnessSettings = BrightnessSettings(),
    /** Videos play their sound at the media volume; off, they play muted (spec `frame-settings` › Sound of videos setting). */
    val videoSound: Boolean = false,
) {
    companion object {
        const val NAME_MAX_LENGTH = 64
        val INTERVAL_SECONDS = 5..86_400
        val TRANSITION_DURATION_MS = 0..5000
        val CLOCK_SIZE_PERCENT = 50..300
        val CACHE_BUDGET_MB = 100..10_000

        /** Default values. The name is the device model. */
        fun defaults(model: String) = Settings(name = model.take(NAME_MAX_LENGTH).ifBlank { "openframe" })
    }
}
