package dev.kihi.phonegate.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import dev.kihi.phonegate.domain.MonotonicClock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/** Counts down to [until]. Null when there is no limit running or it has passed. */
@Composable
fun rememberTimeLeft(clock: MonotonicClock, until: Duration?): State<Duration?> =
    produceState(initialValue = left(clock, until), until) {
        value = left(clock, until)
        while (value != null) {
            delay(500.milliseconds)
            value = left(clock, until)
        }
    }

private fun left(clock: MonotonicClock, until: Duration?): Duration? =
    until?.let { it - clock.now() }?.takeIf { it > Duration.ZERO }
