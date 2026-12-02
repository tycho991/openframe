package io.github.tycho991.openframe.core.display

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** A moment at which the sun passes the elevation [limit], [rising] or setting. */
data class SunCrossing(
    val at: Instant,
    val limit: Double,
    val rising: Boolean,
)

/**
 * The sun's elevation by the equations of the NOAA solar calculator, without atmospheric refraction (design decision 1
 * of `sun-dimming`): the limits [SUNRISE] and [CIVIL] already include it. Crossings are found by stepping through a
 * local day in 10-minute steps and bisecting each change of sign to a second, so a polar day or night simply has none.
 */
object SolarPosition {
    /** Sunrise and sunset: standard refraction and the sun's radius, in degrees. */
    const val SUNRISE = -0.833

    /** The end of civil dusk and the start of civil dawn, in degrees. */
    const val CIVIL = -6.0

    private const val STEP_MS = 10 * 60_000L
    private const val PRECISION_MS = 1_000L
    private const val DAY_MS = 86_400_000L

    /** The sun's elevation above the horizon in degrees at [instant], seen from [latitude] and [longitude]. */
    fun elevation(
        instant: Instant,
        latitude: Double,
        longitude: Double,
    ): Double = elevation(instant.toEpochMilli(), latitude, longitude)

    private fun elevation(
        millis: Long,
        latitude: Double,
        longitude: Double,
    ): Double {
        val julianDay = millis / DAY_MS.toDouble() + 2_440_587.5
        val t = (julianDay - 2_451_545.0) / 36_525.0
        val meanLongitude = (280.46646 + t * (36_000.76983 + t * 0.0003032)).mod(360.0)
        val meanAnomaly = rad(357.52911 + t * (35_999.05029 - 0.0001537 * t))
        val eccentricity = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val centre =
            sin(meanAnomaly) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
                sin(2 * meanAnomaly) * (0.019993 - 0.000101 * t) + sin(3 * meanAnomaly) * 0.000289
        val omega = rad(125.04 - 1934.136 * t)
        val apparentLongitude = rad(meanLongitude + centre - 0.00569 - 0.00478 * sin(omega))
        val meanObliquity = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        val obliquity = rad(meanObliquity + 0.00256 * cos(omega))
        val declination = asin(sin(obliquity) * sin(apparentLongitude))
        val y = tan(obliquity / 2).let { it * it }
        val l0 = rad(meanLongitude)
        val e = eccentricity
        val m = meanAnomaly
        val equationOfTimeMinutes =
            4 *
                Math.toDegrees(
                    y * sin(2 * l0) - 2 * e * sin(m) + 4 * e * y * sin(m) * cos(2 * l0) - 0.5 * y * y * sin(4 * l0) -
                        1.25 * e * e * sin(2 * m),
                )
        val minuteOfDay = millis.mod(DAY_MS) / 60_000.0
        val trueSolarTime = (minuteOfDay + equationOfTimeMinutes + 4 * longitude).mod(1440.0)
        val hourAngle = rad(trueSolarTime / 4 - 180)
        val lat = rad(latitude)
        val cosZenith = sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)
        return 90 - Math.toDegrees(acos(cosZenith.coerceIn(-1.0, 1.0)))
    }

    /**
     * The crossings of every limit in [limits] during [date] in [zone], in order of time. The steps start at the
     * start of the day, so the same day always gives the same moments.
     */
    fun crossings(
        date: LocalDate,
        zone: ZoneId,
        latitude: Double,
        longitude: Double,
        vararg limits: Double,
    ): List<SunCrossing> {
        val result = ArrayList<SunCrossing>()
        var a = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end =
            date
                .plusDays(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
        var ea = elevation(a, latitude, longitude)
        while (a < end) {
            val b = minOf(a + STEP_MS, end)
            val eb = elevation(b, latitude, longitude)
            for (limit in limits) {
                if ((ea < limit) != (eb < limit)) result += bisect(a, b, ea < limit, latitude, longitude, limit)
            }
            a = b
            ea = eb
        }
        result.sortBy { it.at }
        return result
    }

    private fun bisect(
        start: Long,
        end: Long,
        rising: Boolean,
        latitude: Double,
        longitude: Double,
        limit: Double,
    ): SunCrossing {
        var a = start
        var b = end
        while (b - a > PRECISION_MS) {
            val mid = a + (b - a) / 2
            val below = elevation(mid, latitude, longitude) < limit
            // Rising, the sun is below the limit before the crossing; setting, it is above it.
            if (below == rising) a = mid else b = mid
        }
        return SunCrossing(Instant.ofEpochMilli(b), limit, rising)
    }

    private fun rad(degrees: Double) = Math.toRadians(degrees)
}
