package dev.kihi.phonegate.ui.home

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.kihi.phonegate.R
import dev.kihi.phonegate.domain.ActivityEntry
import dev.kihi.phonegate.domain.GatePhase
import dev.kihi.phonegate.domain.LogLine
import dev.kihi.phonegate.domain.Outcome
import dev.kihi.phonegate.ui.theme.PhoneGateTheme
import dev.kihi.phonegate.ui.theme.Spacing
import java.text.DateFormat
import java.util.Date
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class HomeUiState(
    val phase: GatePhase = GatePhase.OFF,
    val log: List<LogLine> = emptyList(),
    val allowAllLeft: Duration? = null,
    val recent: List<ActivityEntry> = emptyList(),
)

sealed interface HomeAction {
    data object Pair : HomeAction
    data object TurnOn : HomeAction
    data object TurnOff : HomeAction
    data object AllowAll : HomeAction
    data object StopAllowAll : HomeAction
    data object CopyCommand : HomeAction
    data object ShareCommand : HomeAction
    data object NewToken : HomeAction
    data object CopyLog : HomeAction
}

@Composable
fun HomeScreen(state: HomeUiState, onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        LazyColumn(
            contentPadding = PaddingValues(
                start = Spacing.lg,
                end = Spacing.lg,
                top = insets.calculateTopPadding() + Spacing.lg,
                bottom = insets.calculateBottomPadding() + Spacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "gate") { GateCard(state.phase, onAction, Modifier.widthIn(max = 560.dp)) }
            if (state.phase == GatePhase.ON) {
                item(key = "allow-all") { AllowAllCard(state.allowAllLeft, onAction, Modifier.widthIn(max = 560.dp)) }
            }
            if (state.recent.isNotEmpty()) {
                item(key = "recent-title") { SectionTitle(R.string.recent_title, Modifier.widthIn(max = 560.dp)) }
                items(state.recent.take(20), key = { "recent-${it.id}" }) { RecentRow(it, Modifier.widthIn(max = 560.dp)) }
            }
            item(key = "connect") { ConnectSection(onAction, Modifier.widthIn(max = 560.dp)) }
            item(key = "setup") { SetupSection(state.phase, onAction, Modifier.widthIn(max = 560.dp)) }
            if (state.log.isNotEmpty()) {
                item(key = "log-title") { LogHeader(onAction, Modifier.widthIn(max = 560.dp)) }
                itemsIndexed(state.log, key = { index, _ -> index }) { _, line ->
                    LogRow(line, Modifier.widthIn(max = 560.dp))
                }
            }
        }
    }
}

@Composable
private fun GateCard(phase: GatePhase, onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
    val on = phase == GatePhase.ON
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = if (on) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (on) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val title = when (phase) {
                GatePhase.OFF -> R.string.status_off
                GatePhase.STARTING -> R.string.status_starting
                GatePhase.ON -> R.string.status_on
            }
            Text(
                stringResource(title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
            )
            Text(
                stringResource(if (on) R.string.status_on_detail else R.string.status_off_detail),
                style = MaterialTheme.typography.bodyLarge,
            )
            val buttonModifier = Modifier.fillMaxWidth().padding(top = Spacing.sm).heightIn(min = 56.dp)
            if (phase == GatePhase.OFF) {
                Button(onClick = { onAction(HomeAction.TurnOn) }, modifier = buttonModifier) {
                    Text(stringResource(R.string.turn_on))
                }
            } else {
                Button(onClick = { onAction(HomeAction.TurnOff) }, modifier = buttonModifier) {
                    Text(stringResource(R.string.turn_off))
                }
            }
        }
    }
}

@Composable
private fun AllowAllCard(left: Duration?, onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = if (left != null) colors.errorContainer else colors.surfaceContainer,
        contentColor = if (left != null) colors.onErrorContainer else colors.onSurface,
    ) {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (left == null) {
                Text(stringResource(R.string.allow_all_detail), style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(
                    onClick = { onAction(HomeAction.AllowAll) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.allow_all)) }
            } else {
                val clock = left.toComponents { minutes, seconds, _ -> "%d:%02d".format(minutes, seconds) }
                Text(stringResource(R.string.allow_all_left, clock), style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = { onAction(HomeAction.StopAllowAll) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.allow_all_stop)) }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: Int, modifier: Modifier = Modifier) = Text(
    stringResource(text),
    style = MaterialTheme.typography.titleMedium,
    modifier = modifier.fillMaxWidth().semantics { heading() },
)

@Composable
private fun RecentRow(entry: ActivityEntry, modifier: Modifier = Modifier) {
    val outcome = when (entry.outcome) {
        Outcome.RAN -> R.string.outcome_ran
        Outcome.ALLOWED -> R.string.outcome_allowed
        Outcome.REFUSED -> R.string.outcome_refused
        Outcome.FAILED -> R.string.outcome_failed
    }
    val time = remember(entry.atMillis) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(entry.atMillis)) }
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(entry.tool, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(outcome),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(time, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SetupSection(phase: GatePhase, onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(R.string.setup_title)
        Text(stringResource(R.string.setup_steps), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(
            onClick = { onAction(HomeAction.Pair) },
            enabled = phase == GatePhase.OFF,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.pair_button)) }
    }
}

/** The command itself is never shown, because it holds the token and screen readers would see it. */
@Composable
private fun ConnectSection(onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(R.string.connect_title)
        Text(stringResource(R.string.connect_detail), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val half = Modifier.weight(1f).heightIn(min = 48.dp)
            FilledTonalButton(onClick = { onAction(HomeAction.ShareCommand) }, modifier = half) {
                Text(stringResource(R.string.connect_share))
            }
            OutlinedButton(onClick = { onAction(HomeAction.CopyCommand) }, modifier = half) {
                Text(stringResource(R.string.connect_copy))
            }
        }
        TextButton(onClick = { onAction(HomeAction.NewToken) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.connect_new_token))
        }
    }
}

@Composable
private fun LogHeader(onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(
            stringResource(R.string.log_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        TextButton(onClick = { onAction(HomeAction.CopyLog) }) { Text(stringResource(R.string.copy_log)) }
    }
}

@Composable
private fun LogRow(line: LogLine, modifier: Modifier = Modifier) {
    val prefix = stringResource(if (line.ok) R.string.log_ok else R.string.log_problem)
    Text(
        "$prefix  ${line.text}",
        style = MaterialTheme.typography.bodyMedium,
        color = if (line.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        modifier = modifier.fillMaxWidth(),
    )
}

private val previewLog = listOf(
    LogLine(true, "Tailscale is connected."),
    LogLine(true, "Debug shell works: uid=2000(shell)"),
    LogLine(false, "Could not find wireless debugging."),
)

@Preview(name = "Off")
@Composable
private fun OffPreview() = PhoneGateTheme { HomeScreen(HomeUiState(), {}) }

@Preview(name = "On, dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "On, large text", fontScale = 1.8f)
@Composable
private fun OnPreview() = PhoneGateTheme {
    val recent = listOf(ActivityEntry(2, 0, "shell", Outcome.ALLOWED), ActivityEntry(1, 0, "screenshot", Outcome.RAN))
    HomeScreen(HomeUiState(GatePhase.ON, previewLog, 761.seconds, recent), {})
}
