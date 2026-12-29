package de.martin.gedanken.list

import androidx.lifecycle.ViewModel
import de.martin.gedanken.data.DayGroup
import de.martin.gedanken.data.Thought
import de.martin.gedanken.data.ThoughtDao
import de.martin.gedanken.data.groupByDay
import java.time.Instant
import java.time.ZoneId
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class Editing(val id: Long, val draft: String)

sealed interface Notice {
    data class Done(val thought: Thought) : Notice
    data object Failed : Notice
}

/** Liste der offenen Gedanken. [scope] muss die Oberfläche überleben, damit angefangenes Schreiben zu Ende läuft. */
class ListModel(
    private val dao: ThoughtDao,
    private val scope: CoroutineScope,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val onError: (Exception) -> Unit = {},
    private val log: (String) -> Unit = {},
) : ViewModel() {

    /** Damit "Heute" nach Mitternacht zu "Gestern" wird, auch wenn die Liste offen bleibt. */
    private val everyMinute = flow {
        while (true) {
            emit(Unit)
            delay(1.minutes)
        }
    }

    /** Leer (null) heißt: noch nicht geladen. */
    val groups: StateFlow<List<DayGroup>?> =
        combine(dao.observeOpen(), everyMinute) { thoughts, _ -> groupByDay(thoughts, now(), zone()) }
            .stateIn(scope, SharingStarted.WhileSubscribed(), null)

    private val mutableEditing = MutableStateFlow<Editing?>(null)
    val editing: StateFlow<Editing?> = mutableEditing.asStateFlow()

    private val mutableNotice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = mutableNotice.asStateFlow()
    private var noticeTimer: Job? = null

    fun check(thought: Thought) = write({ dao.markDone(thought.id, now()) }) {
        log("Abgehakt: Eintrag ${thought.id}")
        show(Notice.Done(thought))
    }

    fun undo() {
        val done = mutableNotice.value as? Notice.Done ?: return
        show(null)
        write({ dao.restore(done.thought.id) }) { log("Zurückgeholt: Eintrag ${done.thought.id}") }
    }

    fun edit(thought: Thought) {
        mutableEditing.value = Editing(thought.id, thought.text)
    }

    fun changeEdit(text: String) {
        mutableEditing.value = mutableEditing.value?.copy(draft = text)
    }

    fun cancelEdit() {
        mutableEditing.value = null
    }

    /** Bei einem Fehler bleibt der Bearbeiten-Bildschirm mit dem Text offen. */
    fun saveEdit() {
        val current = mutableEditing.value ?: return
        if (current.draft.isBlank()) return
        write({ dao.updateText(current.id, current.draft.trim()) }) {
            if (mutableEditing.value?.id == current.id) mutableEditing.value = null
        }
    }

    /** App verlassen: Die Änderung wird gespeichert, wie ein halb getippter Gedanke auch. */
    fun leave() = saveEdit()

    /** Null getroffene Zeilen sind genauso ein Fehler wie eine Ausnahme: Beides hat nichts geändert. */
    private fun write(action: suspend () -> Int, onSuccess: () -> Unit = {}) {
        scope.launch {
            val changed = try {
                action() == 1
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
                false
            }
            if (changed) onSuccess() else show(Notice.Failed)
        }
    }

    private fun show(notice: Notice?) {
        noticeTimer?.cancel()
        mutableNotice.value = notice
        if (notice == null) return
        noticeTimer = scope.launch {
            delay(NOTICE_TIME)
            mutableNotice.value = null
        }
    }

    companion object {
        val NOTICE_TIME = 5.seconds
    }
}
