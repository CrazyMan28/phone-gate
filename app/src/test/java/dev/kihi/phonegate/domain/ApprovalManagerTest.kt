package dev.kihi.phonegate.domain

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ApprovalManagerTest {
    private fun TestScope.manager() = ApprovalManager { testScheduler.currentTime.milliseconds }

    @Test fun `allow and deny reach the caller`() = runTest {
        val approvals = manager()
        listOf(true to Decision.ALLOWED, false to Decision.DENIED).forEach { (allow, expected) ->
            val decision = async { approvals.ask("shell", "ls", null) }
            runCurrent()
            approvals.answer(approvals.pending.value!!.id, allow)
            assertEquals(expected, decision.await())
            assertNull(approvals.pending.value)
        }
    }

    @Test fun `no answer within 45 seconds means no`() = runTest {
        val approvals = manager()
        val decision = async { approvals.ask("shell", "ls", null) }
        advanceTimeBy(44.seconds)
        assertFalse(decision.isCompleted)
        advanceTimeBy(2.seconds)
        assertEquals(Decision.TIMED_OUT, decision.await())
        assertNull(approvals.pending.value)
    }

    @Test fun `an answer to an old request does not approve a new one`() = runTest {
        val approvals = manager()
        val first = async { approvals.ask("shell", "ls", null) }
        runCurrent()
        val oldId = approvals.pending.value!!.id
        approvals.answer(oldId, false)
        first.await()
        val second = async { approvals.ask("shell", "rm -rf /sdcard", null) }
        runCurrent()
        approvals.answer(oldId, true)
        runCurrent()
        assertFalse(second.isCompleted)
        assertNotNull(approvals.pending.value)
        second.cancelAndJoin()
    }

    @Test fun `allow all approves the waiting request, then ends after 15 minutes`() = runTest {
        val approvals = manager()
        val waiting = async { approvals.ask("shell", "ls", null) }
        runCurrent()
        approvals.startAllowAll()
        assertEquals(Decision.ALLOWED, waiting.await())
        assertEquals(Decision.ALLOWED, approvals.ask("shell", "ls", null))
        advanceTimeBy(14.minutes + 59.seconds)
        assertTrue(approvals.allowAllActive)
        advanceTimeBy(1.seconds)
        assertFalse(approvals.allowAllActive)
        val asksAgain = async { approvals.ask("shell", "ls", null) }
        runCurrent()
        assertNotNull(approvals.pending.value)
        asksAgain.cancelAndJoin()
    }

    @Test fun `stopping or resetting ends allow all at once`() = runTest {
        val approvals = manager()
        listOf(approvals::stopAllowAll, approvals::reset).forEach { stop ->
            approvals.startAllowAll()
            stop()
            assertFalse(approvals.allowAllActive)
        }
    }

    @Test fun `resetting denies whatever is waiting`() = runTest {
        val approvals = manager()
        val decision = async { approvals.ask("shell", "ls", null) }
        runCurrent()
        approvals.reset()
        assertEquals(Decision.DENIED, decision.await())
    }

    @Test fun `a cancelled request disappears from the phone`() = runTest {
        val approvals = manager()
        val decision = async { approvals.ask("shell", "ls", null) }
        runCurrent()
        decision.cancelAndJoin()
        assertNull(approvals.pending.value)
    }
}
