package dev.kihi.phonegate.data.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.kihi.phonegate.domain.NetworkAddress
import dev.kihi.phonegate.domain.TailnetAddressSource
import dev.kihi.phonegate.domain.TailscaleAddress
import java.net.InetAddress
import javax.inject.Inject

class VpnTailnetAddressSource @Inject constructor(@ApplicationContext context: Context) : TailnetAddressSource {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    @Suppress("DEPRECATION") // There is no other way to list current networks on demand.
    override fun current(): InetAddress? = TailscaleAddress.pick(
        connectivity.allNetworks.flatMap { network ->
            val isVpn = connectivity.getNetworkCapabilities(network)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ?: false
            connectivity.getLinkProperties(network)?.linkAddresses.orEmpty().map { NetworkAddress(isVpn, it.address) }
        },
    )
}
