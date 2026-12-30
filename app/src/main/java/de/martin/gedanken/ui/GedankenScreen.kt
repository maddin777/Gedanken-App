package de.martin.gedanken.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.martin.gedanken.capture.CaptureActions
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.capture.CaptureScreen
import de.martin.gedanken.capture.CaptureState
import de.martin.gedanken.capture.SavedHaptic
import de.martin.gedanken.list.EditScreen
import de.martin.gedanken.list.ListActions
import de.martin.gedanken.list.ListModel
import de.martin.gedanken.list.ListScreen
import de.martin.gedanken.list.Notice
import de.martin.gedanken.list.ReviewScreen

/** Die ganze App: Die Liste ist der Ruhezustand, Aufnehmen, Tippen und Bearbeiten liegen darüber. */
@Composable
fun GedankenScreen(flow: CaptureFlow, list: ListModel, onRecord: () -> Unit) {
    val capture by flow.state.collectAsStateWithLifecycle()
    val editing by list.editing.collectAsStateWithLifecycle()
    val notice by list.notice.collectAsStateWithLifecycle()
    val review by list.review.collectAsStateWithLifecycle()
    val reviewing by list.reviewing.collectAsStateWithLifecycle()
    val open by list.open.collectAsStateWithLifecycle()

    SavedHaptic(capture)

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
        reviewing -> {
            BackHandler(onBack = list::closeReview)
            ReviewScreen(review, notice, onReopen = list::reopen, onUndo = list::undo, onClose = list::closeReview)
        }
        else -> savedState.SaveableStateProvider("Liste") {
            ListScreen(
                open,
                doneToday = review?.today ?: 0,
                notice,
                ListActions(
                    onCheck = list::check,
                    onUndo = list::undo,
                    onEdit = list::edit,
                    onStart = list::start,
                    onStop = list::stop,
                    onReview = list::openReview,
                    onRecord = onRecord,
                    onType = flow::type,
                ),
            )
        }
    }
}
