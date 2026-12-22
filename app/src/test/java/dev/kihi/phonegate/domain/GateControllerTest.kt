package dev.kihi.phonegate.domain

import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GateControllerTest {
    private val tailnetIp = InetAddress.getByName("100.100.1.2")

    private class Fakes(var address: InetAddress?, override var canToggle: Boolean = true) :
        TailnetAddressSource, WirelessDebugging, PortFinder, ShellBackend, GateServer {
        var port: Int? = 40000
        var idOutput = "uid=2000(shell) gid=2000(shell)\n"
        var connectError: Exception? = null
        var hangOnConnect: CompletableDeferred<Unit>? = null
        var servingOn: InetAddress? = null
        var shellConnected = false
        var wirelessOn: Boolean? = null
        val commands = mutableListOf<String>()

        override val isConnected get() = shellConnected
        override fun current() = address
        override fun set(on: Boolean) { wirelessOn = on }
        override suspend fun find(service: AdbService, timeout: Duration) = port
        override suspend fun pair(port: Int, code: String) = Unit
        override suspend fun connect(port: Int) {
            hangOnConnect?.await()
            connectError?.let { throw it }
            shellConnected = true
        }
        override suspend fun exec(command: String, timeout: Duration): ShellResult {
            commands += command
            return ShellResult(if (command == "id") idOutput else "", 0)
        }
        override suspend fun execRaw(command: String, timeout: Duration, input: InputStream?) = RawResult(ByteArray(0), 0)
        override suspend fun disconnect() { shellConnected = false }
        override suspend fun start(address: InetAddress) { servingOn = address }
        override suspend fun stop() { servingOn = null }
    }

    private fun controller(
        f: Fakes,
        clock: MonotonicClock = MonotonicClock { Duration.ZERO },
        approvals: ApprovalManager = ApprovalManager(clock),
        lastUse: LastUse = LastUse(clock),
    ) = GateController(AppIdentity("dev.kihi.phonegate", "1"), f, f, f, f, f, approvals, clock, lastUse)

    private fun TestScope.testClock() = MonotonicClock { testScheduler.currentTime.milliseconds }

    private fun assertFullyOff(gate: GateController, f: Fakes) {
        assertEquals(GatePhase.OFF, gate.state.value.phase)
        assertEquals(null, f.servingOn)
        assertFalse(f.shellConnected)
        assertEquals(false, f.wirelessOn)
    }

    @Test fun `starts off with nothing running`() {
        val f = Fakes(tailnetIp)
        assertEquals(GatePhase.OFF, controller(f).state.value.phase)
        assertEquals(null, f.servingOn)
    }

    @Test fun `turning on serves on the Tailscale address`() = runTest {
        val f = Fakes(tailnetIp)
        val gate = controller(f)
        assertTrue(gate.turnOn())
        assertEquals(GatePhase.ON, gate.state.value.phase)
        assertEquals(tailnetIp, f.servingOn)
    }

    @Test fun `without Tailscale nothing starts`() = runTest {
        val f = Fakes(address = null)
        val gate = controller(f)
        assertFalse(gate.turnOn())
        assertFullyOff(gate, f)
        assertTrue(f.commands.isEmpty())
    }

    @Test fun `every failure on the way leaves the gate fully off`() = runTest {
        val breakages = listOf<Fakes.() -> Unit>(
            { port = null },
            { connectError = IOException("refused") },
            { idOutput = "uid=10234(u0_a234)" },
        )
        breakages.forEach { breakIt ->
            val f = Fakes(tailnetIp).apply(breakIt)
            val gate = controller(f)
            assertFalse(gate.turnOn())
            assertFullyOff(gate, f)
            assertFalse("the reason is shown", gate.state.value.log.last().ok)
        }
    }

    @Test fun `turning off stops everything`() = runTest {
        val f = Fakes(tailnetIp)
        val gate = controller(f)
        gate.turnOn()
        gate.turnOff()
        assertFullyOff(gate, f)
    }

    @Test fun `cancelling while starting leaves the gate fully off`() = runTest {
        val f = Fakes(tailnetIp).apply { hangOnConnect = CompletableDeferred() }
        val gate = controller(f)
        val job = launch { gate.turnOn() }
        runCurrent()
        assertEquals(GatePhase.STARTING, gate.state.value.phase)
        job.cancelAndJoin()
        assertFullyOff(gate, f)
    }

    @Test fun `pairing asks for the toggle permission and never opens the server`() = runTest {
        val f = Fakes(tailnetIp, canToggle = false)
        val gate = controller(f)
        assertTrue(gate.pair(41000, "123456"))
        assertTrue(f.commands.any { it == "pm grant dev.kihi.phonegate android.permission.WRITE_SECURE_SETTINGS" })
        assertEquals(null, f.servingOn)
        assertFalse(f.shellConnected)
        assertEquals(GatePhase.OFF, gate.state.value.phase)
    }

    @Test fun `turns off after 30 minutes without use, counted from the last use`() = runTest {
        val lastUse = LastUse(testClock())
        val gate = controller(Fakes(tailnetIp), testClock(), lastUse = lastUse)
        gate.turnOn()
        val reason = async { gate.superviseUntilOff() }
        advanceTimeBy(20.minutes)
        lastUse.mark()
        advanceTimeBy(29.minutes)
        assertFalse("still in use", reason.isCompleted)
        advanceTimeBy(2.minutes)
        assertTrue(reason.await().contains("30 minutes"))
    }

    @Test fun `allow all never carries over into a new session`() = runTest {
        val approvals = ApprovalManager(testClock())
        val gate = controller(Fakes(tailnetIp), testClock(), approvals)
        approvals.startAllowAll()
        gate.turnOn()
        assertFalse(approvals.allowAllActive)
    }

    @Test fun `turns off as soon as Tailscale drops or changes address`() = runTest {
        listOf(null, InetAddress.getByName("100.100.9.9")).forEach { changed ->
            val f = Fakes(tailnetIp)
            val gate = controller(f, testClock())
            gate.turnOn()
            val reason = async { gate.superviseUntilOff() }
            f.address = changed
            advanceTimeBy(4.seconds)
            assertTrue(reason.await().contains("Tailscale"))
        }
    }

    @Test fun `a short Wi-Fi drop reconnects and stays on`() = runTest {
        val f = Fakes(tailnetIp)
        val gate = controller(f, testClock())
        gate.turnOn()
        val reason = async { gate.superviseUntilOff() }
        f.shellConnected = false
        f.connectError = IOException("no Wi-Fi")
        advanceTimeBy(20.seconds)
        f.connectError = null
        advanceTimeBy(2.minutes)
        assertTrue(f.shellConnected)
        assertFalse(reason.isCompleted)
        reason.cancelAndJoin()
    }

    @Test fun `a long Wi-Fi drop turns the gate off`() = runTest {
        val f = Fakes(tailnetIp)
        val gate = controller(f, testClock())
        gate.turnOn()
        val reason = async { gate.superviseUntilOff() }
        f.shellConnected = false
        f.connectError = IOException("no Wi-Fi")
        advanceTimeBy(70.seconds)
        assertTrue(reason.isCompleted)
        assertTrue(reason.await().contains("debug connection"))
    }
}
