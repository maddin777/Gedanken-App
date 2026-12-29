package de.martin.gedanken.capture

import android.view.HapticFeedbackConstants
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.martin.gedanken.R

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
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (state) {
                CaptureState.Idle -> {
                    Body("")
                    BigButton(R.string.capture_new, onClick = actions.onStart)
                    SmallButton(R.string.capture_type, actions.onType)
                }
                is CaptureState.Listening -> Listening(state, actions)
                is CaptureState.Typing -> Typing(state, actions)
                is CaptureState.Saving -> Body(state.text)
                is CaptureState.Saved -> Saved(state, actions)
            }
        }
    }
}

@Composable
private fun ColumnScope.Listening(state: CaptureState.Listening, actions: CaptureActions) {
    KeepScreenOn()
    Title(
        when {
            state.finishing -> R.string.capture_finishing
            state.micReady -> R.string.capture_listening
            else -> R.string.capture_starting
        },
    )
    Body(state.text)
    BigButton(R.string.capture_finish, enabled = !state.finishing, onClick = actions.onFinish)
    SmallButton(R.string.capture_type, actions.onType)
}

@Composable
private fun ColumnScope.Typing(state: CaptureState.Typing, actions: CaptureActions) {
    val focus = remember { FocusRequester() }
    if (state.problem == null) {
        // Nur wer selbst auf "Tippen" geht, bekommt gleich die Tastatur.
        LaunchedEffect(Unit) { focus.requestFocus() }
    } else {
        Title(state.problem.message)
    }
    OutlinedTextField(
        value = state.draft,
        onValueChange = actions.onDraftChange,
        placeholder = { Text(stringResource(R.string.capture_type_hint)) },
        textStyle = MaterialTheme.typography.titleLarge,
        modifier = Modifier.fillMaxWidth().weight(1f).focusRequester(focus),
    )
    BigButton(R.string.capture_save, enabled = state.draft.isNotBlank(), onClick = actions.onSaveDraft)
    when (state.problem) {
        Problem.MODEL_MISSING, Problem.MODEL_FAILED -> SmallButton(R.string.capture_load_model, actions.onLoadModel)
        Problem.MIC_DENIED -> SmallButton(R.string.capture_allow_mic, actions.onStart)
        else -> SmallButton(R.string.capture_speak, actions.onStart)
    }
}

@Composable
private fun ColumnScope.Saved(state: CaptureState.Saved, actions: CaptureActions) {
    val view = LocalView.current
    LaunchedEffect(state) { view.performHapticFeedback(HapticFeedbackConstants.CONFIRM) }
    Title(R.string.capture_saved)
    Body(state.text)
    BigButton(R.string.capture_new, onClick = actions.onStart)
    SmallButton(R.string.capture_type, actions.onType)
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

@Composable
private fun BigButton(@StringRes label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun SmallButton(@StringRes label: Int, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(stringResource(label))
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
