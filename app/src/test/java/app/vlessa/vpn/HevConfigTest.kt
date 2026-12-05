package app.vlessa.vpn

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HevConfigTest {
    @Test
    fun configPointsHevAtTheSwitchboardAndMapsDns() {
        val y = HevConfig.yaml(43210, "USER2345", "PASS2345")
        assertTrue(y.startsWith("tunnel:\n  mtu: 8500\n"))
        assertTrue(
            y.contains("socks5:\n  port: 43210\n  address: 127.0.0.1\n  username: 'USER2345'\n  password: 'PASS2345'\n")
        )
        assertTrue(y.contains("mapdns:\n  address: ${HevConfig.DNS}\n  port: 53\n"))
        assertTrue("the switchboard takes UDP only inside TCP", y.contains("  udp: 'tcp'\n"))
        assertFalse("margin left in config", y.contains("|"))
    }
}
