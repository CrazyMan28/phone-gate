package dev.kihi.phonegate.domain

import java.io.InputStream
import java.net.InetAddress
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Runs commands as the phone's own debugging (shell) user. */
interface ShellBackend {
    val isConnected: Boolean
    suspend fun pair(port: Int, code: String)
    suspend fun connect(port: Int)
    suspend fun exec(command: String, timeout: Duration = 20.seconds): ShellResult

    /** Keeps the exact bytes the command prints, and can feed it [input]. */
    suspend fun execRaw(command: String, timeout: Duration = 20.seconds, input: InputStream? = null): RawResult
    suspend fun disconnect()
}

enum class AdbService(val type: String) {
    PAIRING("_adb-tls-pairing._tcp"),
    CONNECT("_adb-tls-connect._tcp"),
}

/** Finds the random port that this phone's wireless debugging is using. */
interface PortFinder {
    suspend fun find(service: AdbService, timeout: Duration): Int?
}

interface WirelessDebugging {
    /** False until setup has granted the app permission to flip the system setting. */
    val canToggle: Boolean
    fun set(on: Boolean)
}

interface TailnetAddressSource {
    fun current(): InetAddress?
}

interface GateServer {
    suspend fun start(address: InetAddress)
    suspend fun stop()
}

data class AppIdentity(val packageName: String, val version: String)
