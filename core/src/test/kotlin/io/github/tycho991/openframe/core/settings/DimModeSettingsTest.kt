package io.github.tycho991.openframe.core.settings

import io.github.tycho991.openframe.core.ValidationException
import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.store.JsonStore
import io.github.tycho991.openframe.core.testing.TestClock
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Spec `display-schedule` › Dim mode, › Place of the frame and › Mode sun needs a place. */
class DimModeSettingsTest {
    @TempDir
    lateinit var dir: File

    private val log = AppLog(TestClock())
    private val file get() = File(dir, "settings.json")

    private fun repo(): SettingsRepository =
        SettingsRepository(JsonStore(file, StoredSettings.serializer(), TestScope(), log), "PFF_1024", log).also { it.load() }

    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    private fun rejected(
        r: SettingsRepository,
        patch: String,
    ): Set<String> = assertThrows<ValidationException> { r.patch(json(patch)) }.fields.keys

    private val kassel =
        """{"name":"Kassel","region":"Hesse","country":"Germany","countryCode":"DE",""" +
            """"latitude":51.3127,"longitude":9.4797}"""

    @Test
    fun `Defaults`() {
        val d = repo().settings.value.displaySchedule
        assertEquals(DimMode.FIXED, d.dimMode)
        assertEquals(null, d.place)
    }

    @Test
    fun `Dim times kept`() {
        val r = repo()
        r.patch(json("""{"displaySchedule":{"week":{"monday":{"windows":["07:00-22:00"],"dim":"20:30"}},"place":$kassel}}"""))
        r.patch(json("""{"displaySchedule":{"dimMode":"sun"}}"""))
        r.patch(json("""{"displaySchedule":{"dimMode":"fixed"}}"""))
        assertEquals("20:30", r.settings.value.displaySchedule.week.monday.dim)
    }

    @Test
    fun `Place chosen`() {
        val r = repo()
        r.patch(json("""{"displaySchedule":{"place":$kassel}}"""))
        assertEquals(FramePlace("Kassel", "Hesse", "Germany", "DE", 51.3127, 9.4797), r.settings.value.displaySchedule.place)
    }

    @Test
    fun `Invalid latitude`() {
        val r = repo()
        val before = r.settings.value
        assertEquals(
            setOf("displaySchedule.place.latitude"),
            rejected(r, """{"displaySchedule":{"enabled":true,"place":${kassel.replace("51.3127", "91")}}}"""),
        )
        assertEquals(before, r.settings.value)
    }

    @Test
    fun `Each field of the place is checked and named`() {
        val r = repo()
        val bad = """{"name":"","region":"${"r".repeat(201)}","country":7,"countryCode":"de","latitude":"51","longitude":-181,"x":1}"""
        assertEquals(
            setOf(
                "displaySchedule.place.name",
                "displaySchedule.place.region",
                "displaySchedule.place.country",
                "displaySchedule.place.countryCode",
                "displaySchedule.place.latitude",
                "displaySchedule.place.longitude",
                "displaySchedule.place.x",
            ),
            rejected(r, """{"displaySchedule":{"place":$bad}}"""),
        )
        assertEquals(setOf("displaySchedule.place"), rejected(r, """{"displaySchedule":{"place":"Kassel"}}"""))
        assertEquals(
            setOf("displaySchedule.place.name"),
            rejected(r, """{"displaySchedule":{"place":{"latitude":1,"longitude":1,"region":null,"country":null,"countryCode":null}}}"""),
        )
    }

    @Test
    fun `Bounds of the place are accepted, names counted in characters`() {
        val r = repo()
        val name = "🏔".repeat(200)
        r.patch(
            json(
                """{"displaySchedule":{"place":{"name":"$name","region":null,"country":null,"countryCode":null,"latitude":-90,"longitude":180}}}""",
            ),
        )
        assertEquals(FramePlace(name, null, null, null, -90.0, 180.0), r.settings.value.displaySchedule.place)
    }

    @Test
    fun `Sun without place`() {
        val r = repo()
        assertEquals(setOf("displaySchedule.dimMode"), rejected(r, """{"displaySchedule":{"dimMode":"sun"}}"""))
        assertEquals(DimMode.FIXED, r.settings.value.displaySchedule.dimMode)
    }

    @Test
    fun `Place removed in mode sun`() {
        val r = repo()
        r.patch(json("""{"displaySchedule":{"dimMode":"sun","place":$kassel}}"""))
        assertEquals(setOf("displaySchedule.place"), rejected(r, """{"displaySchedule":{"place":null}}"""))
        assertEquals(
            "Kassel",
            r.settings.value.displaySchedule.place
                ?.name,
        )
        r.patch(json("""{"displaySchedule":{"dimMode":"fixed","place":null}}"""))
        assertEquals(null, r.settings.value.displaySchedule.place)
    }

    @Test
    fun `Both at once`() {
        val r = repo()
        r.patch(json("""{"displaySchedule":{"dimMode":"sun","place":$kassel}}"""))
        assertEquals(DimMode.SUN, r.settings.value.displaySchedule.dimMode)
    }

    @Test
    fun `Settings stored before the dim mode load as fixed without a place`() {
        file.writeText(
            """{"values":{"name":"Frame","displaySchedule":{"enabled":true,"dimLevel":30,"weekdays":{"on":"07:00","off":"22:00","dim":"21:00"}}},"version":3}""",
        )
        val d = repo().settings.value.displaySchedule
        assertEquals(DimMode.FIXED, d.dimMode)
        assertEquals(null, d.place)
        assertEquals(30, d.dimLevel)
        assertEquals("21:00", d.week.friday.dim)
    }

    @Test
    fun `The place survives a restart`() {
        val r = repo()
        r.patch(json("""{"displaySchedule":{"dimMode":"sun","place":$kassel}}"""))
        kotlinx.coroutines.runBlocking { r.flush() }
        val d = repo().settings.value.displaySchedule
        assertEquals(DimMode.SUN, d.dimMode)
        assertEquals("Hesse", d.place?.region)
    }
}
