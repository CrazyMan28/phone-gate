package dev.kihi.phonegate.domain

import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class GatePhase { OFF, STARTING, ON }

data class LogLine(val ok: Boolean, val text: String)

data class GateState(val phase: GatePhase = GatePhase.OFF, val log: List<LogLine> = emptyList())

/** Owns the switch. Everything it starts is stopped again whenever it is not fully ON. */
@Singleton
class GateController @Inject constructor(
    private val app: AppIdentity,
    private val tailnet: TailnetAddressSource,
    private val wireless: WirelessDebugging,
    private val ports: PortFinder,
    private val shell: ShellBackend,
    private val server: GateServer,
    private val approvals: ApprovalManager,
    private val clock: MonotonicClock,
) {
    private val mutex = Mutex()
    @Volatile private var lastUsed = Duration.ZERO
    @Volatile private var servingOn: InetAddress? = null
    private val _state = MutableStateFlow(GateState())
    val state: StateFlow<GateState> = _state.asStateFlow()

    suspend fun turnOn(): Boolean = mutex.withLock {
        if (_state.value.phase == GatePhase.ON) return@withLock true
        _state.value = GateState(GatePhase.STARTING)
        val started = guarded {
            val address = tailnet.current() ?: fail("Tailscale is not connected on this phone.")
            note("Tailscale is connected.")
            connectShell()
            server.start(address)
            servingOn = address
            markUsed()
            note("Server is listening on the Tailscale address only.")
        }
        if (started) _state.update { it.copy(phase = GatePhase.ON) } else shutDown()
        started
    }

    suspend fun turnOff() = mutex.withLock {
        if (_state.value.phase == GatePhase.OFF) return@withLock
        shutDown()
        note("Turned off.")
    }

    /** Call for every request that passes the token check. Keeps the gate from timing out while in use. */
    fun markUsed() {
        lastUsed = clock.now()
    }

    /** Runs while the gate is on, and returns the reason once it has to turn off. */
    suspend fun superviseUntilOff(): String {
        var lostAt: Duration? = null
        while (true) {
            delay(CHECK_EVERY)
            if (tailnet.current() != servingOn) return "Tailscale disconnected, so the gate turned off."
            if (clock.now() - lastUsed >= IDLE_LIMIT) return "Not used for 30 minutes, so the gate turned off."
            if (shell.isConnected) {
                lostAt = null
                continue
            }
            // Android drops wireless debugging when Wi-Fi changes, even briefly, so try to get it back.
            val since = lostAt ?: clock.now().also {
                lostAt = it
                problem("Lost the debug connection. Trying to get it back.")
            }
            val left = RECONNECT_LIMIT - (clock.now() - since)
            if (left <= Duration.ZERO) return "Could not get the debug connection back, so the gate turned off."
            if (withTimeoutOrNull(left) { tryReconnect() } == true) note("Reconnected.")
        }
    }

    private suspend fun tryReconnect(): Boolean = try {
        connectShell(quiet = true)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** One-time setup: pair with the phone's own wireless debugging, then allow the app to toggle it. */
    suspend fun pair(port: Int, code: String): Boolean = mutex.withLock {
        val paired = guarded {
            shell.pair(port, code)
            note("Paired with this phone.")
            connectShell()
            note("Setup is finished. You can turn the gate on.")
        }
        withContext(NonCancellable) { runCatching { shell.disconnect() } }
        paired
    }

    fun note(text: String) = append(LogLine(ok = true, text))

    fun problem(text: String) = append(LogLine(ok = false, text))

    private suspend fun connectShell(quiet: Boolean = false) {
        if (wireless.canToggle) wireless.set(true)
        val port = ports.find(AdbService.CONNECT, 20.seconds)
            ?: fail("Could not find wireless debugging. Check that Wi-Fi and Wireless debugging are on.")
        if (!quiet) note("Found this phone's wireless debugging.")
        shell.connect(port)
        val id = shell.exec("id")
        if (!id.output.contains("uid=2000")) fail("Connected, but got an unexpected user: ${id.output.trim()}")
        if (!quiet) note("Debug shell works: ${id.output.trim().substringBefore(' ')}")
        if (!wireless.canToggle) {
            val grant = shell.exec("pm grant ${app.packageName} android.permission.WRITE_SECURE_SETTINGS")
            if (grant.succeeded) note("The app can now switch wireless debugging on and off.")
            else problem("Could not get permission to toggle wireless debugging: ${grant.output.trim()}")
        }
    }

    private suspend fun shutDown() = withContext(NonCancellable) {
        approvals.reset()
        servingOn = null
        runCatching { server.stop() }
        runCatching { shell.disconnect() }
        runCatching { if (wireless.canToggle) wireless.set(false) }
        _state.update { it.copy(phase = GatePhase.OFF) }
    }

    private suspend fun guarded(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        shutDown()
        throw e
    } catch (e: Exception) {
        problem(e.message ?: e.javaClass.simpleName)
        false
    }

    private fun append(line: LogLine) = _state.update { it.copy(log = (it.log + line).takeLast(MAX_LOG)) }

    private fun fail(message: String): Nothing = throw IllegalStateException(message)

    private companion object {
        const val MAX_LOG = 100
        val CHECK_EVERY = 3.seconds
        val IDLE_LIMIT = 30.minutes
        val RECONNECT_LIMIT = 60.seconds
    }
}
