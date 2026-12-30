package de.martin.gedanken.list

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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.martin.gedanken.R
import de.martin.gedanken.data.DayGroup
import de.martin.gedanken.data.Review
import de.martin.gedanken.data.Thought
import de.martin.gedanken.ui.SmallButton

/** Was heute und diese Woche geschafft ist. Das Häkchen wegnehmen öffnet einen Eintrag wieder. */
@Composable
fun ReviewScreen(review: Review?, notice: Notice?, onReopen: (Thought) -> Unit, onUndo: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp)) {
            Text(
                stringResource(R.string.review_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            if (review != null) {
                Text(stringResource(R.string.review_today, review.today), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.review_week, review.week),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                review == null -> Unit
                review.groups.isEmpty() -> Text(
                    stringResource(R.string.review_empty),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
                else -> Done(review.groups, onReopen)
            }
            if (notice != null) NoticeBar(notice, onUndo, Modifier.align(Alignment.BottomCenter))
        }
        Box(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) { SmallButton(R.string.review_close, onClick = onClose) }
    }
}

@Composable
private fun Done(groups: List<DayGroup>, onReopen: (Thought) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        groups.forEach { group ->
            item(key = group.date.toString()) { Heading(dayTitle(group), Modifier.animateItem()) }
            items(group.thoughts, key = { it.id }) { thought ->
                val label = stringResource(R.string.review_reopen, thought.text)
                Row(
                    Modifier.animateItem().fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = true,
                        onCheckedChange = { onReopen(thought) },
                        modifier = Modifier.semantics { contentDescription = label },
                    )
                    Text(
                        thought.text,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}
