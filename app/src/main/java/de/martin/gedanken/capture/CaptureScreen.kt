package de.martin.gedanken.capture

import android.view.HapticFeedbackConstants
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.martin.gedanken.R
import de.martin.gedanken.ui.BigButton
import de.martin.gedanken.ui.DraftField
import de.martin.gedanken.ui.SmallButton

class CaptureActions(
    val onStart: () -> Unit,
    val onFinish: () -> Unit,
    val onType: () -> Unit,
    val onDraftChange: (String) -> Unit,
    val onSaveDraft: () -> Unit,
    val onLoadModel: () -> Unit,
)

@Composable
fun CaptureScreen(state: CaptureState, actions: CaptureActions) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (state) {
            is CaptureState.Listening -> Listening(state, actions)
            is CaptureState.Typing -> Typing(state, actions)
            is CaptureState.Saving -> Body(state.text)
            // Nur bei der Kachel zu sehen, in der App steht dann schon die Liste da.
            is CaptureState.Saved -> {
                Title(R.string.capture_saved)
                Body(state.text)
            }
            CaptureState.Idle -> Unit
        }
    }
}

@Composable
private fun ColumnScope.Listening(state: CaptureState.Listening, actions: CaptureActions) {
    KeepScreenOn()
    Title(
        when {
            state.finishing -> R.string.capture_finishing
            state.micReady && state.slow -> R.string.capture_loading
            state.micReady -> R.string.capture_listening
            else -> R.string.capture_starting
        },
    )
    Body(state.text)
    BigButton(R.string.capture_finish, enabled = !state.finishing && state.hearing, onClick = actions.onFinish)
    SmallButton(R.string.capture_type, actions.onType)
}

/** Vorher gäbe es nichts zu beenden, und die Aufnahme wäre leer. */
private val CaptureState.Listening.hearing get() = micReady || text.isNotEmpty()

@Composable
private fun ColumnScope.Typing(state: CaptureState.Typing, actions: CaptureActions) {
    if (state.problem != null) Title(state.problem.message)
    // Nur wer selbst auf "Tippen" geht, bekommt gleich die Tastatur.
    key(state.field) {
        DraftField(state.draft, actions.onDraftChange, focused = state.problem == null, Modifier.fillMaxWidth().weight(1f))
    }
    BigButton(R.string.capture_save, enabled = state.draft.isNotBlank(), onClick = actions.onSaveDraft)
    when (state.problem) {
        Problem.MODEL_MISSING, Problem.MODEL_FAILED -> SmallButton(R.string.capture_load_model, actions.onLoadModel)
        Problem.MIC_DENIED -> SmallButton(R.string.capture_allow_mic, actions.onStart)
        else -> SmallButton(R.string.capture_speak, actions.onStart)
    }
}

private val Problem.message: Int
    @StringRes get() = when (this) {
        Problem.NOTHING_HEARD -> R.string.problem_nothing_heard
        Problem.MIC_DENIED -> R.string.problem_mic_denied
        Problem.MODEL_MISSING -> R.string.problem_model_missing
        Problem.MODEL_LOADING -> R.string.problem_model_loading
        Problem.MODEL_READY -> R.string.problem_model_ready
        Problem.MODEL_FAILED -> R.string.problem_model_failed
        Problem.NO_RECOGNIZER -> R.string.problem_no_recognizer
        Problem.RECORDING_FAILED -> R.string.problem_recording_failed
        Problem.SAVE_FAILED -> R.string.problem_save_failed
    }

@Composable
private fun Title(@StringRes text: Int) = Text(stringResource(text), style = MaterialTheme.typography.titleLarge)

/** Nimmt den freien Platz ein, damit die Knöpfe unten in Daumennähe bleiben. */
@Composable
private fun ColumnScope.Body(text: String) = Text(
    text,
    style = MaterialTheme.typography.headlineMedium,
    modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
)

/** Kurze Vibration beim Speichern, soweit das Handy sie für Berührungen erlaubt. */
@Composable
fun SavedHaptic(state: CaptureState) {
    val view = LocalView.current
    LaunchedEffect(state) {
        if (state is CaptureState.Saved) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
