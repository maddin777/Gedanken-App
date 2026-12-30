package de.martin.gedanken.list

import androidx.lifecycle.ViewModel
import de.martin.gedanken.data.OpenList
import de.martin.gedanken.data.Review
import de.martin.gedanken.data.Thought
import de.martin.gedanken.data.ThoughtDao
import de.martin.gedanken.data.openList
import de.martin.gedanken.data.review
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

/** [thought] ist der Eintrag, wie er beim Öffnen dastand. */
data class Editing(val thought: Thought, val draft: String = thought.text)

/** Bildschirme neben der Liste, von dort erreichbar. */
enum class Page { LIST, REVIEW, DRIVE }

sealed interface Notice {
    data class Done(val thought: Thought) : Notice
    data class Reopened(val thought: Thought) : Notice
    data object Failed : Notice
}

/** Liste der offenen Gedanken und Rückblick auf die erledigten. [scope] muss die Oberfläche überleben, damit angefangenes Schreiben zu Ende läuft. */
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
    val open: StateFlow<OpenList?> =
        combine(dao.observeOpen(), everyMinute) { thoughts, _ -> openList(thoughts, now(), zone()) }
            .stateIn(scope, SharingStarted.WhileSubscribed(), null)

    val review: StateFlow<Review?> =
        combine(dao.observeDone(), everyMinute) { done, _ -> review(done, now(), zone()) }
            .stateIn(scope, SharingStarted.WhileSubscribed(), null)

    private val mutablePage = MutableStateFlow(Page.LIST)
    val page: StateFlow<Page> = mutablePage.asStateFlow()

    private val mutableEditing = MutableStateFlow<Editing?>(null)
    val editing: StateFlow<Editing?> = mutableEditing.asStateFlow()

    private val mutableNotice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = mutableNotice.asStateFlow()
    private var noticeTimer: Job? = null
    private var savingEdit = false

    fun check(thought: Thought) = write({ dao.markDone(thought.id, now()) }) {
        log("Abgehakt: Eintrag ${thought.id}")
        show(Notice.Done(thought))
    }

    fun undo() {
        when (val last = mutableNotice.value) {
            is Notice.Done -> {
                show(null)
                write({ dao.restore(last.thought.id) }) { log("Zurückgeholt: Eintrag ${last.thought.id}") }
            }
            is Notice.Reopened -> {
                show(null)
                write({ dao.markDone(last.thought.id, last.thought.doneAt!!) }) { log("Wieder erledigt: Eintrag ${last.thought.id}") }
            }
            Notice.Failed, null -> Unit
        }
    }

    /** Versehentlich Abgehaktes aus dem Rückblick zurück in die Liste. */
    fun reopen(thought: Thought) = write({ dao.reopen(thought.id) }) {
        log("Wieder offen: Eintrag ${thought.id}")
        show(Notice.Reopened(thought))
    }

    fun show(page: Page) {
        mutablePage.value = page
    }

    /** Beginnt einen Eintrag und beendet damit den bisherigen. */
    fun start(thought: Thought) = write({ dao.start(thought.id, now()) }) { log("In Arbeit: Eintrag ${thought.id}") }

    fun stop(thought: Thought) = write({ dao.stop(thought.id) }) { log("Nicht mehr in Arbeit: Eintrag ${thought.id}") }

    fun edit(thought: Thought) {
        mutableEditing.value = Editing(thought)
    }

    fun changeEdit(text: String) {
        mutableEditing.value = mutableEditing.value?.copy(draft = text)
    }

    fun cancelEdit() {
        mutableEditing.value = null
    }

    /**
     * Bei einem Fehler bleibt der Bearbeiten-Bildschirm mit dem Text offen. Hat die Erkennung den Eintrag inzwischen
     * ergänzt oder entfernt, wird das Getippte ein eigener Eintrag.
     */
    fun saveEdit() {
        val current = mutableEditing.value ?: return
        val old = current.thought
        val new = current.draft.trim()
        if (savingEdit || new.isEmpty()) return
        if (new == old.text) return cancelEdit()
        savingEdit = true
        write({
            try {
                val changed = dao.replaceText(old.id, old.text, new)
                if (changed == 0) dao.insert(Thought(text = new, createdAt = old.createdAt))
                1
            } finally {
                savingEdit = false
            }
        }) {
            if (mutableEditing.value?.thought == old) mutableEditing.value = null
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
