package dev.kihi.phonegate.ui.approval

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.kihi.phonegate.R
import dev.kihi.phonegate.domain.ApprovalRequest
import dev.kihi.phonegate.domain.DisplayText
import dev.kihi.phonegate.ui.theme.PhoneGateTheme
import dev.kihi.phonegate.ui.theme.Spacing
import kotlin.time.Duration

@Composable
fun ApprovalScreen(
    request: ApprovalRequest,
    secondsLeft: Long,
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    onAllowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxSize(), color = colors.surface) {
        Column(
            Modifier.safeDrawingPadding().padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(
                stringResource(R.string.approval_title, request.tool),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            // The buttons stay put below. Only the details scroll, however long the command is.
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text(stringResource(R.string.approval_exactly), style = MaterialTheme.typography.titleSmall)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        DisplayText.reveal(request.detail),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(Spacing.md),
                    )
                }
                request.reason?.let {
                    Text(stringResource(R.string.approval_reason), style = MaterialTheme.typography.titleSmall)
                    Text(DisplayText.reveal(it), style = MaterialTheme.typography.bodyLarge)
                }
            }
            Text(
                pluralStringResource(R.plurals.approval_seconds, secondsLeft.toInt(), secondsLeft.toInt()),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                val half = Modifier.weight(1f).heightIn(min = 56.dp)
                OutlinedButton(onClick = onDeny, modifier = half) { Text(stringResource(R.string.deny)) }
                Button(onClick = onAllow, modifier = half) { Text(stringResource(R.string.allow_once)) }
            }
            FilledTonalButton(onClick = onAllowAll, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.allow_all))
            }
        }
    }
}

@Preview(name = "Light")
@Preview(name = "Dark, large text", uiMode = Configuration.UI_MODE_NIGHT_YES, fontScale = 1.6f)
@Composable
private fun ApprovalPreview() = PhoneGateTheme {
    ApprovalScreen(
        ApprovalRequest(1, "shell", "pm clear com.example.app", "Reset the app before testing sign-in.", Duration.ZERO),
        32, {}, {}, {},
    )
}
