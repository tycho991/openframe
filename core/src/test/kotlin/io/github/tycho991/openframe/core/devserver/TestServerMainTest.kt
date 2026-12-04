package io.github.tycho991.openframe.core.devserver

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.Method
import fi.iki.elonen.NanoHTTPD.Response.Status
import io.github.tycho991.openframe.core.devserver.TestServerMain.CONTROL_HEADER
import io.github.tycho991.openframe.core.testing.FakeAppInstaller
import io.github.tycho991.openframe.core.testing.TestHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files

/**
 * The guards of the test server's control port, which a web page open in the same browser could otherwise reach, and
 * its answer to the installation dialog.
 */
class TestServerMainTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `A USB copy stays inside the photo folder`() {
        val root = File(dir, "photos").apply { mkdirs() }
        assertEquals(File(root, "album/a.jpg").canonicalFile, TestServerMain.resolveInside(root, "album/a.jpg"))
        assertEquals(File(root, "b.jpg").canonicalFile, TestServerMain.resolveInside(root, "album/../b.jpg"))
        for (outside in listOf("../x", "a/../../x", "/etc/x", "..", ".", "", "../photos-old/x")) {
            assertNull(TestServerMain.resolveInside(root, outside), outside)
        }
    }

    @Test
    fun `A USB copy does not follow a link out of the photo folder`() {
        val root = File(dir, "photos").apply { mkdirs() }
        val elsewhere = File(dir, "elsewhere").apply { mkdirs() }
        Files.createSymbolicLink(File(root, "link").toPath(), elsewhere.toPath())
        assertNull(TestServerMain.resolveInside(root, "link/x.jpg"))
    }

    @Test
    fun `The control port takes only GET with its header for its own host`() {
        val good = mapOf(CONTROL_HEADER to "1", "host" to "127.0.0.1:8091")

        fun refusal(
            headers: Map<String, String>,
            method: Method = Method.GET,
        ) = TestServerMain.controlRefusal(method, headers, 8091)?.first

        assertNull(refusal(good))
        assertNull(refusal(good + ("host" to "localhost:8091")))
        // An image or a link on another page sends no header.
        assertEquals(Status.FORBIDDEN, refusal(good - CONTROL_HEADER))
        assertEquals(Status.FORBIDDEN, refusal(good + (CONTROL_HEADER to "0")))
        // The question a browser asks before it sends the header to another site, and a form.
        assertEquals(Status.METHOD_NOT_ALLOWED, refusal(good, Method.OPTIONS))
        assertEquals(Status.METHOD_NOT_ALLOWED, refusal(good, Method.POST))
        // A page whose own name points at 127.0.0.1, another port and no host at all.
        assertEquals(Status.FORBIDDEN, refusal(good + ("host" to "evil.example:8091")))
        assertEquals(Status.FORBIDDEN, refusal(good + ("host" to "127.0.0.1:8090")))
        assertEquals(Status.FORBIDDEN, refusal(good - "host"))
        // A body could carry a second request; an empty one is harmless.
        assertEquals(Status.BAD_REQUEST, refusal(good + ("content-length" to "12")))
        assertEquals(Status.BAD_REQUEST, refusal(good + ("transfer-encoding" to "chunked")))
        assertNull(refusal(good + ("content-length" to "0")))
    }

    @Test
    fun `A refused request closes the connection, so its body is never read as a second request`() {
        val port = ServerSocket(0).use { it.localPort }
        val control = TestServerMain.Control(port).apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, false) }
        try {
            Socket("127.0.0.1", port).use { socket ->
                // What a form on another page can send: no header, no preflight, a body that is a control request.
                val inner = "GET /code HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n$CONTROL_HEADER: 1\r\n\r\n"
                val outer =
                    "POST / HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nContent-Type: text/plain\r\n" +
                        "Content-Length: ${inner.length}\r\n\r\n$inner"
                socket.soTimeout = 5_000
                socket.getOutputStream().apply {
                    write(outer.toByteArray())
                    flush()
                }
                // Read to the end: with the connection left open, this would time out after the second answer.
                val answer = socket.getInputStream().readBytes().decodeToString()
                assertTrue(answer.startsWith("HTTP/1.1 405"), answer)
                assertEquals(1, Regex("^HTTP/1\\.1 ", RegexOption.MULTILINE).findAll(answer).count(), answer)
            }
        } finally {
            control.stop()
        }
    }

    /** Design decision 9 of `core-cleanup`: the answer reaches the dialog only once its session is committed. */
    @Test
    fun `An answer right after the install request reaches the dialog once it is open`() {
        val free = { ServerSocket(0).use { it.localPort } }
        val port = free()
        val controlPort = free()
        val factory = TestServerMain.installerFactory
        TestServerMain.installerFactory = { FakeAppInstaller().apply { pauseAfterCreateMs = 300 } }
        val control =
            try {
                TestServerMain.start(port, controlPort, File(dir, "dist").apply { mkdirs() }, File(dir, "servers"))
            } finally {
                TestServerMain.installerFactory = factory
            }
        val client = HttpClient.newHttpClient()

        fun control(path: String): HttpResponse<String> =
            client.send(
                HttpRequest
                    .newBuilder(URI("http://127.0.0.1:$controlPort$path"))
                    .header(CONTROL_HEADER, "1")
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )

        fun json(body: String) = Json.parseToJsonElement(body).jsonObject
        try {
            val http = TestHttp("http://127.0.0.1:$port")
            assertEquals(200, control("/update/publish?version=0.99.0").statusCode())
            val code = control("/code").body()
            val paired = http.request("POST", "/api/v1/pairing", """{"code":"$code","deviceName":"Test"}""")
            assertEquals(201, paired.statusCode(), paired.body())
            val auth = mapOf("Authorization" to "Bearer ${json(paired.body())["token"]!!.jsonPrimitive.content}")
            assertEquals(202, http.request("POST", "/api/v1/update/check", headers = auth).statusCode())
            val ready = System.currentTimeMillis() + 10_000
            while (control("/update/phase").body() != "ready") {
                assertTrue(System.currentTimeMillis() < ready, "the update is not ready")
                Thread.sleep(50)
            }

            assertEquals(202, http.request("POST", "/api/v1/update/install", headers = auth).statusCode())
            val answer = control("/update/answer?result=cancelled")
            assertEquals(200, answer.statusCode(), answer.body())
            val deadline = System.currentTimeMillis() + 5_000
            while (true) {
                val state = json(http.get("/api/v1/update", auth).body())
                val error = state["error"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonObject
                if (state["phase"]!!.jsonPrimitive.content == "ready" &&
                    error?.get("code")?.jsonPrimitive?.content == "install_cancelled"
                ) {
                    break
                }
                assertTrue(System.currentTimeMillis() < deadline, "not cancelled within 5 s: $state")
                Thread.sleep(50)
            }
            // No dialog is open any more: the next answer is refused instead of being dropped.
            assertEquals(409, control("/update/answer?result=cancelled").statusCode())
        } finally {
            TestServerMain.stop(control)
        }
    }

    @Test
    fun `The frame's zone is Tokyo, set through the control port and restored by a reset`() {
        val free = { ServerSocket(0).use { it.localPort } }
        val port = free()
        val controlPort = free()
        val control = TestServerMain.start(port, controlPort, File(dir, "dist").apply { mkdirs() }, File(dir, "servers"))
        val client = HttpClient.newHttpClient()

        fun control(path: String): HttpResponse<String> =
            client.send(
                HttpRequest
                    .newBuilder(URI("http://127.0.0.1:$controlPort$path"))
                    .header(CONTROL_HEADER, "1")
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )

        try {
            val http = TestHttp("http://127.0.0.1:$port")

            fun stateZone(): String {
                val code = control("/code").body()
                val paired = http.request("POST", "/api/v1/pairing", """{"code":"$code","deviceName":"Test"}""")
                val token =
                    Json
                        .parseToJsonElement(paired.body())
                        .jsonObject["token"]!!
                        .jsonPrimitive.content
                val state = http.get("/api/v1/state", mapOf("Authorization" to "Bearer $token")).body()
                return Json
                    .parseToJsonElement(state)
                    .jsonObject["timeZone"]!!
                    .jsonPrimitive.content
            }
            assertEquals("Asia/Tokyo", control("/zone").body())
            assertEquals("Asia/Tokyo", stateZone())
            assertEquals(200, control("/zone?id=Europe/Berlin").statusCode())
            assertEquals("Europe/Berlin", control("/zone").body())
            assertEquals("Europe/Berlin", stateZone())
            assertEquals(400, control("/zone?id=Mars/Olympus").statusCode())
            assertEquals("Europe/Berlin", control("/zone").body(), "an invalid ID changes nothing")
            assertEquals(200, control("/reset").statusCode())
            assertEquals("Asia/Tokyo", control("/zone").body())
        } finally {
            TestServerMain.stop(control)
        }
    }

    /** Task 6.3 of `video-support`: the sample library's clips, on request only, and a "device" that cannot play HEVC. */
    @Test
    fun `The sample videos come on request, and HEVC does not play`() {
        val free = { ServerSocket(0).use { it.localPort } }
        val port = free()
        val controlPort = free()
        val control = TestServerMain.start(port, controlPort, File(dir, "dist").apply { mkdirs() }, File(dir, "servers"))
        val client = HttpClient.newHttpClient()

        fun control(path: String): HttpResponse<String> =
            client.send(
                HttpRequest
                    .newBuilder(URI("http://127.0.0.1:$controlPort$path"))
                    .header(CONTROL_HEADER, "1")
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )

        try {
            val http = TestHttp("http://127.0.0.1:$port", checkContract = true)
            val code = control("/code").body()
            val paired = http.request("POST", "/api/v1/pairing", """{"code":"$code","deviceName":"Test"}""")
            val token =
                Json
                    .parseToJsonElement(paired.body())
                    .jsonObject["token"]!!
                    .jsonPrimitive.content
            val auth = mapOf("Authorization" to "Bearer $token")

            fun videos() =
                Json
                    .parseToJsonElement(http.get("/api/v1/photos?album=videos", auth).body())
                    .jsonObject["items"]!!
                    .jsonArray
                    .map { it.jsonObject }
            assertEquals(emptyList<Any>(), videos(), "a fresh test server has no videos")
            assertEquals(200, control("/sample-videos").statusCode())
            val items = videos()
            assertEquals(
                listOf("videos/clip-720p.mp4", "videos/clip-rotated.mp4"),
                items.map { it["path"]!!.jsonPrimitive.content }.sorted(),
            )
            for (item in items) {
                assertEquals("video", item["mediaType"]!!.jsonPrimitive.content)
                assertEquals(2_000L, item["durationMs"]!!.jsonPrimitive.long)
            }
            assertTrue("h264" in TestServerMain.PLAYABLE_CODECS)
            assertTrue("hevc" !in TestServerMain.PLAYABLE_CODECS)
        } finally {
            TestServerMain.stop(control)
        }
    }
}
