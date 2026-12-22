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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import dev.kihi.phonegate.domain.GatePhase
import dev.kihi.phonegate.domain.GateState
import dev.kihi.phonegate.domain.LogLine
import dev.kihi.phonegate.ui.theme.PhoneGateTheme
import dev.kihi.phonegate.ui.theme.Spacing

sealed interface HomeAction {
    data object Pair : HomeAction
    data object TurnOn : HomeAction
    data object TurnOff : HomeAction
    data object CopyLog : HomeAction
}

@Composable
fun HomeScreen(state: GateState, onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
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
private fun SetupSection(phase: GatePhase, onAction: (HomeAction) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(
            stringResource(R.string.setup_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.setup_steps), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(
            onClick = { onAction(HomeAction.Pair) },
            enabled = phase == GatePhase.OFF,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.pair_button)) }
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
private fun OffPreview() = PhoneGateTheme { HomeScreen(GateState(), {}) }

@Preview(name = "On, dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "On, large text", fontScale = 1.8f)
@Composable
private fun OnPreview() = PhoneGateTheme { HomeScreen(GateState(GatePhase.ON, previewLog), {}) }
