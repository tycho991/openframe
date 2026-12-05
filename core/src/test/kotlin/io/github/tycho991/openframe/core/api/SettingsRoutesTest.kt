package io.github.tycho991.openframe.core.api

import io.github.tycho991.openframe.core.http.ApiJson
import io.github.tycho991.openframe.core.http.HttpPipeline
import io.github.tycho991.openframe.core.http.Router
import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.settings.Settings
import io.github.tycho991.openframe.core.settings.SettingsRepository
import io.github.tycho991.openframe.core.settings.StoredSettings
import io.github.tycho991.openframe.core.settings.Transition
import io.github.tycho991.openframe.core.store.JsonStore
import io.github.tycho991.openframe.core.testing.FakeAuth
import io.github.tycho991.openframe.core.testing.TestClock
import io.github.tycho991.openframe.core.testing.TestHttp
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SettingsRoutesTest {
    @TempDir
    lateinit var dir: File

    private val log = AppLog(TestClock())
    private val auth = FakeAuth()
    private val repo by lazy {
        SettingsRepository(
            JsonStore(File(dir, "s.json"), StoredSettings.serializer(), TestScope(), log),
            "PFF_1024",
            log,
        ).also { it.load() }
    }
    private val http by lazy { TestHttp(HttpPipeline(Router().apply { settingsRoutes(repo) }, auth, log)::handle, checkContract = true) }

    @AfterEach
    fun tearDown() = http.close()

    @Test
    fun `Read settings`() {
        val res = http.get("/api/v1/settings", auth.header)
        assertEquals(200, res.statusCode())
        assertEquals(Settings.defaults("PFF_1024"), ApiJson.decodeFromString(Settings.serializer(), res.body()))
    }

    @Test
    fun `Unknown field, wrong type and oversized body`() {
        val unknown = http.request("PATCH", "/api/v1/settings", """{"intervalSeconds":60,"localOnly":true}""", auth.header)
        assertEquals(400, unknown.statusCode(), unknown.body())
        val text = http.request("PATCH", "/api/v1/settings", """{"intervalSeconds":60}""", auth.header, contentType = "text/plain")
        assertEquals(415, text.statusCode(), text.body())
        val big = """{"name":"${"x".repeat(1024 * 1024)}"}"""
        val large = http.request("PATCH", "/api/v1/settings", big, auth.header)
        assertEquals(413, large.statusCode(), large.body())
        assertEquals(0, repo.version.value)
    }

    @Test
    fun `Change only the interval`() {
        val res = http.request("PATCH", "/api/v1/settings", """{"intervalSeconds":60}""", auth.header)
        assertEquals(200, res.statusCode())
        assertEquals(Settings.defaults("PFF_1024").copy(intervalSeconds = 60), ApiJson.decodeFromString(Settings.serializer(), res.body()))
        assertEquals(60, repo.settings.value.intervalSeconds)
        assertEquals(1, repo.version.value)
    }

    @Test
    fun `The dim mode and the frame's place through the API`() {
        val defaults = Json.parseToJsonElement(http.get("/api/v1/settings", auth.header).body()).jsonObject
        assertEquals("fixed", defaults["displaySchedule"]!!.jsonObject["dimMode"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, defaults["displaySchedule"]!!.jsonObject["place"])
        val place = """{"name":"Kassel","region":"Hesse","country":"Germany","countryCode":"DE","latitude":51.3127,"longitude":9.4797}"""
        val res = http.request("PATCH", "/api/v1/settings", """{"displaySchedule":{"dimMode":"sun","place":$place}}""", auth.header)
        assertEquals(200, res.statusCode(), res.body())
        assertEquals(
            Json.parseToJsonElement(place),
            Json.parseToJsonElement(res.body()).jsonObject["displaySchedule"]!!.jsonObject["place"],
        )
        val bad = http.request("PATCH", "/api/v1/settings", """{"displaySchedule":{"place":null}}""", auth.header)
        assertEquals(400, bad.statusCode())
        assertEquals(
            "displaySchedule.place",
            Json
                .parseToJsonElement(bad.body())
                .jsonObject["error"]!!
                .jsonObject["fields"]!!
                .jsonObject.keys
                .single(),
        )
    }

    @Test
    fun `Errors per field`() {
        val res = http.request("PATCH", "/api/v1/settings", """{"intervalSeconds":1,"clock":{"enabled":false}}""", auth.header)
        assertEquals(400, res.statusCode())
        val fields =
            Json
                .parseToJsonElement(res.body())
                .jsonObject["error"]!!
                .jsonObject["fields"]!!
                .jsonObject
        assertEquals(setOf("intervalSeconds"), fields.keys)
        assertEquals(true, repo.settings.value.clock.enabled)
    }

    /** Spec `frame-settings`: Caption settings › Invalid corner, through the API. */
    @Test
    fun `Invalid caption corner names its field`() {
        val res = http.request("PATCH", "/api/v1/settings", """{"caption":{"position":"middle"}}""", auth.header)
        assertEquals(400, res.statusCode())
        val fields =
            Json
                .parseToJsonElement(res.body())
                .jsonObject["error"]!!
                .jsonObject["fields"]!!
                .jsonObject
        assertEquals(setOf("caption.position"), fields.keys)
        val ok = http.request("PATCH", "/api/v1/settings", """{"caption":{"position":"bottom-right","place":true}}""", auth.header)
        assertEquals(200, ok.statusCode())
        assertEquals(true, ApiJson.decodeFromString(Settings.serializer(), ok.body()).caption.place)
    }

    /** Spec `frame-settings`: Frame settings › Read frame settings. */
    @Test
    fun `Automatic update checks are read and switched`() {
        val read = Json.parseToJsonElement(http.get("/api/v1/settings", auth.header).body()).jsonObject
        assertEquals("true", read["autoUpdateCheck"].toString())
        val res = http.request("PATCH", "/api/v1/settings", """{"autoUpdateCheck":false}""", auth.header)
        assertEquals(200, res.statusCode())
        assertFalse(repo.settings.value.autoUpdateCheck)
    }

    /** Spec `frame-settings`: Frame settings › Update from a version without the switch. */
    @Test
    fun `Stored settings without the switch turn automatic update checks on`() {
        File(dir, "s.json").writeText("""{"values":{"name":"Hallway","intervalSeconds":60,"cacheBudgetMb":500},"version":4}""")
        val res = http.get("/api/v1/settings", auth.header)
        assertEquals(200, res.statusCode())
        val settings = ApiJson.decodeFromString(Settings.serializer(), res.body())
        assertEquals(true, settings.autoUpdateCheck)
        assertEquals("Hallway", settings.name)
        assertEquals(60, settings.intervalSeconds)
        assertEquals(500, settings.cacheBudgetMb)
        assertEquals(4, repo.version.value)
    }

    /** Spec `frame-settings`: Sound of videos setting › Read the setting. */
    @Test
    fun `Sound of videos is off by default and can be switched on`() {
        val read = Json.parseToJsonElement(http.get("/api/v1/settings", auth.header).body()).jsonObject
        assertEquals("false", read["videoSound"].toString())
        val res = http.request("PATCH", "/api/v1/settings", """{"videoSound":true}""", auth.header)
        assertEquals(200, res.statusCode(), res.body())
        assertEquals("true", Json.parseToJsonElement(res.body()).jsonObject["videoSound"].toString())
        assertEquals(true, repo.settings.value.videoSound)
        val bad = http.request("PATCH", "/api/v1/settings", """{"videoSound":"on"}""", auth.header)
        assertEquals(400, bad.statusCode())
        assertEquals(true, repo.settings.value.videoSound)
    }

    /** Spec `frame-settings`: Sound of videos setting › Update from a version without the setting. */
    @Test
    fun `Stored settings without the sound setting play videos muted`() {
        File(dir, "s.json").writeText(
            """{"values":{"name":"Hallway","intervalSeconds":60,"transition":"slide","autoUpdateCheck":false},"version":7}""",
        )
        val res = http.get("/api/v1/settings", auth.header)
        assertEquals(200, res.statusCode())
        val settings = ApiJson.decodeFromString(Settings.serializer(), res.body())
        assertEquals(false, settings.videoSound)
        assertEquals(
            Settings.defaults("PFF_1024").copy(
                name = "Hallway",
                intervalSeconds = 60,
                transition = Transition.SLIDE,
                autoUpdateCheck = false,
            ),
            settings,
        )
        assertEquals(7, repo.version.value)
    }

    @Test
    fun `A string for automatic update checks names its field`() {
        val res = http.request("PATCH", "/api/v1/settings", """{"autoUpdateCheck":"yes"}""", auth.header)
        assertEquals(400, res.statusCode())
        val fields =
            Json
                .parseToJsonElement(res.body())
                .jsonObject["error"]!!
                .jsonObject["fields"]!!
                .jsonObject
        assertEquals(setOf("autoUpdateCheck"), fields.keys)
        assertEquals(true, repo.settings.value.autoUpdateCheck)
    }

    @Test
    fun `Via the API`() {
        val res = http.request("PATCH", "/api/v1/settings", """{"localOnly":false}""", auth.header)
        assertEquals(400, res.statusCode())
        repo.setLocalOnly(true)
        assertEquals(400, http.request("PATCH", "/api/v1/settings", """{"localOnly":false}""", auth.header).statusCode())
        assertEquals(true, repo.localOnly.value)
    }

    @Test
    fun `Without token`() {
        assertEquals(401, http.get("/api/v1/settings").statusCode())
        assertEquals(401, http.request("PATCH", "/api/v1/settings", """{"intervalSeconds":60}""").statusCode())
        assertEquals(30, repo.settings.value.intervalSeconds)
    }

    @Test
    fun `Not an object`() {
        assertEquals(400, http.request("PATCH", "/api/v1/settings", "[1]", auth.header).statusCode())
        assertFalse(repo.version.value > 0)
        val body = Json.parseToJsonElement(http.get("/api/v1/settings", auth.header).body()).jsonObject
        assertEquals(30, body["intervalSeconds"]!!.jsonPrimitive.int)
    }
}
