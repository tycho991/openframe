package io.github.tycho991.openframe.core.api

import io.github.tycho991.openframe.core.testing.FakeNetworkLink
import io.github.tycho991.openframe.core.testing.Res
import io.github.tycho991.openframe.core.testing.TestFrame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URLEncoder

/** Spec `place-search` through `GET /places`; every answer is checked against the contract. */
class PlaceApiTest {
    @TempDir
    lateinit var dir: File

    private val network = FakeNetworkLink()
    private val frame by lazy { TestFrame(dir, networkLink = network) }

    @AfterEach
    fun close() = frame.close()

    private fun search(query: String): Res = frame.get("/api/v1/places?q=${URLEncoder.encode(query, "UTF-8")}")

    private fun places(query: String): List<JsonObject> {
        val res = search(query)
        assertEquals(200, res.statusCode(), res.body())
        return Json
            .parseToJsonElement(res.body())
            .jsonObject["places"]!!
            .jsonArray
            .map { it.jsonObject }
    }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.takeIf { it.isString }?.content

    private fun errorCode(res: Res) =
        Json
            .parseToJsonElement(res.body())
            .jsonObject["error"]!!
            .jsonObject["code"]!!
            .jsonPrimitive.content

    @Test
    fun `A search in English names Kassel in Hesse, Germany`() {
        frame.send("PATCH", "/api/v1/settings", """{"language":"en"}""")
        val kassel = places("kassel").first { it.text("name") == "Kassel" }
        assertEquals("Hesse", kassel.text("region"))
        assertEquals("Germany", kassel.text("country"))
        assertEquals("DE", kassel.text("countryCode"))
    }

    @Test
    fun `A search in German finds Mailand in Lombardei, Italien`() {
        frame.send("PATCH", "/api/v1/settings", """{"language":"de"}""")
        val milan = places("mailand").first { it.text("name") == "Mailand" }
        assertEquals("Lombardei", milan.text("region"))
        assertEquals("Italien", milan.text("country"))
    }

    /** › Search by name › Frame without network. */
    @Test
    fun `A frame without network answers the search as one with network`() {
        val online = places("kassel")
        network.drop()
        assertEquals(online, places("kassel"))
        assertTrue(online.any { it.text("name") == "Kassel" })
    }

    @Test
    fun `limit chooses the number of results`() {
        val res = frame.get("/api/v1/places?q=san&limit=20")
        assertEquals(200, res.statusCode())
        assertEquals(
            20,
            Json
                .parseToJsonElement(res.body())
                .jsonObject["places"]!!
                .jsonArray.size,
        )
        assertEquals(10, places("san").size)
        assertEquals(emptyList<JsonObject>(), places("xqzzy"))
    }

    /** › Invalid searches › Query too short, › Limit too large, › Without token. */
    @Test
    fun `Invalid searches answer 400 and a search without a token 401`() {
        for (path in listOf(
            "/api/v1/places?q=%20k%20",
            "/api/v1/places?q=kassel&limit=50",
            "/api/v1/places",
            "/api/v1/places?q=kassel&limit=0",
        )) {
            val res = frame.get(path)
            assertEquals(400, res.statusCode(), path)
            assertEquals("bad_request", errorCode(res), path)
        }
        assertEquals(400, search("k".repeat(101)).statusCode())
        assertEquals(200, search("k".repeat(100)).statusCode())
        assertEquals(401, frame.http.get("/api/v1/places?q=kassel").statusCode())
    }
}
