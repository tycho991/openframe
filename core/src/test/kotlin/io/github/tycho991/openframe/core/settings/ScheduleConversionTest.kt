package io.github.tycho991.openframe.core.settings

import io.github.tycho991.openframe.core.display.DisplaySchedule
import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.store.JsonStore
import io.github.tycho991.openframe.core.testing.TestClock
import io.github.tycho991.openframe.core.testing.Window
import io.github.tycho991.openframe.core.testing.day
import kotlinx.coroutines.test.TestScope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

/** Spec `display-schedule` › Schedule stored before the weekly plan; design decision 6 of `weekly-display-schedule`. */
class ScheduleConversionTest {
    @TempDir
    lateinit var dir: File

    private val clock = TestClock()
    private val log = AppLog(clock)
    private val file get() = File(dir, "settings.json")

    private fun repo(): SettingsRepository =
        SettingsRepository(JsonStore(file, StoredSettings.serializer(), TestScope(), log), "PFF_1024", log).also { it.load() }

    private fun convert(
        weekdays: Window,
        weekend: Window,
    ) = ScheduleConversion.convert(weekdays, weekend)

    @Test
    fun `Default windows`() {
        file.writeText(
            """{"values":{"displaySchedule":{"enabled":true,"weekdays":{"on":"07:00","off":"22:00","dim":null},""" +
                """"weekend":{"on":"08:00","off":"23:00","dim":null}}},"version":3}""",
        )
        val d = repo().settings.value.displaySchedule
        assertTrue(d.enabled)
        assertEquals(DisplayWeek(), d.week)
    }

    @Test
    fun `Weekday window across midnight`() {
        val result = convert(Window("07:00", "01:00", "23:30"), Window("08:00", "23:00"))
        val evening = day("07:00-24:00", dim = "23:30")
        val tailAndEvening = day("00:00-01:00", "07:00-24:00", dim = "23:30")
        assertEquals(
            DisplayWeek(
                monday = evening,
                tuesday = tailAndEvening,
                wednesday = tailAndEvening,
                thursday = tailAndEvening,
                friday = tailAndEvening,
                saturday = day("00:00-01:00", "08:00-23:00"),
                sunday = day("08:00-23:00"),
            ),
            result.week,
        )
        assertEquals(emptyList<String>(), result.dropped)
    }

    @Test
    fun `Equal times`() {
        val week = convert(Window("07:00", "22:00"), Window("08:00", "08:00", "21:00")).week
        assertEquals(day("00:00-24:00", dim = "21:00"), week.saturday)
        assertEquals(day("00:00-24:00", dim = "21:00"), week.sunday)
        assertEquals(day("07:00-22:00"), week.monday)
    }

    @Test
    fun `Sunday's tail on Monday`() {
        val week = convert(Window("07:00", "22:00"), Window("08:00", "02:00", "01:00")).week
        assertEquals(day("00:00-02:00", "07:00-22:00", dim = "01:00"), week.monday)
        assertEquals(day("00:00-02:00", "08:00-24:00", dim = "01:00"), week.sunday)
        assertEquals(day("08:00-24:00"), week.saturday)
    }

    @Test
    fun `Two dim times on Saturday keep the evening's`() {
        val result = convert(Window("20:00", "01:00", "00:30"), Window("08:00", "23:00", "22:00"))
        assertEquals(day("00:00-01:00", "08:00-23:00", dim = "22:00"), result.week.saturday)
        assertEquals(listOf("saturday: dim time 00:30 dropped, 22:00 kept"), result.dropped)
    }

    @Test
    fun `A dim time at the start of a day is dropped`() {
        val result = convert(Window("08:00", "08:00", "00:00"), Window("08:00", "23:00"))
        assertEquals(day("00:00-24:00"), result.week.monday)
        assertEquals(5, result.dropped.size)
    }

    /** Spec `display-schedule`: Converted dim times that would hold longer. */
    @Test
    fun `Friday night into a long Saturday`() {
        val result = convert(Window("20:00", "02:00", "22:00"), Window("01:00", "23:00"))
        assertEquals(day("00:00-02:00", "20:00-24:00"), result.week.friday)
        assertEquals("22:00", result.week.monday.dim)
        assertEquals("22:00", result.week.thursday.dim)
        assertEquals(listOf("friday: dim time 22:00 dropped, it would last into the next day's window"), result.dropped)
    }

    @Test
    fun `A dim time after midnight in a window that overlaps the day's is dropped`() {
        val result = convert(Window("20:00", "02:00", "01:00"), Window("01:30", "23:00"))
        assertEquals(day("00:00-23:00"), result.week.saturday)
        assertEquals("01:00", result.week.friday.dim)
        assertEquals(1, result.dropped.size)
    }

    @Test
    fun `A dim time before a day that is on all day stays`() {
        val result = convert(Window("07:00", "00:00", "22:00"), Window("08:00", "08:00"))
        assertEquals("22:00", result.week.friday.dim)
        assertEquals(emptyList<String>(), result.dropped)
    }

    /** Spec `display-schedule`: Converted dim time at midnight. */
    @Test
    fun `Dimmed from midnight`() {
        val result = convert(Window("18:00", "02:00", "00:00"), Window("08:00", "23:00"))
        assertEquals(day("18:00-24:00", dim = "23:59"), result.week.monday)
        assertEquals(day("00:00-02:00", "18:00-24:00", dim = "23:59"), result.week.friday)
        assertEquals(day("00:00-02:00", "08:00-23:00"), result.week.saturday)
        assertEquals(emptyList<String>(), result.dropped)
        val settings = DisplayScheduleSettings(enabled = true, week = result.week)
        val at = ZonedDateTime.parse("2026-10-24T01:59:00Z")
        assertEquals(Instant.parse("2026-10-24T02:00:00Z"), DisplaySchedule.dimAt(at, settings)?.end)
    }

    /** For any stored windows the week switches as before and never dims when the stored windows did not, but for 23:59. */
    @Test
    fun `A converted week never dims longer than before`() {
        val random = Random(7)
        val times = listOf("00:00", "00:30", "01:00", "02:00", "07:00", "08:00", "20:00", "22:00", "23:00")
        val zone = ZoneId.of("UTC")

        fun window(): Window {
            val on = times.random(random)
            val off = times.random(random)
            val fits = times.filter { dim -> if (on < off) dim > on && dim < off else on == off || dim > on || dim < off }
            return Window(on, off, fits.randomOrNull(random))
        }
        var dropped = 0
        repeat(60) {
            val former = FormerSchedule(window(), window())
            val result = convert(former.weekdays, former.weekend)
            dropped += result.dropped.count { it.endsWith("it would last into the next day's window") }
            val settings = DisplayScheduleSettings(enabled = true, week = result.week)
            var at = ZonedDateTime.parse("2026-10-19T00:00:00Z").withZoneSameInstant(zone)
            repeat(7 * 48) {
                assertEquals(FormerDisplaySchedule.periodAt(at, former), DisplaySchedule.periodAt(at, settings), "$former at $at")
                if (DisplaySchedule.dimAt(at, settings) != null) {
                    assertNotNull(FormerDisplaySchedule.dimAt(at, former), "$former dims at $at: ${result.week}")
                }
                at = at.plusMinutes(30)
            }
        }
        assertTrue(dropped > 0, "the sample holds such windows")
    }

    @Test
    fun `Overlapping tail and evening merge`() {
        val week = convert(Window("20:00", "09:00"), Window("08:00", "23:00")).week
        assertEquals(day("00:00-23:00"), week.saturday)
    }

    @Test
    fun `Not written back at load`() {
        val stored =
            """{"values":{"displaySchedule":{"enabled":false,"weekdays":{"on":"06:00","off":"21:00","dim":null}}},"version":3}"""
        file.writeText(stored)
        val r = repo()
        assertEquals(day("06:00-21:00"), r.settings.value.displaySchedule.week.monday)
        assertEquals(stored, file.readText())
    }

    @Test
    fun `A stored week wins over stored windows`() {
        file.writeText(
            """{"values":{"displaySchedule":{"weekdays":{"on":"06:00","off":"21:00"},"week":{"monday":{"windows":["05:00-06:00"],""" +
                """"dim":null},"tuesday":{"windows":[],"dim":null},"wednesday":{"windows":[],"dim":null},"thursday":""" +
                """{"windows":[],"dim":null},"friday":{"windows":[],"dim":null},"saturday":{"windows":[],"dim":null},""" +
                """"sunday":{"windows":[],"dim":null}}}},"version":3}""",
        )
        assertEquals(
            day("05:00-06:00"),
            repo()
                .settings.value.displaySchedule.week.monday,
        )
    }

    /**
     * Stored windows whose week switches and dims as before. Left out are the known differences: a day that gets two
     * dim times, a dim time of 00:00 (a minute early), a window across midnight that touches or overlaps the next day's
     * window (its dim time is dropped, see above), and a dim period across midnight into a day that is on all day (it ends at that midnight).
     */
    private val formerSchedules =
        listOf(
            FormerSchedule(Window("07:00", "22:00"), Window("08:00", "23:00")),
            FormerSchedule(Window("07:00", "22:00", "20:30"), Window("08:00", "23:00", "21:00")),
            FormerSchedule(Window("07:00", "01:00", "23:30"), Window("08:00", "23:00", "22:00")),
            FormerSchedule(Window("07:00", "01:00", "00:30"), Window("09:00", "00:30")),
            FormerSchedule(Window("06:00", "06:00", "21:00"), Window("08:00", "23:00", "22:00")),
            FormerSchedule(Window("07:00", "22:00", "21:50"), Window("02:30", "23:00")),
            FormerSchedule(Window("07:00", "22:00"), Window("08:00", "02:30", "01:00")),
            FormerSchedule(Window("09:00", "08:00"), Window("08:00", "23:00")),
        )

    @Test
    fun `Same periods as before`() {
        val zones = listOf(ZoneId.of("Europe/Berlin"), ZoneId.of("America/New_York"))
        val step = Duration.ofMinutes(13)
        for (former in formerSchedules) {
            val settings = DisplayScheduleSettings(enabled = true, week = convert(former.weekdays, former.weekend).week)
            for (zone in zones) {
                var moment = Instant.parse("2026-01-01T00:00:00Z")
                val end = Instant.parse("2027-01-01T00:00:00Z")
                while (moment < end) {
                    val at = ZonedDateTime.ofInstant(moment, zone)
                    val what = "$former in $zone at $at"
                    assertEquals(FormerDisplaySchedule.periodAt(at, former), DisplaySchedule.periodAt(at, settings), what)
                    assertEquals(FormerDisplaySchedule.dimAt(at, former), DisplaySchedule.dimAt(at, settings), what)
                    assertEquals(FormerDisplaySchedule.nightAfterDim(at, former), DisplaySchedule.nightAfterDim(at, settings), what)
                    moment += step
                }
            }
        }
    }
}
