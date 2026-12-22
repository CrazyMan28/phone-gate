package dev.kihi.phonegate.domain

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** An address on one of the phone's networks, and whether that network is a VPN. */
data class NetworkAddress(val isVpn: Boolean, val address: InetAddress)

object TailscaleAddress {
    private val TAILNET_V6_PREFIX = byteArrayOf(0xfd.toByte(), 0x7a, 0x11, 0x5c, 0xa1.toByte(), 0xe0.toByte())

    /** True for 100.64.0.0/10 and Tailscale's own IPv6 range. */
    fun isTailnet(address: InetAddress): Boolean {
        val bytes = address.address
        return when (address) {
            is Inet4Address -> bytes[0].toInt() == 100 && (bytes[1].toInt() and 0xC0) == 64
            is Inet6Address -> TAILNET_V6_PREFIX.indices.all { bytes[it] == TAILNET_V6_PREFIX[it] }
            else -> false
        }
    }

    /**
     * The address to serve on, or null when there is none. The VPN check matters because mobile
     * carriers also hand out 100.64.0.0/10 addresses, and serving there would expose the phone.
     */
    fun pick(candidates: List<NetworkAddress>): InetAddress? =
        candidates.firstOrNull { it.isVpn && it.address is Inet4Address && isTailnet(it.address) }?.address
}
