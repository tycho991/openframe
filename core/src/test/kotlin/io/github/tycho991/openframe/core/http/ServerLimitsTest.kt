package io.github.tycho991.openframe.core.http

import fi.iki.elonen.NanoHTTPD
import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.log.LogLevel
import io.github.tycho991.openframe.core.testing.Contract
import io.github.tycho991.openframe.core.testing.PairingHarness
import io.github.tycho991.openframe.core.testing.RawRes
import io.github.tycho991.openframe.core.testing.TestClock
import io.github.tycho991.openframe.core.testing.TestHttp
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Spec `admin-access`: Limits for connections and request times, Size of request bodies without token. The flood
 * comes from `127.0.0.2` and the probe from `127.0.0.1`, both on loopback; deadlines are shortened.
 */
class ServerLimitsTest {
    @TempDir
    lateinit var dir: File

    private val limits =
        ServerLimits(idleTimeoutMs = 3_000, headerTimeoutMs = 1_000, jsonBodyTimeoutMs = 1_000, drainTimeoutMs = 1_000)
    private val log = AppLog(TestClock())
    private val router =
        Router().apply {
            get("/api/v1/info", Access.PUBLIC) { HttpResponse.Json(200, """{"ok":true}""") }
            // Answers without reading the body.
            post("/api/v1/ignore", Access.PUBLIC) { HttpResponse.noContent() }
        }
    private val closeables = mutableListOf<AutoCloseable>()
    private val sockets = ConcurrentLinkedQueue<Socket>()

    @AfterEach
    fun tearDown() {
        sockets.forEach { runCatching { it.close() } }
        closeables.forEach { runCatching { it.close() } }
    }

    private fun server(limits: ServerLimits = this.limits) =
        TestHttp(HttpPipeline(router, NO_AUTH, log)::handle, limits = limits).also { closeables += it }

    private fun connect(
        port: Int,
        from: String,
    ): Socket {
        val socket = Socket()
        socket.bind(InetSocketAddress(InetAddress.getByName(from), 0))
        socket.connect(InetSocketAddress("127.0.0.1", port), 2_000)
        socket.soTimeout = 10_000
        sockets += socket
        return socket
    }

    private fun handlerThreads(port: Int) = Thread.getAllStackTraces().keys.count { it.name.startsWith("http-$port-") && it.isAlive }

    /** Time of a block in seconds. */
    private inline fun seconds(block: () -> Unit): Double {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1e9
    }

    @Test
    fun `Flood from one device`() {
        val http = server()
        val port = http.port()
        val stop = AtomicBoolean(false)
        val flood = ConcurrentLinkedQueue<Socket>()
        val flooder =
            thread {
                repeat(200) {
                    runCatching {
                        val s = connect(port, "127.0.0.2")
                        s.getOutputStream().write("G".toByteArray())
                        flood += s
                    }
                }
                // Slowloris: one more byte now and then on every connection that is still open.
                while (!stop.get()) {
                    flood.forEach { s -> runCatching { s.getOutputStream().write("E".toByteArray()) } }
                    Thread.sleep(200)
                }
            }
        try {
            Thread.sleep(500)
            repeat(5) {
                val elapsed = seconds { assertEquals(200, http.get("/api/v1/info").statusCode()) }
                assertTrue(elapsed < 1.0, "answer after $elapsed s")
                assertTrue(handlerThreads(port) < 48 + 4, "${handlerThreads(port)} threads")
                Thread.sleep(200)
            }
        } finally {
            stop.set(true)
            flooder.join(10_000)
        }
    }

    @Test
    fun `Many idle connections`() {
        val http = server()
        val port = http.port()
        val idle = (1..16).map { connect(port, "127.0.0.2").also { s -> assertEquals(200, exchange(s).status) } }
        // One more request of the same address: an idle connection makes room for it.
        val extra = connect(port, "127.0.0.2")
        assertEquals(200, exchange(extra).status)
        assertEquals(1, idle.count { s -> runCatching { exchange(s) }.isFailure }, "Exactly the oldest idle one was closed")
    }

    @Test
    fun `A connection that cannot get a thread ends, the listener goes on`() {
        val starts = AtomicInteger()
        val server =
            NanoHttpServer("127.0.0.1", 0, Dispatchers.IO, limits, { runnable, name ->
                if (starts.incrementAndGet() == 1) throw OutOfMemoryError("unable to create native thread")
                Thread(runnable, name).apply { isDaemon = true }.start()
            }, null, { true }, HttpPipeline(router, NO_AUTH, log)::handle).also { it.startServer() }
        closeables += AutoCloseable { server.stop() }
        val first = connect(server.port, "127.0.0.1")
        first.getOutputStream().write(REQUEST.toByteArray())
        assertEquals(-1, runCatching { first.getInputStream().read() }.getOrDefault(-1), "The first connection is closed")
        assertEquals(200, exchange(connect(server.port, "127.0.0.1")).status)
    }

    @Test
    fun `A failing accept backs off instead of spinning`() {
        BackoffServerSocket(100).use { socket ->
            socket.bind(InetSocketAddress("127.0.0.1", 0))
            socket.soTimeout = 1
            val elapsed = seconds { repeat(5) { runCatching { socket.accept() } } }
            assertTrue(elapsed >= 0.5, "five failures in $elapsed s")
        }
        val closed = BackoffServerSocket(10_000).also { it.close() }
        val elapsed = seconds { assertTrue(runCatching { closed.accept() }.isFailure) }
        assertTrue(elapsed < 1.0, "no pause once closed")
    }

    @Test
    fun `Headers sent byte by byte end at the header deadline`() {
        val http = server()
        val socket = connect(http.port(), "127.0.0.1")
        val stop = AtomicBoolean(false)
        val writer =
            thread {
                runCatching {
                    socket.getOutputStream().write("GET /api/v1/info HTTP/1.1\r\n".toByteArray())
                    while (!stop.get()) {
                        socket.getOutputStream().write("X".toByteArray())
                        Thread.sleep(100)
                    }
                }
            }
        val elapsed = seconds { assertEquals(-1, runCatching { socket.getInputStream().read() }.getOrDefault(-1)) }
        stop.set(true)
        writer.join(2_000)
        assertTrue(elapsed in 0.8..2.5, "closed after $elapsed s")
    }

    @Test
    fun `A trickling drain ends at its deadline`() {
        val http = server()
        val socket = connect(http.port(), "127.0.0.1")
        val stop = AtomicBoolean(false)
        socket.getOutputStream().write(
            "POST /api/v1/ignore HTTP/1.1\r\nHost: x\r\nContent-Type: application/octet-stream\r\nContent-Length: 1000000\r\n\r\n"
                .toByteArray(),
        )
        val writer =
            thread {
                runCatching {
                    while (!stop.get()) {
                        socket.getOutputStream().write("x".toByteArray())
                        Thread.sleep(50)
                    }
                }
            }
        try {
            val elapsed = seconds { assertEquals(204, readResponse(socket.getInputStream()).status) }
            assertTrue(elapsed < limits.drainTimeoutMs / 1000.0 + 1.5, "answer after $elapsed s")
        } finally {
            stop.set(true)
            writer.join(2_000)
        }
    }

    @Test
    fun `A body that is announced but not sent`() {
        val http = server()
        val socket = connect(http.port(), "127.0.0.1")
        socket.getOutputStream().write(
            "POST /api/v1/ignore HTTP/1.1\r\nHost: x\r\nContent-Type: application/octet-stream\r\nContent-Length: 1000\r\n\r\n"
                .toByteArray(),
        )
        val elapsed = seconds { assertEquals(204, readResponse(socket.getInputStream()).status) }
        assertTrue(elapsed < limits.drainTimeoutMs / 1000.0 + 1.5, "answer after $elapsed s")
    }

    @Test
    fun `Slow body`() {
        PairingHarness(dir, limits = limits).use { h ->
            val socket = connect(h.http.port(), "127.0.0.1")
            socket.getOutputStream().write(
                "POST /api/v1/pairing HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: 20\r\n\r\n{\"code\""
                    .toByteArray(),
            )
            var answer: RawRes? = null
            val elapsed = seconds { answer = readResponse(socket.getInputStream()) }
            val res = answer!!
            Contract.check("POST", "/api/v1/pairing", res.status, res.headers["content-type"], res.body)
            assertEquals(408, res.status, res.body)
            assertTrue("\"request_timeout\"" in res.body, res.body)
            assertEquals("DENY", res.headers["x-frame-options"])
            assertEquals("close", res.headers["connection"]?.lowercase())
            assertTrue(elapsed in 0.8..2.5, "answer after $elapsed s")
            assertFalse(h.log.recent(100).any { it.level == LogLevel.ERROR }, "${h.log.recent(100)}")
        }
    }

    /** Spec `admin-access`: Body deadline after waiting for the frame › Large body while the frame is busy. */
    @Test
    fun `A large JSON body waiting for a handler slot does not time out`() {
        val busy =
            Router().apply {
                post("/api/v1/busy", Access.PUBLIC) {
                    Thread.sleep(2_000)
                    HttpResponse.noContent()
                }
                post("/api/v1/echo", Access.PUBLIC) { req ->
                    req.bodyObject(maxBytes = 1024 * 1024)
                    HttpResponse.noContent()
                }
            }
        // One handler slot, and a body deadline shorter than the time the slot is taken.
        val server =
            NanoHttpServer(
                "127.0.0.1",
                0,
                Dispatchers.IO.limitedParallelism(1),
                HttpPipeline(busy, NO_AUTH, log)::handle,
                limits,
                log,
            ).also { it.startServer() }
        closeables += AutoCloseable { server.stop() }
        val holder = connect(server.port, "127.0.0.1")
        holder.getOutputStream().write("POST /api/v1/busy HTTP/1.1\r\nHost: x\r\nContent-Length: 0\r\n\r\n".toByteArray())
        Thread.sleep(200)
        val json = """{"text":"${"x".repeat(100 * 1024)}"}"""
        val socket = connect(server.port, "127.0.0.1")
        socket.getOutputStream().write(
            ("POST /api/v1/echo HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: ${json.length}\r\n\r\n" + json)
                .toByteArray(),
        )
        val res = readResponse(socket.getInputStream())
        assertEquals(204, res.status, res.body)
        assertEquals(204, readResponse(holder.getInputStream()).status)
    }

    @Test
    fun `Oversized pairing body`() {
        PairingHarness(dir).use { h ->
            val body = """{"code":"123456","deviceName":"${"x".repeat(10 * 1024)}"}"""
            val res = h.http.request("POST", "/api/v1/pairing", body)
            assertEquals(413, res.statusCode())
            // 4 KiB pass the limit and get their usual answer.
            val small = """{"code":"123456","deviceName":"${"x".repeat(3 * 1024)}"}"""
            assertEquals(401, h.http.request("POST", "/api/v1/pairing", small).statusCode())
        }
    }

    @Test
    fun `Slow bodies and handlers`() {
        // Four handler slots, ten slow pairing bodies.
        PairingHarness(dir, limits = limits.copy(jsonBodyTimeoutMs = 5_000)).use { h ->
            val port = h.http.port()
            val slow =
                (1..10).map {
                    connect(port, "127.0.0.2").also { s ->
                        s.getOutputStream().write(
                            "POST /api/v1/pairing HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: 30\r\n\r\n{"
                                .toByteArray(),
                        )
                    }
                }
            Thread.sleep(300)
            repeat(3) {
                val info = seconds { assertEquals(204, h.http.request("POST", "/api/v1/pairing/code").statusCode()) }
                assertTrue(info < 1.0, "answer after $info s")
                val web = seconds { assertEquals(404, h.http.get("/").statusCode()) }
                assertTrue(web < 1.0, "answer after $web s")
            }
            slow.forEach { it.close() }
        }
    }

    /** Spec `admin-access`: Late connections of a stopped server. */
    @Test
    fun `A connection accepted while the server stops is closed`() {
        val nano = LateConnections()
        val threads = AtomicInteger()
        val runner = BoundedAsyncRunner(limits, { "late" }, { _, _ -> threads.incrementAndGet() })
        val early = nano.Late(Socket())
        runner.exec(early)
        assertEquals(1, runner.size)
        runner.closeAll()
        assertTrue(early.closed)
        val late = nano.Late(Socket())
        runner.exec(late)
        assertTrue(late.closed, "the late connection is closed")
        assertEquals(0, runner.size)
        assertEquals(1, threads.get(), "the late connection gets no thread")
    }

    private class LateConnections : NanoHTTPD(0) {
        inner class Late(
            socket: Socket,
        ) : ClientHandler("".byteInputStream(), socket) {
            var closed = false

            override fun close() {
                closed = true
                super.close()
            }
        }
    }

    /** Spec `admin-access`: Request bodies without a length › Chunked JSON. */
    @Test
    fun `A chunked JSON body gets 411 and the connection closes`() {
        PairingHarness(dir, limits = limits).use { h ->
            val socket = connect(h.http.port(), "127.0.0.1")
            val json = """{"code":"123456"}"""
            socket.getOutputStream().write(
                (
                    "POST /api/v1/pairing HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\n\r\n" +
                        "${json.length.toString(16)}\r\n$json\r\n0\r\n\r\n"
                ).toByteArray(),
            )
            var answer: RawRes? = null
            val elapsed = seconds { answer = readResponse(socket.getInputStream()) }
            val res = answer!!
            Contract.check("POST", "/api/v1/pairing", res.status, res.headers["content-type"], res.body)
            assertEquals(411, res.status, res.body)
            assertTrue("\"length_required\"" in res.body, res.body)
            assertEquals("DENY", res.headers["x-frame-options"])
            assertTrue(elapsed < 0.8, "the answer does not wait for the drain deadline: $elapsed s")
            assertEquals(-1, socket.getInputStream().read(), "the connection is closed")
        }
    }

    /** Spec `admin-access`: Request bodies without a length › Chunked upload: larger than one read, and one that never ends. */
    @Test
    fun `A chunked upload gets 411 also when it does not end`() {
        val http = server()
        for (last in listOf("0\r\n\r\n", "")) {
            val socket = connect(http.port(), "127.0.0.1")
            val out = socket.getOutputStream()
            out.write(
                "POST /api/v1/ignore HTTP/1.1\r\nHost: x\r\nContent-Type: image/jpeg\r\nTransfer-Encoding: chunked\r\n\r\n".toByteArray(),
            )
            repeat(20) {
                out.write("8000\r\n".toByteArray())
                out.write(ByteArray(0x8000) { 1 })
                out.write("\r\n".toByteArray())
            }
            out.write(last.toByteArray())
            val elapsed = seconds { assertEquals(411, readResponse(socket.getInputStream()).status) }
            assertTrue(elapsed < limits.drainTimeoutMs / 1000.0 + 1.5, "answer after $elapsed s")
        }
    }

    /** Spec `admin-access`: Malformed percent signs. */
    @Test
    fun `A malformed percent sign in path or query gets 400`() {
        PairingHarness(dir, limits = limits).use { h ->
            for (target in listOf("/api/v1/info?x=%zz", "/api/v1/info?x=1&y=%", "/api/v1/%zz")) {
                val socket = connect(h.http.port(), "127.0.0.1")
                socket.getOutputStream().write("GET $target HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                val res = readResponse(socket.getInputStream())
                assertEquals(400, res.status, target)
                assertTrue("\"bad_request\"" in res.body, res.body)
                assertEquals("application/json; charset=utf-8", res.headers["content-type"])
                assertEquals("DENY", res.headers["x-frame-options"])
                assertEquals(-1, socket.getInputStream().read(), "the connection is closed")
            }
            assertFalse(h.log.recent(100).any { it.level == LogLevel.ERROR }, "${h.log.recent(100)}")
        }
    }

    /** Sends a request on a kept-alive connection and reads its answer. */
    private fun exchange(socket: Socket): RawRes {
        socket.getOutputStream().write(REQUEST.toByteArray())
        return readResponse(socket.getInputStream())
    }

    /** Reads one answer from [input], leaving the connection open. */
    private fun readResponse(input: InputStream): RawRes = RawRes.read(input, withBody = true)

    private companion object {
        const val REQUEST = "GET /api/v1/info HTTP/1.1\r\nHost: x\r\n\r\n"

        val NO_AUTH =
            object : Authenticator {
                override fun clientFor(request: HttpRequest): String? = null

                override fun hasValidImageSignature(
                    request: HttpRequest,
                    photoId: String,
                ) = false
            }
    }
}
