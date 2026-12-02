package io.github.tycho991.openframe.core.display

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs

/**
 * Design decision 1: the sun's crossings against the times of the US Naval Observatory's calculator
 * (aa.usno.navy.mil, `rstt/oneday`, UTC), an implementation independent of the NOAA equations used here. Each
 * computed time lies within a minute of the published one, which is rounded to the minute.
 */
class SolarPositionTest {
    private class Day(
        val latitude: Double,
        val longitude: Double,
        val date: String,
        /** Civil dawn, sunrise, sunset, civil dusk as `HH:MM` UTC; `null` where it does not occur. */
        val dawn: String?,
        val sunrise: String?,
        val sunset: String?,
        val dusk: String?,
    )

    private val days =
        listOf(
            Day(51.0, 10.0, "2026-03-20", "04:50", "05:23", "17:33", "18:06"),
            Day(51.0, 10.0, "2026-06-21", "02:19", "03:05", "19:38", "20:25"),
            Day(51.0, 10.0, "2026-09-23", "04:35", "05:08", "17:16", "17:49"),
            Day(51.0, 10.0, "2026-12-21", "06:41", "07:21", "15:15", "15:55"),
            Day(0.0, 0.0, "2026-03-20", "05:44", "06:04", "18:11", "18:31"),
            Day(0.0, 0.0, "2026-06-21", "05:36", "05:58", "18:05", "18:28"),
            Day(0.0, 0.0, "2026-09-23", "05:28", "05:49", "17:56", "18:16"),
            Day(0.0, 0.0, "2026-12-21", "05:32", "05:54", "18:02", "18:24"),
            Day(70.0, 25.0, "2026-03-20", "03:19", "04:20", "16:37", "17:39"),
            Day(70.0, 25.0, "2026-06-21", null, null, null, null),
            Day(70.0, 25.0, "2026-09-23", "03:02", "04:03", "16:19", "17:20"),
            Day(70.0, 25.0, "2026-12-21", "08:14", null, null, "12:22"),
        )

    private fun crossings(
        day: Day,
        zone: ZoneId = ZoneOffset.UTC,
    ) = SolarPosition.crossings(
        LocalDate.parse(day.date),
        zone,
        day.latitude,
        day.longitude,
        SolarPosition.SUNRISE,
        SolarPosition.CIVIL,
    )

    private fun assertNear(
        expected: String?,
        actual: Instant?,
        message: String,
    ) {
        if (expected == null) {
            assertEquals(null, actual, message)
            return
        }
        val published = Instant.parse("${message.substringBefore(' ')}T$expected:00Z")
        assertTrue(actual != null && abs(Duration.between(published, actual).seconds) <= 60, "$message: $actual, published $published")
    }

    @Test
    fun `Crossings at three places on the solstices and equinoxes are within a minute of the published times`() {
        for (day in days) {
            val c = crossings(day)
            val name = "${day.date} ${day.latitude}/${day.longitude}"
            assertNear(day.dawn, c.firstOrNull { it.limit == SolarPosition.CIVIL && it.rising }?.at, "$name dawn")
            assertNear(day.sunrise, c.firstOrNull { it.limit == SolarPosition.SUNRISE && it.rising }?.at, "$name sunrise")
            assertNear(day.sunset, c.firstOrNull { it.limit == SolarPosition.SUNRISE && !it.rising }?.at, "$name sunset")
            assertNear(day.dusk, c.firstOrNull { it.limit == SolarPosition.CIVIL && !it.rising }?.at, "$name dusk")
        }
    }

    @Test
    fun `A polar day and a polar night have no sunrise or sunset`() {
        val polarDay = days.first { it.latitude == 70.0 && it.date == "2026-06-21" }
        assertEquals(emptyList<SunCrossing>(), crossings(polarDay))
        assertTrue(SolarPosition.elevation(Instant.parse("2026-06-21T22:22:00Z"), 70.0, 25.0) > SolarPosition.SUNRISE)
        val polarNight = days.first { it.latitude == 70.0 && it.date == "2026-12-21" }
        assertTrue(crossings(polarNight).none { it.limit == SolarPosition.SUNRISE })
        assertTrue(SolarPosition.elevation(Instant.parse("2026-12-21T10:16:00Z"), 70.0, 25.0) < SolarPosition.SUNRISE)
    }

    @Test
    fun `The crossings of a day are in order and the same at every call`() {
        val day = days[3]
        val c = crossings(day)
        assertEquals(
            listOf(
                true to SolarPosition.CIVIL,
                true to SolarPosition.SUNRISE,
                false to SolarPosition.SUNRISE,
                false to SolarPosition.CIVIL,
            ),
            c.map { it.rising to it.limit },
        )
        assertEquals(c, crossings(day))
    }

    @Test
    fun `A local day in another zone is looked at from its own midnight`() {
        val berlin = ZoneId.of("Europe/Berlin")
        val c = SolarPosition.crossings(LocalDate.parse("2026-12-21"), berlin, 51.0, 10.0, SolarPosition.SUNRISE)
        assertEquals(2, c.size)
        assertEquals(Instant.parse("2026-12-21T07:21:00Z").epochSecond / 60, (c[0].at.epochSecond + 30) / 60, "sunrise ${c[0].at}")
    }
}
