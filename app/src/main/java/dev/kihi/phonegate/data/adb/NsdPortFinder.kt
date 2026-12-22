package dev.kihi.phonegate.data.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.kihi.phonegate.domain.AdbService
import dev.kihi.phonegate.domain.PortFinder
import java.io.IOException
import java.net.NetworkInterface
import javax.inject.Inject
import kotlin.time.Duration
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Wireless debugging announces its random port on the local network, so listen for our own. */
class NsdPortFinder @Inject constructor(@ApplicationContext context: Context) : PortFinder {
    private val nsd = context.getSystemService(NsdManager::class.java)

    override suspend fun find(service: AdbService, timeout: Duration): Int? =
        withTimeoutOrNull(timeout) { ownPorts(service).first() }

    // resolveService is deprecated from Android 14, but its replacement does not exist on Android 11 to 13.
    @Suppress("DEPRECATION")
    private fun ownPorts(service: AdbService): Flow<Int> = callbackFlow {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) = nsd.resolveService(info, resolver())
            override fun onStartDiscoveryFailed(type: String, error: Int) {
                close(IOException("Searching for wireless debugging failed (code $error)."))
            }
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit

            private fun resolver() = object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, error: Int) = Unit
                override fun onServiceResolved(info: NsdServiceInfo) {
                    // Another phone on the same Wi-Fi may be announcing too. Only accept this one.
                    val isThisPhone = info.host?.let {
                        runCatching { NetworkInterface.getByInetAddress(it) }.getOrNull() != null
                    } ?: false
                    if (isThisPhone) trySend(info.port)
                }
            }
        }
        nsd.discoverServices(service.type, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
    }
}
