package io.github.tycho991.openframe.core.settings

import io.github.tycho991.openframe.core.ValidationException
import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.store.JsonStore
import io.github.tycho991.openframe.core.testing.TestClock
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Spec `display-schedule` › Schedule settings and Device administration as precondition. */
class DisplayScheduleSettingsTest {
    @TempDir
    lateinit var dir: File

    private val log = AppLog(TestClock())
    private val file get() = File(dir, "settings.json")
    private var allowed = true

    private fun repo(): SettingsRepository =
        SettingsRepository(JsonStore(file, StoredSettings.serializer(), TestScope(), log), "PFF_1024", log) { allowed }
            .also { it.load() }

    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    private fun rejected(
        r: SettingsRepository,
        patch: String,
    ): Set<String> = assertThrows<ValidationException> { r.patch(json(patch)) }.fields.keys

    private fun week(r: SettingsRepository) = r.settings.value.displaySchedule.week

    @Test
    fun `Defaults`() {
        val d = repo().settings.value.displaySchedule
        assertFalse(d.enabled)
        for (day in listOf(d.week.monday, d.week.tuesday, d.week.wednesday, d.week.thursday, d.week.friday)) {
            assertEquals(DisplayDay(listOf("07:00-22:00")), day)
        }
        assertEquals(DisplayDay(listOf("08:00-23:00")), d.week.saturday)
        assertEquals(DisplayDay(listOf("08:00-23:00")), d.week.sunday)
        assertEquals(5, d.wakeMinutes)
    }

    @Test
    fun `Two windows on a day`() {
        val r = repo()
        val before = week(r)
        r.patch(json("""{"displaySchedule":{"week":{"tuesday":{"windows":["06:30-07:15","16:00-22:30"]}}}}"""))
        assertEquals(before.copy(tuesday = DisplayDay(listOf("06:30-07:15", "16:00-22:30"))), week(r))
    }

    @Test
    fun `Invalid time`() {
        val r = repo()
        val before = r.settings.value
        assertEquals(
            setOf("displaySchedule.week.monday.windows"),
            rejected(r, """{"displaySchedule":{"week":{"monday":{"windows":["07:00-24:30"]}}}}"""),
        )
        assertEquals(before, r.settings.value)
        assertEquals(0, r.version.value)
    }

    @Test
    fun `Only the weekend window`() {
        val r = repo()
        val before = week(r)
        r.patch(json("""{"displaySchedule":{"week":{"saturday":{"windows":["09:30-23:00"]},"sunday":{"windows":["09:30-23:00"]}}}}"""))
        val weekend = DisplayDay(listOf("09:30-23:00"))
        assertEquals(before.copy(saturday = weekend, sunday = weekend), week(r))
    }

    @Test
    fun `Overlapping windows`() {
        assertEquals(
            setOf("displaySchedule.week.monday.windows"),
            rejected(repo(), """{"displaySchedule":{"week":{"monday":{"windows":["06:00-09:00","08:00-10:00"]}}}}"""),
        )
    }

    @Test
    fun `Touching windows`() {
        val r = repo()
        r.patch(json("""{"displaySchedule":{"week":{"monday":{"windows":["08:00-10:00","06:00-08:00"]}}}}"""))
        assertEquals(DisplayDay(listOf("08:00-10:00", "06:00-08:00")), week(r).monday)
    }

    @Test
    fun `Five windows`() {
        assertEquals(
            setOf("displaySchedule.week.thursday.windows"),
            rejected(
                repo(),
                """{"displaySchedule":{"week":{"thursday":{"windows":["01:00-02:00","03:00-04:00","05:00-06:00","07:00-08:00","09:00-10:00"]}}}}""",
            ),
        )
    }

    @Test
    fun `Empty week`() {
        val days = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
        val patch = days.joinToString(",") { """"$it":{"windows":[]}""" }
        assertEquals(setOf("displaySchedule.week"), rejected(repo(), """{"displaySchedule":{"week":{$patch}}}"""))
    }

    @Test
    fun `Window ends before it starts`() {
        assertEquals(
            setOf("displaySchedule.week.friday.windows"),
            rejected(repo(), """{"displaySchedule":{"week":{"friday":{"windows":["22:00-01:00"]}}}}"""),
        )
    }

    @Test
    fun `Only Saturday`() {
        val r = repo()
        r.patch(json("""{"displaySchedule":{"week":{"saturday":{"windows":["08:00-23:00"],"dim":"22:00"}}}}"""))
        val before = week(r)
        r.patch(json("""{"displaySchedule":{"week":{"saturday":{"windows":["09:00-23:30"]}}}}"""))
        assertEquals(before.copy(saturday = DisplayDay(listOf("09:00-23:30"))), week(r))
    }

    @Test
    fun `Last window removed`() {
        val r = repo()
        val others = listOf("tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
        r.patch(json("""{"displaySchedule":{"week":{${others.joinToString(",") { """"$it":{"windows":[]}""" }}}}}"""))
        assertEquals(setOf("displaySchedule.week"), rejected(r, """{"displaySchedule":{"week":{"monday":{"windows":[]}}}}"""))
        assertEquals(DisplayDay(listOf("07:00-22:00")), week(r).monday)
    }

    @Test
    fun `Times, minutes and unknown fields are checked`() {
        val r = repo()
        assertEquals(
            setOf(
                "displaySchedule.week.saturday.windows",
                "displaySchedule.week.monday.windows",
                "displaySchedule.week.sunday.dim",
                "displaySchedule.week.funday",
                "displaySchedule.foo",
            ),
            rejected(
                r,
                """{"displaySchedule":{"week":{"saturday":{"windows":["7:00-08:00"]},"monday":{"windows":"07:00-22:00"},""" +
                    """"sunday":{"windows":["08:00-23:00"],"dim":"7:00"},"funday":{"windows":[]}},"foo":1}}""",
            ),
        )
        assertEquals(setOf("displaySchedule.wakeMinutes"), rejected(r, """{"displaySchedule":{"wakeMinutes":0}}"""))
        assertEquals(setOf("displaySchedule.wakeMinutes"), rejected(r, """{"displaySchedule":{"wakeMinutes":121}}"""))
        assertEquals(
            setOf("displaySchedule.week.monday.at"),
            rejected(r, """{"displaySchedule":{"week":{"monday":{"windows":[],"at":"09:00"}}}}"""),
        )
        assertEquals(setOf("displaySchedule.week.monday.windows"), rejected(r, """{"displaySchedule":{"week":{"monday":{"dim":null}}}}"""))
        assertEquals(setOf("displaySchedule"), rejected(r, """{"displaySchedule":true}"""))
        assertEquals(setOf("displaySchedule.week"), rejected(r, """{"displaySchedule":{"week":[]}}"""))
        assertEquals(setOf("displaySchedule.week.monday"), rejected(r, """{"displaySchedule":{"week":{"monday":"07:00-22:00"}}}"""))
        assertEquals(setOf("displaySchedule.weekdays"), rejected(r, """{"displaySchedule":{"weekdays":{"on":"07:00"}}}"""))
        assertEquals(setOf("displaySchedule.enabled"), rejected(r, """{"displaySchedule":{"enabled":"true"}}"""))
    }

    @Test
    fun `Bounds are accepted`() {
        val r = repo()
        r.patch(json("""{"displaySchedule":{"week":{"monday":{"windows":["00:00-24:00"]}},"wakeMinutes":120}}"""))
        r.patch(json("""{"displaySchedule":{"week":{"tuesday":{"windows":["00:00-00:01","23:59-24:00"]}},"wakeMinutes":1}}"""))
        assertEquals(DisplayDay(listOf("00:00-24:00")), week(r).monday)
        assertEquals(DisplayDay(listOf("00:00-00:01", "23:59-24:00")), week(r).tuesday)
        assertEquals(1, r.settings.value.displaySchedule.wakeMinutes)
    }

    @Test
    fun `Settings stored without a schedule get the defaults and keep their other values`() {
        file.writeText(
            """{"values":{"name":"Hallway","intervalSeconds":60,"clock":{"enabled":false},"cacheBudgetMb":2000},"version":3}""",
        )
        val s = repo().settings.value
        assertEquals("Hallway", s.name)
        assertEquals(60, s.intervalSeconds)
        assertFalse(s.clock.enabled)
        assertEquals(2000, s.cacheBudgetMb)
        assertEquals(DisplayScheduleSettings(), s.displaySchedule)
    }

    @Test
    fun `The schedule survives a restart`() =
        runBlocking {
            val r = repo()
            r.patch(json("""{"displaySchedule":{"enabled":true,"week":{"sunday":{"windows":["09:00-23:00"]}},"wakeMinutes":10}}"""))
            r.flush()
            val d = repo().settings.value.displaySchedule
            assertTrue(d.enabled)
            assertEquals(DisplayDay(listOf("09:00-23:00")), d.week.sunday)
            assertEquals(10, d.wakeMinutes)
        }

    @Test
    fun `Schedule without device administration`() {
        allowed = false
        val r = repo()
        assertEquals(setOf("displaySchedule.enabled"), rejected(r, """{"displaySchedule":{"enabled":true}}"""))
        assertFalse(r.settings.value.displaySchedule.enabled)
        assertEquals(0, r.version.value)
    }

    @Test
    fun `Times can be changed without device administration`() {
        allowed = false
        val r = repo()
        r.patch(json("""{"displaySchedule":{"enabled":false,"week":{"monday":{"windows":["06:30-22:00"]}},"wakeMinutes":15}}"""))
        assertEquals(DisplayDay(listOf("06:30-22:00")), r.settings.value.displaySchedule.week.monday)
        assertEquals(15, r.settings.value.displaySchedule.wakeMinutes)
    }

    @Test
    fun `A stored schedule stays on after device administration is lost`() =
        runBlocking {
            val r = repo()
            r.patch(json("""{"displaySchedule":{"enabled":true}}"""))
            r.flush()
            allowed = false
            val restarted = repo()
            assertTrue(restarted.settings.value.displaySchedule.enabled)
            restarted.patch(json("""{"intervalSeconds":60,"displaySchedule":{"week":{"sunday":{"windows":["08:00-23:30"]}}}}"""))
            assertTrue(restarted.settings.value.displaySchedule.enabled)
            // A client that sends all its settings repeats `enabled: true`; that switches nothing on.
            restarted.patch(json("""{"name":"Hall","displaySchedule":{"enabled":true,"wakeMinutes":7}}"""))
            assertEquals("Hall", restarted.settings.value.name)
            assertEquals(7, restarted.settings.value.displaySchedule.wakeMinutes)
            restarted.patch(json("""{"displaySchedule":{"enabled":false}}"""))
            assertEquals(setOf("displaySchedule.enabled"), rejected(restarted, """{"displaySchedule":{"enabled":true}}"""))
        }
}
