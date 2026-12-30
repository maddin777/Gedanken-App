package de.martin.gedanken.drive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.martin.gedanken.R
import de.martin.gedanken.ui.BigButton
import de.martin.gedanken.ui.SmallButton
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class DriveActions(val onChoose: () -> Unit, val onRetry: () -> Unit, val onTurnOff: () -> Unit, val onClose: () -> Unit)

@Composable
fun DriveScreen(state: DriveState, problem: DriveProblem?, actions: DriveActions) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.drive_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                statusText(state),
                style = MaterialTheme.typography.titleLarge,
                color = if (state.needsUser) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (problem != null) {
                Text(
                    stringResource(
                        when (problem) {
                            DriveProblem.NOT_DRIVE -> R.string.drive_choice_failed
                            DriveProblem.HAS_CONTENT -> R.string.drive_has_content
                            DriveProblem.NOT_SAVED -> R.string.drive_not_saved
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                stringResource(if (state == DriveState.Off) R.string.drive_privacy else R.string.drive_turn_off_hint),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state == DriveState.Off) {
            BigButton(R.string.drive_choose, onClick = actions.onChoose)
        } else {
            if (state == DriveState.Failed || state == DriveState.Missing) SmallButton(R.string.drive_retry, onClick = actions.onRetry)
            SmallButton(R.string.drive_choose_again, onClick = actions.onChoose)
            SmallButton(R.string.drive_turn_off, onClick = actions.onTurnOff)
        }
        SmallButton(R.string.review_close, onClick = actions.onClose)
    }
}

@Composable
private fun statusText(state: DriveState): String = when (state) {
    DriveState.Off -> stringResource(R.string.drive_off)
    DriveState.Sending -> stringResource(R.string.drive_sending)
    is DriveState.Saved -> stringResource(R.string.drive_saved, formatTime(state.at, ZoneId.systemDefault()))
    DriveState.Failed -> stringResource(R.string.drive_failed)
    DriveState.Missing -> stringResource(R.string.drive_missing)
    DriveState.Protected -> stringResource(R.string.drive_protected)
}

internal fun formatTime(time: Instant, zone: ZoneId): String =
    time.atZone(zone).format(DateTimeFormatter.ofPattern("EEEE, d. MMMM, HH:mm 'Uhr'", Locale.GERMAN))
