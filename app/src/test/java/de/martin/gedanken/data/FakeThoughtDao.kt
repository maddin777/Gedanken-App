package de.martin.gedanken.data

import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Attrappe im Arbeitsspeicher. Die echten Abfragen prüft ThoughtDaoTest. */
class FakeThoughtDao(vararg start: Thought) : ThoughtDao {
    val all = MutableStateFlow(start.toList())
    var error: Exception? = null
    var readError: Exception? = null

    /** Größer als 0, wenn es darauf ankommt, dass Speichern wie in echt einen Moment dauert. */
    var insertMillis = 0L

    override suspend fun insert(thought: Thought): Long {
        if (insertMillis > 0) delay(insertMillis)
        error?.let { throw it }
        val id = (all.value.maxOfOrNull { it.id } ?: 0) + 1
        all.value += thought.copy(id = id)
        return id
    }

    override suspend fun replaceText(id: Long, before: String, after: String): Int {
        if (insertMillis > 0) delay(insertMillis)
        return change(id, { it.text == before && it.doneAt == null }) { it.copy(text = after) }
    }

    override suspend fun discard(id: Long, provisional: String): Int {
        val hits = change(id, { it.text == provisional }) { it }
        if (hits > 0) all.value = all.value.filter { it.id != id }
        return hits
    }

    override suspend fun markDone(id: Long, doneAt: Instant) = change(id) { it.copy(doneAt = doneAt) }
    override suspend fun restore(id: Long) = change(id) { it.copy(doneAt = null) }
    override suspend fun reopen(id: Long) = change(id) { it.copy(doneAt = null, startedAt = null) }
    override fun observeDone(): Flow<List<Thought>> = all.map { list -> list.filter { it.doneAt != null } }
    override suspend fun markStarted(id: Long, startedAt: Instant) =
        change(id, { it.doneAt == null }) { it.copy(startedAt = startedAt) }
    override suspend fun stopOthers(id: Long): Int {
        all.value = all.value.map { if (it.id == id) it else it.copy(startedAt = null) }
        return 0
    }
    override suspend fun stop(id: Long) = change(id) { it.copy(startedAt = null) }
    override fun observeAll(): Flow<List<Thought>> = all.map { list -> readError?.let { throw it } ?: list }
    override fun observeOpen(): Flow<List<Thought>> = all.map { list -> list.filter { it.doneAt == null } }

    private fun change(id: Long, matches: (Thought) -> Boolean = { true }, edit: (Thought) -> Thought): Int {
        error?.let { throw it }
        val hits = all.value.count { it.id == id && matches(it) }
        all.value = all.value.map { if (it.id == id && matches(it)) edit(it) else it }
        return hits
    }
}
