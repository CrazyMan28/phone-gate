package dev.kihi.phonegate.domain

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Time since the phone started. Changing the phone's date cannot stretch a time limit. */
fun interface MonotonicClock {
    fun now(): Duration
}

/** [detail] is exactly what will run. [reason] is only what the agent claims. */
data class ApprovalRequest(
    val id: Long,
    val tool: String,
    val detail: String,
    val reason: String?,
    val expiresAt: Duration,
)

enum class Decision { ALLOWED, DENIED, TIMED_OUT }

@Singleton
class ApprovalManager @Inject constructor(private val clock: MonotonicClock) {
    private val oneAtATime = Mutex()
    private val _pending = MutableStateFlow<ApprovalRequest?>(null)
    private val _allowAllUntil = MutableStateFlow<Duration?>(null)

    @Volatile private var answer: CompletableDeferred<Boolean>? = null
    private var lastId = 0L

    val pending: StateFlow<ApprovalRequest?> = _pending.asStateFlow()
    val allowAllUntil: StateFlow<Duration?> = _allowAllUntil.asStateFlow()

    val allowAllActive: Boolean get() = _allowAllUntil.value?.let { clock.now() < it } ?: false

    /** Shows the request on the phone and waits. No answer means no. */
    suspend fun ask(tool: String, detail: String, reason: String?): Decision = oneAtATime.withLock {
        if (allowAllActive) return@withLock Decision.ALLOWED
        val mine = CompletableDeferred<Boolean>()
        answer = mine
        _pending.value = ApprovalRequest(++lastId, tool, detail, reason, clock.now() + ANSWER_LIMIT)
        try {
            when (withTimeoutOrNull(ANSWER_LIMIT) { mine.await() }) {
                true -> Decision.ALLOWED
                false -> Decision.DENIED
                null -> Decision.TIMED_OUT
            }
        } finally {
            answer = null
            _pending.value = null
        }
    }

    /** Ignores answers meant for an earlier request, such as a tap on an old notification. */
    fun answer(id: Long, allow: Boolean) {
        if (_pending.value?.id == id) answer?.complete(allow)
    }

    /** Only call this after the owner has confirmed with their fingerprint. */
    fun startAllowAll() {
        _allowAllUntil.value = clock.now() + ALLOW_ALL_LIMIT
        answer?.complete(true)
    }

    fun stopAllowAll() {
        _allowAllUntil.value = null
    }

    fun reset() {
        stopAllowAll()
        answer?.complete(false)
    }

    companion object {
        val ANSWER_LIMIT = 45.seconds
        val ALLOW_ALL_LIMIT = 15.minutes
    }
}
