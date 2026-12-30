package io.github.tycho991.openframe.core.http

import com.sun.management.UnixOperatingSystemMXBean
import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.testing.TestClock
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.lang.management.ManagementFactory
import java.net.InetSocketAddress
import java.net.ServerSocket

/** Spec `kiosk-host`: Server port unavailable, Failed bind leaves no socket open. */
class FrameServerTest {
    private val log = AppLog(TestClock())

    @Test
    fun `Retries on a taken port leave no socket open`() {
        val os = ManagementFactory.getOperatingSystemMXBean()
        assumeTrue(os is UnixOperatingSystemMXBean, "Counting file descriptors needs a Unix JVM")
        val fds = { (os as UnixOperatingSystemMXBean).openFileDescriptorCount }
        ServerSocket().use { taken ->
            taken.bind(InetSocketAddress("0.0.0.0", 0))
            val server = FrameServer(taken.localPort, Dispatchers.IO, log, { HttpResponse.noContent() })
            server.start(localOnly = false)
            assertTrue(server.state.value is ServerState.Failed, server.state.value.toString())
            val before = fds()
            repeat(50) { server.start(localOnly = false) }
            val after = fds()
            assertTrue(after - before < 10, "$before file descriptors before 50 retries, $after after")
            assertTrue(server.state.value is ServerState.Failed)
            server.stop()
        }
    }
}
