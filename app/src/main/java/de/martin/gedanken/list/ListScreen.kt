package de.martin.gedanken.list

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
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
import de.martin.gedanken.data.OpenList
import de.martin.gedanken.data.Thought
import de.martin.gedanken.ui.BigButton
import de.martin.gedanken.ui.DraftField
import de.martin.gedanken.ui.SmallButton
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class ListActions(
    val onCheck: (Thought) -> Unit,
    val onUndo: () -> Unit,
    val onEdit: (Thought) -> Unit,
    val onStart: (Thought) -> Unit,
    val onStop: (Thought) -> Unit,
    val onReview: () -> Unit,
    val onDrive: () -> Unit,
    val onRecord: () -> Unit,
    val onType: () -> Unit,
)

@Composable
fun ListScreen(open: OpenList?, doneToday: Int, driveNeedsUser: Boolean, notice: Notice?, actions: ListActions) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = actions.onDrive) {
                Text(stringResource(R.string.drive_open), style = MaterialTheme.typography.titleMedium)
            }
            TextButton(onClick = actions.onReview) {
                Text(
                    if (doneToday > 0) stringResource(R.string.review_open_today, doneToday) else stringResource(R.string.review_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        // Bleibt stehen, bis es behoben ist. Sonst verlässt man sich auf eine Tabelle, die längst veraltet ist.
        if (driveNeedsUser) {
            Text(
                stringResource(R.string.drive_alert),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .clickable(onClick = actions.onDrive)
                    .padding(horizontal = 12.dp, vertical = 16.dp),
            )
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                open == null -> Unit // Noch nicht geladen: nichts behaupten, was gleich nicht mehr stimmt.
                open.current == null && open.groups.isEmpty() -> Text(
                    stringResource(R.string.list_empty),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
                else -> Thoughts(open, actions)
            }
            if (notice != null) NoticeBar(notice, actions.onUndo, Modifier.align(Alignment.BottomCenter))
        }
        Column(
            Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BigButton(R.string.capture_new, onClick = actions.onRecord)
            SmallButton(R.string.capture_type, onClick = actions.onType)
        }
    }
}

@Composable
private fun Thoughts(open: OpenList, actions: ListActions) {
    val listState = rememberLazyListState()
    // Sonst bliebe ein neuer oder gerade begonnener Eintrag über dem sichtbaren Bereich versteckt. Nach dem Ändern oder
    // Abhaken bleibt die Liste dagegen stehen, wo sie war.
    val newest = listOfNotNull(open.current, open.groups.firstOrNull()?.thoughts?.first())
        .maxWith(compareBy({ it.createdAt }, { it.id })).id
    val current = open.current?.id ?: 0
    var lastNewest by rememberSaveable { mutableLongStateOf(newest) }
    var lastCurrent by rememberSaveable { mutableLongStateOf(current) }
    LaunchedEffect(newest, current) {
        if (newest > lastNewest) {
            listState.scrollToItem(0)
            // Ein langer Eintrag in Arbeit kann den neuen verdecken.
            if (current != 0L && !listState.shows(newest)) listState.scrollToItem(CURRENT_ITEMS)
        } else if (current != lastCurrent && current != 0L) {
            listState.scrollToItem(0)
        }
        lastNewest = newest
        lastCurrent = current
    }

    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
        open.current?.let { thought ->
            item(key = "current") { Heading(stringResource(R.string.list_current), Modifier.animateItem()) }
            item(key = thought.id) { ThoughtRow(thought, current = true, actions, Modifier.animateItem()) }
        }
        open.groups.forEach { group ->
            item(key = group.date.toString()) { Heading(dayTitle(group), Modifier.animateItem()) }
            items(group.thoughts, key = { it.id }) { thought ->
                ThoughtRow(thought, current = false, actions, Modifier.animateItem())
            }
        }
    }
}

/** Überschrift und Eintrag in Arbeit, danach beginnen die Tage. */
private const val CURRENT_ITEMS = 2

private fun LazyListState.shows(key: Long): Boolean = layoutInfo.visibleItemsInfo.any {
    it.key == key && it.offset + it.size <= layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
}

@Composable
internal fun Heading(text: String, modifier: Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun ThoughtRow(thought: Thought, current: Boolean, actions: ListActions, modifier: Modifier) {
    val checkLabel = stringResource(R.string.list_check, thought.text)
    val highlight = Modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primaryContainer)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).then(if (current) highlight else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = false,
            onCheckedChange = { actions.onCheck(thought) },
            modifier = Modifier.semantics { contentDescription = checkLabel },
        )
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.weight(1f)
                .clickable(onClickLabel = stringResource(R.string.list_edit)) { actions.onEdit(thought) }
                .heightIn(min = 56.dp)
                .padding(horizontal = 4.dp, vertical = 8.dp),
        ) {
            Text(thought.text, style = MaterialTheme.typography.bodyLarge)
        }
        IconButton(onClick = { if (current) actions.onStop(thought) else actions.onStart(thought) }) {
            Icon(
                painterResource(if (current) R.drawable.ic_stop else R.drawable.ic_start),
                contentDescription = stringResource(if (current) R.string.list_stop else R.string.list_start, thought.text),
                tint = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
internal fun NoticeBar(notice: Notice, onUndo: () -> Unit, modifier: Modifier) {
    Snackbar(
        modifier = modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        action = {
            if (notice != Notice.Failed) {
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
        val text = when (notice) {
            is Notice.Done -> R.string.list_done
            is Notice.Reopened -> R.string.review_reopened
            Notice.Failed -> R.string.list_failed
        }
        Text(stringResource(text))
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
internal fun dayTitle(group: DayGroup): String = when (group.kind) {
    DayKind.TODAY -> stringResource(R.string.list_today)
    DayKind.YESTERDAY -> stringResource(R.string.list_yesterday)
    DayKind.OTHER -> formatDay(group.date)
}

/** Immer mit Jahr, das spart die Frage, welcher Dezember gemeint ist. Die App ist durchgehend deutsch. */
internal fun formatDay(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", Locale.GERMAN))
