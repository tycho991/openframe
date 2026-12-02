package io.github.tycho991.openframe.core.display

import io.github.tycho991.openframe.core.platform.RawBrightness
import io.github.tycho991.openframe.core.settings.BrightnessMode
import io.github.tycho991.openframe.core.settings.BrightnessSettings
import io.github.tycho991.openframe.core.settings.DimMode
import io.github.tycho991.openframe.core.settings.DisplayScheduleSettings
import io.github.tycho991.openframe.core.settings.FramePlace
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/** What the frame sets Android's brightness to. */
sealed interface BrightnessTarget {
    data class Level(
        val level: Int,
    ) : BrightnessTarget

    /** A step of a fade, on Android's raw scale. */
    data class Raw(
        val value: Int,
    ) : BrightnessTarget

    data object Auto : BrightnessTarget

    /** Back to what Android had when dimming began in mode `system`. */
    data class Restore(
        val raw: RawBrightness,
    ) : BrightnessTarget
}

/**
 * A brightness a client set during a dim period or the night after one (spec `display-brightness` › Brightness now).
 * It holds while the dim stretch that starts at [start] lasts; [id] tells two requests apart, so that each one is
 * applied even with the same level.
 */
data class BrightnessOverride(
    val level: Int,
    val start: Instant,
    val id: Long,
)

/** What the brightness decision depends on, collected by [DisplayController]. */
data class BrightnessInputs(
    val brightness: BrightnessSettings,
    val schedule: DisplayScheduleSettings,
    /** openframe may modify system settings. */
    val available: Boolean,
    val override: BrightnessOverride?,
    /** What Android had when the dim period began in modes `system` and `auto`, `null` without one. */
    val snapshot: RawBrightness?,
)

/**
 * The desired brightness: [target], or `null` to leave Android's brightness alone. [dimStart] is the start of the
 * current dim stretch (a dim period, or the night after one), `null` outside one. [edge] identifies why: the frame
 * writes only when it changes, so that a change on the device holds until the next one (design decision 4 of
 * `add-display-brightness`). While [fading] the frame also writes each new value of the same edge (design decision 3
 * of `sun-dimming`).
 */
data class BrightnessDecision(
    val target: BrightnessTarget?,
    val dimStart: Instant?,
    val edge: Any?,
    val fading: Boolean = false,
) {
    /** The schedule dims at the moment. */
    val dimmed: Boolean get() = dimStart != null
}

/**
 * Where the moment lies in a dim stretch: the stretch starts at [start] (for the override, the snapshot and `dimmed`),
 * the phase in it at [phaseStart]. [fade] is the share of the way from the day brightness to the dim level while a
 * fade runs, `null` while the dim level holds.
 */
data class DimStretch(
    val start: Instant,
    val phaseStart: Instant,
    val fade: Double?,
)

/** The desired brightness (design decisions 2 and 3 of `sun-dimming`). Pure, so that it is tested without time passing. */
object BrightnessPolicy {
    /** The length of the fade from a fixed dim time. */
    const val FADE_MS = 30 * 60_000L

    /** Days looked back for the last crossing; the polar night at 70° N lasts about 60. */
    private const val SEARCH_DAYS = 200L

    private data class DimEdge(
        val start: Instant,
        val level: Int,
    )

    private data class FadeEdge(
        val start: Instant,
        val level: Int,
        val brightness: BrightnessSettings,
    )

    private data class OverrideEdge(
        val id: Long,
    )

    private data class StoredEdge(
        val brightness: BrightnessSettings,
    )

    fun decide(
        inputs: BrightnessInputs,
        now: Instant,
        zone: ZoneId,
    ): BrightnessDecision {
        if (!inputs.available) return BrightnessDecision(null, null, null)
        val stretch = dimStretch(inputs.schedule, now, zone) ?: return stored(inputs)
        val override = inputs.override
        if (override != null && override.start == stretch.start) {
            return BrightnessDecision(BrightnessTarget.Level(override.level), stretch.start, OverrideEdge(override.id))
        }
        val level = inputs.schedule.dimLevel
        val fade =
            stretch.fade ?: return BrightnessDecision(BrightnessTarget.Level(level), stretch.start, DimEdge(stretch.phaseStart, level))
        val night = BrightnessScale.toRaw(level)
        val day = dayRaw(inputs) ?: night
        return BrightnessDecision(
            BrightnessTarget.Raw(interpolate(day, night, fade)),
            stretch.start,
            FadeEdge(stretch.phaseStart, level, inputs.brightness),
            fading = true,
        )
    }

    private fun stored(inputs: BrightnessInputs): BrightnessDecision {
        val stored = inputs.brightness
        val target =
            when (stored.mode) {
                BrightnessMode.MANUAL -> BrightnessTarget.Level(stored.level)
                BrightnessMode.AUTO -> BrightnessTarget.Auto
                BrightnessMode.SYSTEM -> inputs.snapshot?.let { BrightnessTarget.Restore(it) }
            }
        return BrightnessDecision(target, null, StoredEdge(stored))
    }

    /** The brightness a fade falls from and rises to (spec `display-schedule` › Day brightness). */
    private fun dayRaw(inputs: BrightnessInputs): Int? =
        when (inputs.brightness.mode) {
            BrightnessMode.MANUAL -> BrightnessScale.toRaw(inputs.brightness.level)
            BrightnessMode.AUTO, BrightnessMode.SYSTEM -> inputs.snapshot?.value
        }

    /**
     * The raw value [fade] of the way from [day] to [night], by equal ratios in equal times (spec `display-schedule` ›
     * Smooth fades).
     */
    fun interpolate(
        day: Int,
        night: Int,
        fade: Double,
    ): Int {
        val from = ln(day.coerceAtLeast(1).toDouble())
        val to = ln(night.coerceAtLeast(1).toDouble())
        return exp(from + fade.coerceIn(0.0, 1.0) * (to - from)).roundToInt()
    }

    /** The start of the dim stretch around [now], `null` outside one. */
    fun dimStart(
        schedule: DisplayScheduleSettings,
        now: Instant,
        zone: ZoneId,
    ): Instant? = dimStretch(schedule, now, zone)?.start

    /**
     * The dim stretch around [now]. In mode `fixed`: a dim period with its fade, or the night after one, which keeps
     * the dim level for a display woken or switched on by hand (spec `display-schedule` › Dimmed during the night). In
     * mode `sun`: from sunset to sunrise (› Dim period by the sun). A clock that is not set yet counts as no schedule,
     * as for the display.
     */
    fun dimStretch(
        schedule: DisplayScheduleSettings,
        now: Instant,
        zone: ZoneId,
    ): DimStretch? {
        if (!schedule.enabled || !DisplayPolicy.clockSet(now)) return null
        return when (schedule.dimMode) {
            DimMode.FIXED -> fixedStretch(schedule, now, zone)
            DimMode.SUN -> schedule.place?.let { sunStretch(it, now, zone) }
        }
    }

    private fun fixedStretch(
        schedule: DisplayScheduleSettings,
        now: Instant,
        zone: ZoneId,
    ): DimStretch? {
        val at = ZonedDateTime.ofInstant(now, zone)
        val dim = DisplaySchedule.dimAt(at, schedule)
        if (dim != null) {
            val elapsed = now.toEpochMilli() - dim.start.toEpochMilli()
            return if (elapsed < FADE_MS) {
                DimStretch(dim.start, dim.start, elapsed.toDouble() / FADE_MS)
            } else {
                DimStretch(dim.start, dim.start.plusMillis(FADE_MS), null)
            }
        }
        val night = DisplaySchedule.nightAfterDim(at, schedule)?.start ?: return null
        return DimStretch(night, night, null)
    }

    /**
     * The phase after the last crossing before [now]: the evening fade after sunset, the night after civil dusk, the
     * morning fade after civil dawn, and the day after sunrise (design decision 3 of `sun-dimming`).
     */
    private fun sunStretch(
        place: FramePlace,
        now: Instant,
        zone: ZoneId,
    ): DimStretch? {
        val last = lastCrossing(place, now, zone) { true }
        if (last == null) {
            // No crossing for months, only near a pole: the sun stays up or down, and the stretch has no known start.
            val elevation = SolarPosition.elevation(now, place.latitude, place.longitude)
            return if (elevation >= SolarPosition.SUNRISE) null else DimStretch(Instant.EPOCH, Instant.EPOCH, fade(elevation))
        }
        if (last.limit == SolarPosition.SUNRISE && last.rising) return null
        val sunset =
            if (last.limit == SolarPosition.SUNRISE) {
                last.at
            } else {
                lastCrossing(place, now, zone) { it.limit == SolarPosition.SUNRISE && !it.rising }?.at ?: Instant.EPOCH
            }
        val fade =
            if (last.limit == SolarPosition.CIVIL && !last.rising) {
                null
            } else {
                fade(SolarPosition.elevation(now, place.latitude, place.longitude))
            }
        return DimStretch(sunset, last.at, fade)
    }

    /** The share of the way to the dim level at [elevation]: 0 at sunrise or above, 1 at civil dusk or below. */
    private fun fade(elevation: Double): Double =
        ((SolarPosition.SUNRISE - elevation) / (SolarPosition.SUNRISE - SolarPosition.CIVIL)).coerceIn(0.0, 1.0)

    private fun lastCrossing(
        place: FramePlace,
        now: Instant,
        zone: ZoneId,
        matches: (SunCrossing) -> Boolean,
    ): SunCrossing? {
        val today = ZonedDateTime.ofInstant(now, zone).toLocalDate()
        for (days in 0..SEARCH_DAYS) {
            SolarPosition
                .crossings(today.minusDays(days), zone, place.latitude, place.longitude, SolarPosition.SUNRISE, SolarPosition.CIVIL)
                .lastOrNull { it.at <= now && matches(it) }
                ?.let { return it }
        }
        return null
    }
}
