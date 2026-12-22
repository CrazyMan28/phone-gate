package dev.kihi.phonegate.domain

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration

/** When an agent last did something. A client that only stays connected does not count. */
@Singleton
class LastUse @Inject constructor(private val clock: MonotonicClock) {
    @Volatile private var at = Duration.ZERO

    fun mark() {
        at = clock.now()
    }

    fun idleFor(): Duration = clock.now() - at
}
