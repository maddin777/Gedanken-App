package de.martin.gedanken.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.martin.gedanken.R
import de.martin.gedanken.data.DayGroup
import de.martin.gedanken.data.DayKind
import de.martin.gedanken.data.Thought
import de.martin.gedanken.ui.BigButton
import de.martin.gedanken.ui.DraftField
import de.martin.gedanken.ui.SmallButton
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ListScreen(
    groups: List<DayGroup>?,
    notice: Notice?,
    onCheck: (Thought) -> Unit,
    onUndo: () -> Unit,
    onEdit: (Thought) -> Unit,
    onRecord: () -> Unit,
    onType: () -> Unit,
) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                groups == null -> Unit // Noch nicht geladen: nichts behaupten, was gleich nicht mehr stimmt.
                groups.isEmpty() -> Text(
                    stringResource(R.string.list_empty),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
                else -> Thoughts(groups, onCheck, onEdit)
            }
            if (notice != null) NoticeBar(notice, onUndo, Modifier.align(Alignment.BottomCenter))
        }
        Column(
            Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BigButton(R.string.capture_new, onClick = onRecord)
            SmallButton(R.string.capture_type, onClick = onType)
        }
    }
}

@Composable
private fun Thoughts(groups: List<DayGroup>, onCheck: (Thought) -> Unit, onEdit: (Thought) -> Unit) {
    val listState = rememberLazyListState()
    // Sonst bliebe ein neuer Eintrag über dem sichtbaren Bereich versteckt. Nach dem Ändern oder Abhaken bleibt die
    // Liste dagegen stehen, wo sie war.
    val newest = groups.first().thoughts.first().id
    var lastNewest by rememberSaveable { mutableLongStateOf(newest) }
    LaunchedEffect(newest) {
        if (newest > lastNewest) listState.scrollToItem(0)
        lastNewest = newest
    }

    LazyColumn(state = listState, contentPadding = PaddingValues(top = 16.dp, bottom = 88.dp)) {
        groups.forEach { group ->
            item(key = group.date.toString()) {
                Text(
                    dayTitle(group),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.animateItem()
                        .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp)
                        .semantics { heading() },
                )
            }
            items(group.thoughts, key = { it.id }) { thought ->
                ThoughtRow(thought, onCheck, onEdit, Modifier.animateItem())
            }
        }
    }
}

@Composable
private fun ThoughtRow(thought: Thought, onCheck: (Thought) -> Unit, onEdit: (Thought) -> Unit, modifier: Modifier) {
    val checkLabel = stringResource(R.string.list_check, thought.text)
    Row(modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = false,
            onCheckedChange = { onCheck(thought) },
            modifier = Modifier.semantics { contentDescription = checkLabel },
        )
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.weight(1f)
                .clickable(onClickLabel = stringResource(R.string.list_edit)) { onEdit(thought) }
                .heightIn(min = 56.dp)
                .padding(horizontal = 4.dp, vertical = 8.dp),
        ) {
            Text(thought.text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun NoticeBar(notice: Notice, onUndo: () -> Unit, modifier: Modifier) {
    Snackbar(
        modifier = modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        action = {
            if (notice is Notice.Done) {
                TextButton(onClick = onUndo) {
                    Text(
                        stringResource(R.string.list_undo),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.inversePrimary,
                    )
                }
            }
        },
    ) {
        Text(stringResource(if (notice is Notice.Done) R.string.list_done else R.string.list_failed))
    }
}

@Composable
fun EditScreen(editing: Editing, failed: Boolean, onChange: (String) -> Unit, onSave: () -> Unit, onCancel: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(if (failed) R.string.problem_save_failed else R.string.list_edit),
            style = MaterialTheme.typography.titleLarge,
        )
        DraftField(editing.draft, onChange, focused = true, Modifier.fillMaxWidth().weight(1f))
        BigButton(R.string.capture_save, enabled = editing.draft.isNotBlank(), onClick = onSave)
        SmallButton(R.string.list_cancel, onClick = onCancel)
    }
}

@Composable
private fun dayTitle(group: DayGroup): String = when (group.kind) {
    DayKind.TODAY -> stringResource(R.string.list_today)
    DayKind.YESTERDAY -> stringResource(R.string.list_yesterday)
    DayKind.OTHER -> formatDay(group.date)
}

/** Immer mit Jahr, das spart die Frage, welcher Dezember gemeint ist. Die App ist durchgehend deutsch. */
internal fun formatDay(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", Locale.GERMAN))
