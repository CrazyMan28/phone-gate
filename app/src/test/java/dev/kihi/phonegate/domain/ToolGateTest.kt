package dev.kihi.phonegate.domain

import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToolGateTest {
    private var ownScreenVisible = false

    private fun TestScope.approvals() = ApprovalManager { testScheduler.currentTime.milliseconds }
    private fun gate(approvals: ApprovalManager) = ToolGate(approvals) { ownScreenVisible }

    private suspend fun ToolGate.refused(tool: String): Boolean {
        var ran = false
        val refused = try {
            run(tool, tool) { ran = true }
            false
        } catch (_: ToolRefused) {
            true
        }
        assertEquals("a refused tool must not run", !refused, ran)
        return refused
    }

    @Test fun `only the agreed tools are free`() {
        assertEquals(
            setOf(
                "screenshot", "ui_dump", "current_app", "device_info", "logcat", "crash_log", "list_apps", "app_info",
                "launch_app", "tap", "tap_text", "swipe", "type_text", "key",
            ),
            ToolPolicy.free,
        )
        listOf("shell", "install_apk", "uninstall_app", "force_stop", "clear_app_data", "settings_put", "read_file", "write_file", "something_new", "Tap", "")
            .forEach { assertEquals(it, Access.ASK, ToolPolicy.accessFor(it)) }
    }

    @Test fun `free tools run without a prompt`() = runTest {
        val approvals = approvals()
        assertFalse(gate(approvals).refused("screenshot"))
        assertNull(approvals.pending.value)
    }

    @Test fun `a risky tool runs only after it is allowed`() = runTest {
        val approvals = approvals()
        val gate = gate(approvals)
        var ran = false
        val call = async { gate.run("shell", "ls") { ran = true } }
        runCurrent()
        assertFalse(ran)
        approvals.answer(approvals.pending.value!!.id, true)
        call.await()
        assertTrue(ran)
    }

    @Test fun `a denied tool never runs`() = runTest {
        val approvals = approvals()
        val gate = gate(approvals)
        val call = async { gate.refused("shell") }
        runCurrent()
        approvals.answer(approvals.pending.value!!.id, false)
        assertTrue(call.await())
    }

    @Test fun `nothing can touch the screen while a request is waiting`() = runTest {
        val approvals = approvals()
        val gate = gate(approvals)
        val call = async { gate.refused("shell") }
        runCurrent()
        ToolPolicy.input.forEach { assertTrue(it, gate.refused(it)) }
        approvals.answer(approvals.pending.value!!.id, false)
        call.await()
        ToolPolicy.input.forEach { assertFalse(it, gate.refused(it)) }
    }

    @Test fun `nothing can touch the screen while Phone Gate is showing`() = runTest {
        val gate = gate(approvals())
        ownScreenVisible = true
        ToolPolicy.input.forEach { assertTrue(it, gate.refused(it)) }
        assertFalse(gate.refused("screenshot"))
    }

    @Test fun `a prompt waits for a swipe that is still moving`() = runTest {
        val approvals = approvals()
        val gate = gate(approvals)
        val finger = CompletableDeferred<Unit>()
        val swipe = async { gate.run("swipe", "swipe") { finger.await() } }
        runCurrent()
        val shell = async { gate.refused("shell") }
        runCurrent()
        assertNull("no prompt under a moving finger", approvals.pending.value)
        finger.complete(Unit)
        swipe.await()
        runCurrent()
        assertNotNull(approvals.pending.value)
        approvals.answer(approvals.pending.value!!.id, false)
        shell.await()
    }

    @Test fun `allow all still blocks touching Phone Gate itself`() = runTest {
        val approvals = approvals()
        val gate = gate(approvals)
        approvals.startAllowAll()
        ownScreenVisible = true
        assertFalse(gate.refused("shell"))
        assertTrue(gate.refused("tap"))
    }

    @Test fun `records what happened`() = runTest {
        val approvals = approvals()
        val gate = gate(approvals)
        gate.refused("screenshot")
        runCatching { gate.run("logcat", "logcat") { throw IOException("gone") } }
        ownScreenVisible = true
        gate.refused("tap")
        assertEquals(
            listOf("tap" to Outcome.REFUSED, "logcat" to Outcome.FAILED, "screenshot" to Outcome.RAN),
            gate.recent.value.map { it.tool to it.outcome },
        )
    }
}
