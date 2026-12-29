package de.martin.gedanken.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.martin.gedanken.capture.CaptureActions
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.capture.CaptureScreen
import de.martin.gedanken.capture.CaptureState
import de.martin.gedanken.list.EditScreen
import de.martin.gedanken.list.ListModel
import de.martin.gedanken.list.ListScreen
import de.martin.gedanken.list.Notice

/** Die ganze App: Die Liste ist der Ruhezustand, Aufnehmen, Tippen und Bearbeiten liegen darüber. */
@Composable
fun GedankenScreen(flow: CaptureFlow, list: ListModel, onRecord: () -> Unit) {
    val capture by flow.state.collectAsStateWithLifecycle()
    val editing by list.editing.collectAsStateWithLifecycle()
    val notice by list.notice.collectAsStateWithLifecycle()
    val groups by list.groups.collectAsStateWithLifecycle()

    val view = LocalView.current
    LaunchedEffect(capture) {
        if (capture is CaptureState.Saved) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    // Merkt sich, wohin die Liste gescrollt war, während ein anderer Bildschirm zu sehen ist.
    val savedState = rememberSaveableStateHolder()
    val capturing = capture !is CaptureState.Idle && capture !is CaptureState.Saved
    val edit = editing
    when {
        capturing -> {
            BackHandler(onBack = flow::close)
            CaptureScreen(
                capture,
                CaptureActions(
                    onStart = onRecord,
                    onFinish = flow::finish,
                    onType = flow::type,
                    onDraftChange = flow::changeDraft,
                    onSaveDraft = flow::saveDraft,
                    onLoadModel = flow::loadModel,
                ),
            )
        }
        edit != null -> {
            BackHandler(onBack = list::cancelEdit)
            EditScreen(
                edit,
                failed = notice is Notice.Failed,
                onChange = list::changeEdit,
                onSave = list::saveEdit,
                onCancel = list::cancelEdit,
            )
        }
        else -> savedState.SaveableStateProvider("Liste") {
            ListScreen(
                groups,
                notice,
                onCheck = list::check,
                onUndo = list::undo,
                onEdit = list::edit,
                onRecord = onRecord,
                onType = flow::type,
            )
        }
    }
}
