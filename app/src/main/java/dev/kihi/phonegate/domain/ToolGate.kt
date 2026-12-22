package dev.kihi.phonegate.domain

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** True while any Phone Gate screen, or its fingerprint check, is in front of the owner. */
fun interface OwnScreen {
    fun isVisible(): Boolean
}

/** The message is sent back to the agent, so it says what to do next. */
class ToolRefused(message: String) : Exception(message)

enum class Outcome { RAN, ALLOWED, REFUSED, FAILED }

data class ActivityEntry(val id: Long, val atMillis: Long, val tool: String, val outcome: Outcome)

/** Every tool call goes through [run]. There is no other way to reach the shell from a request. */
@Singleton
class ToolGate @Inject constructor(
    private val approvals: ApprovalManager,
    private val ownScreen: OwnScreen,
) {
    // Held while touching the screen and while a request is waiting, so the two can never overlap.
    private val screenLock = Mutex()
    private val _recent = MutableStateFlow<List<ActivityEntry>>(emptyList())
    val recent: StateFlow<List<ActivityEntry>> = _recent.asStateFlow()

    suspend fun <T> run(tool: String, detail: String, reason: String? = null, action: suspend () -> T): T {
        val asks = ToolPolicy.accessFor(tool) == Access.ASK
        try {
            val result = when {
                tool in ToolPolicy.input -> touchScreen(action)
                asks -> { requireApproval(tool, detail, reason); action() }
                else -> action()
            }
            record(tool, if (asks) Outcome.ALLOWED else Outcome.RAN)
            return result
        } catch (e: ToolRefused) {
            record(tool, Outcome.REFUSED)
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            record(tool, Outcome.FAILED)
            throw e
        }
    }

    private suspend fun <T> touchScreen(action: suspend () -> T): T {
        refuseIfWaiting()
        return screenLock.withLock {
            refuseIfWaiting()
            if (ownScreen.isVisible()) throw ToolRefused("Phone Gate is on screen, so touch and typing are blocked. Wait for the owner to leave it.")
            action()
        }
    }

    private suspend fun requireApproval(tool: String, detail: String, reason: String?) {
        if (approvals.allowAllActive) return
        refuseIfWaiting()
        val decision = screenLock.withLock { approvals.ask(tool, detail, reason) }
        when (decision) {
            Decision.ALLOWED -> Unit
            Decision.DENIED -> throw ToolRefused("The owner denied this. Do not retry it. Ask them what they would like instead.")
            Decision.TIMED_OUT -> throw ToolRefused("The owner did not answer in time. Ask them to watch their phone, then try again.")
        }
    }

    private fun refuseIfWaiting() {
        if (approvals.pending.value != null) throw ToolRefused("Another request is waiting for the owner. Try again once it is answered.")
    }

    private fun record(tool: String, outcome: Outcome) = _recent.update { entries ->
        val next = ActivityEntry((entries.firstOrNull()?.id ?: 0) + 1, System.currentTimeMillis(), tool, outcome)
        (listOf(next) + entries).take(MAX_ENTRIES)
    }

    private companion object {
        const val MAX_ENTRIES = 100
    }
}
