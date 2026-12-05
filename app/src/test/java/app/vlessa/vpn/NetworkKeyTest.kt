package app.vlessa.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkKeyTest {
    @Test
    fun wifiIsToldApartByItsGateways() {
        val home = NetworkKey.of(wifi = true, cellular = true, wired = false, gateways = listOf("192.168.1.1", "fe80::1%wlan0"))
        assertEquals(home, NetworkKey.of(wifi = true, cellular = false, wired = false, gateways = listOf("fe80::1%wlan0", "192.168.1.1")))
        assertTrue(home!!.matches(Regex("wifi:[0-9a-f]{8}")))
        assertNotEquals(home, NetworkKey.of(wifi = true, cellular = false, wired = false, gateways = listOf("10.0.0.1")))
        assertEquals("wifi", NetworkKey.of(wifi = true, cellular = false, wired = false, gateways = emptyList()))
        assertEquals("cell", NetworkKey.of(wifi = false, cellular = true, wired = false, gateways = listOf("10.64.64.64")))
        assertEquals("wired", NetworkKey.of(wifi = false, cellular = false, wired = true, gateways = emptyList()))
        assertNull(NetworkKey.of(wifi = false, cellular = false, wired = false, gateways = emptyList()))
    }

    @Test
    fun onlyAnotherNetworkIsTold() {
        assertEquals("cell", NetworkKey.change("", "cell"))
        assertEquals("wifi:0a1b2c3d", NetworkKey.change("cell", "wifi:0a1b2c3d"))
        assertEquals("cell", NetworkKey.change("wifi:0a1b2c3d", "cell"))
        assertNull(NetworkKey.change("cell", "cell"))
        assertNull(NetworkKey.change("cell", null))
        // A Wi-Fi reported for a moment without its gateways is the one the phone is on.
        assertNull(NetworkKey.change("wifi:0a1b2c3d", "wifi"))
        assertEquals("wifi", NetworkKey.change("cell", "wifi"))
    }
}
