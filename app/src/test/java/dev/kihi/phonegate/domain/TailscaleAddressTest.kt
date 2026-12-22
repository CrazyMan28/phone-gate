package dev.kihi.phonegate.domain

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TailscaleAddressTest {
    private fun ip(value: String): InetAddress = InetAddress.getByName(value)

    @Test fun `recognises only the tailnet ranges`() {
        listOf("100.64.0.0", "100.100.1.2", "100.127.255.255", "fd7a:115c:a1e0::1").forEach {
            assertTrue(it, TailscaleAddress.isTailnet(ip(it)))
        }
        listOf("100.63.255.255", "100.128.0.0", "192.168.0.5", "10.0.0.1", "127.0.0.1", "0.0.0.0", "fd7a:115c:a1e1::1", "::1").forEach {
            assertFalse(it, TailscaleAddress.isTailnet(ip(it)))
        }
    }

    @Test fun `ignores a carrier address in the same range`() {
        assertNull(TailscaleAddress.pick(listOf(NetworkAddress(isVpn = false, ip("100.70.1.1")))))
    }

    @Test fun `ignores Wi-Fi and other VPNs`() {
        val candidates = listOf(NetworkAddress(false, ip("192.168.0.5")), NetworkAddress(true, ip("10.8.0.2")))
        assertNull(TailscaleAddress.pick(candidates))
    }

    @Test fun `picks the Tailscale address when a carrier address is listed first`() {
        val candidates = listOf(NetworkAddress(false, ip("100.70.1.1")), NetworkAddress(true, ip("100.101.1.1")))
        assertEquals(ip("100.101.1.1"), TailscaleAddress.pick(candidates))
    }
}
