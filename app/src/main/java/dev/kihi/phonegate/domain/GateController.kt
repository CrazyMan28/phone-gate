package dev.kihi.phonegate.domain

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
) {
    private val mutex = Mutex()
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

    private suspend fun connectShell() {
        if (wireless.canToggle) wireless.set(true)
        val port = ports.find(AdbService.CONNECT, 20.seconds)
            ?: fail("Could not find wireless debugging. Check that Wi-Fi and Wireless debugging are on.")
        note("Found this phone's wireless debugging.")
        shell.connect(port)
        val id = shell.exec("id")
        if (!id.output.contains("uid=2000")) fail("Connected, but got an unexpected user: ${id.output.trim()}")
        note("Debug shell works: ${id.output.trim().substringBefore(' ')}")
        if (!wireless.canToggle) {
            val grant = shell.exec("pm grant ${app.packageName} android.permission.WRITE_SECURE_SETTINGS")
            if (grant.succeeded) note("The app can now switch wireless debugging on and off.")
            else problem("Could not get permission to toggle wireless debugging: ${grant.output.trim()}")
        }
    }

    private suspend fun shutDown() = withContext(NonCancellable) {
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
    }
}
