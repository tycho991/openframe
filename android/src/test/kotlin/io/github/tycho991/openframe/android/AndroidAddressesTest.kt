package io.github.tycho991.openframe.android

import android.content.Context
import android.net.ConnectivityManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.SocketException

/** Spec `kiosk-host`: Address lookup while a network goes away (design decision 4 of `android-review-fixes-2`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AndroidAddressesTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun up(
        name: String,
        address: String,
    ) = NetInterface(name, { true }, { listOf(InetAddress.getByName(address)) })

    private val gone = NetInterface("tun0", { throw SocketException("No such device") }, { listOf(InetAddress.getByName("10.8.0.2")) })

    private fun addresses(vararg interfaces: NetInterface) = AndroidPlatformInfo(app) { interfaces.toList() }.ipAddresses()

    /** `kiosk-host` › Address lookup while a network goes away › VPN ends during the lookup. */
    @Test
    fun `An interface that disappears is left out`() {
        assertEquals(listOf("192.168.100.215"), addresses(gone, up("wlan0", "192.168.100.215")))
        assertEquals(emptyList<String>(), addresses(gone))
    }

    @Test
    fun `An interface that disappears is left out when Android describes no network`() {
        shadowOf(app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).clearAllNetworks()
        assertEquals(listOf("192.168.100.215"), addresses(gone, up("wlan0", "192.168.100.215")))
    }

    @Test
    fun `An interface that is down is left out`() {
        val down = NetInterface("eth0", { false }, { listOf(InetAddress.getByName("192.168.100.216")) })
        assertEquals(listOf("192.168.100.215"), addresses(down, up("wlan0", "192.168.100.215")))
    }
}
