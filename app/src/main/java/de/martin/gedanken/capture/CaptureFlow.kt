package de.martin.gedanken.capture

import androidx.lifecycle.ViewModel
import de.martin.gedanken.data.Thought
import de.martin.gedanken.data.ThoughtDao
import de.martin.gedanken.speech.ModelLoad
import de.martin.gedanken.speech.SpeechEvent
import de.martin.gedanken.speech.SpeechFailure
import de.martin.gedanken.speech.SpeechInput
import de.martin.gedanken.speech.Transcript
import java.time.Duration
import java.time.Instant
import kotlin.time.Duration as KotlinDuration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface CaptureState {
    data object Idle : CaptureState

    /** [micReady]: Ab jetzt geht kein Wort verloren. [slow]: Der Text lässt auf sich warten, der Erkenner lädt noch. */
    data class Listening(
        val text: String = "",
        val micReady: Boolean = false,
        val finishing: Boolean = false,
        val slow: Boolean = false,
    ) : CaptureState

    /**
     * Tippen. Jedes Problem mit der Aufnahme landet hier, damit der Gedanke trotzdem sofort aufgeschrieben werden kann.
     * Das Tippfeld liest [draft] nur beim Öffnen, eine andere [field] heißt: neu öffnen.
     */
    data class Typing(val draft: String = "", val problem: Problem? = null, val field: Int = 0) : CaptureState
    data class Saving(val text: String) : CaptureState
    data class Saved(val text: String) : CaptureState
}

enum class Problem {
    NOTHING_HEARD, MIC_DENIED, MODEL_MISSING, MODEL_LOADING, MODEL_READY, MODEL_FAILED, NO_RECOGNIZER, RECORDING_FAILED, SAVE_FAILED,
}

/**
 * Ablauf einer Aufnahme. Leitregel: Ein Gedanke darf nie verloren gehen. Sobald Text erkannt ist, führt jeder
 * Ausgang zum Speichern, auch Fehler, Stille und das Verlassen der App.
 *
 * Wer eine Aufnahme verlässt, muss nicht auf ihren Text warten: Sie steht sofort als vorläufiger Eintrag in der Liste und
 * wird im Hintergrund zu Ende erkannt. Beendet Android die App vorher, bleibt der vorläufige Eintrag stehen.
 *
 * [newSpeech] liefert für jede Aufnahme eine eigene Spracheingabe. [scope] muss die Oberfläche überleben, sonst bricht das
 * Speichern beim Verlassen ab. Nur vom Hauptthread benutzen. [log] bekommt Abläufe und Textlängen, nie den Text selbst.
 * [noText] ist der vorläufige Eintrag, solange noch kein Wort erkannt ist, [failedText] der endgültige, wenn das scheitert.
 * [rescue] bekommt Text, der sich nicht speichern ließ, während niemand hinsieht.
 */
class CaptureFlow(
    private val newSpeech: () -> SpeechInput,
    private val thoughts: ThoughtDao,
    private val scope: CoroutineScope,
    private val noText: String,
    private val failedText: String,
    private val rescue: (String) -> Unit,
    private val now: () -> Instant = Instant::now,
    private val log: (String) -> Unit = {},
) : ViewModel() {

    private val mutableState = MutableStateFlow<CaptureState>(CaptureState.Idle)
    val state: StateFlow<CaptureState> = mutableState.asStateFlow()

    /** Die Aufnahme auf dem Bildschirm. */
    private var take: Take? = null
    private var startAfterSaving = false

    /** Niemand sieht mehr [state], bis hier wieder etwas beginnt. */
    private var left = false

    /** Beginn einer gescheiterten Aufnahme, von der bisher nur die Meldung auf dem Bildschirm zeugt. */
    private var failedAt: Instant? = null
    private var fields = 0

    /** Neue Aufnahme. Ein noch offener Entwurf wird vorher gespeichert und nicht verworfen. */
    fun start() {
        when (val current = state.value) {
            is CaptureState.Listening -> if (current.finishing) letGo() else return
            is CaptureState.Saving -> {
                startAfterSaving = true
                return
            }
            is CaptureState.Typing -> if (current.draft.isNotBlank()) {
                startAfterSaving = true
                store(current.draft, now())
                return
            }
            else -> Unit
        }
        begin()
    }

    private fun begin() {
        log("Aufnahme beginnt")
        left = false
        failedAt = null
        mutableState.value = CaptureState.Listening()
        // Erst merken, dann starten: Schon der erste Schritt kann scheitern.
        Take().also { take = it }.start()
    }

    fun finish() {
        take?.stop("Fertig angetippt")
    }

    /**
     * Wechselt zum Tippen. Schon erkannten Text nimmt es mit und wartet dafür kurz auf das letzte Wort. Lädt der Erkenner
     * noch, geht es sofort los, und das Gesprochene kommt als eigener Eintrag.
     */
    fun type() {
        if (state.value is CaptureState.Saving || state.value is CaptureState.Typing) return
        val current = take
        if (current != null && current.caughtUp && current.text.isNotBlank()) return current.stopForTyping()
        letGo()
        left = false
        mutableState.value = CaptureState.Typing()
    }

    /** Zeigt Text, der sich nicht speichern ließ. Falsch, wenn der Bildschirm gerade belegt ist. */
    fun showRescued(text: String): Boolean {
        if (state.value !is CaptureState.Idle && state.value !is CaptureState.Saved) return false
        left = false
        mutableState.value = CaptureState.Typing(text, Problem.SAVE_FAILED, ++fields)
        return true
    }

    fun changeDraft(text: String) {
        val current = state.value as? CaptureState.Typing ?: return
        left = false
        mutableState.value = current.copy(draft = text)
    }

    fun saveDraft() {
        val current = state.value as? CaptureState.Typing ?: return
        if (current.draft.isNotBlank()) store(current.draft, now())
    }

    fun micDenied() {
        val current = state.value
        if (current is CaptureState.Listening || current is CaptureState.Saving) return
        mutableState.value = CaptureState.Typing((current as? CaptureState.Typing)?.draft.orEmpty(), Problem.MIC_DENIED)
    }

    fun loadModel() {
        val current = state.value as? CaptureState.Typing ?: return
        mutableState.value = current.copy(problem = Problem.MODEL_LOADING)
        newSpeech().loadModel { result ->
            val waiting = state.value as? CaptureState.Typing
            if (waiting?.problem == Problem.MODEL_LOADING) {
                mutableState.value = waiting.copy(
                    problem = when (result) {
                        ModelLoad.DONE -> Problem.MODEL_READY
                        ModelLoad.LATER -> Problem.MODEL_LOADING
                        ModelLoad.FAILED -> Problem.MODEL_FAILED
                    },
                )
            }
        }
    }

    /** Die App ist nicht mehr zu sehen: aufhören zuzuhören und sichern, was gesprochen ist. */
    fun leave() {
        startAfterSaving = false
        left = true
        when (state.value) {
            is CaptureState.Listening -> {
                // Wer schon losgesprochen hat, obwohl das Mikrofon noch nicht offen war, hält den Gedanken für gesichert.
                take?.takeIf { !it.micReady && it.age() >= MIC_LATE.inWholeMilliseconds }?.let { failedAt = it.startedAt }
                letGo()
                noteFailure()
                mutableState.value = CaptureState.Idle
            }
            is CaptureState.Typing -> {
                noteFailure()
                saveDraft()
            }
            else -> Unit
        }
    }

    /** Zurück zur Liste. Wie beim Verlassen geht nichts verloren, ein leeres Tippfeld wird einfach geschlossen. */
    fun close() {
        val current = state.value as? CaptureState.Typing ?: return leave()
        noteFailure()
        if (current.draft.isBlank()) mutableState.value = CaptureState.Idle else saveDraft()
    }

    override fun onCleared() = leave()

    /** Die Meldung verschwindet mit dem Bildschirm, womöglich ungesehen. Dann hält ein Eintrag die Aufnahme fest. */
    private fun noteFailure() {
        val at = failedAt ?: return
        failedAt = null
        if ((state.value as? CaptureState.Typing)?.draft.isNullOrBlank()) scope.launch { insertOrRescue(failedText, at) }
    }

    /** Gibt den Bildschirm frei. Das Mikrofon geht zu, das schon Gesprochene wird im Hintergrund fertig erkannt. */
    private fun letGo() {
        val old = take ?: return
        take = null
        if (!old.micReady) {
            log("Aufnahme verlassen, bevor das Mikrofon offen war")
            old.cancel()
            return
        }
        old.secure()
        old.stop("Aufnahme verlassen")
    }

    /** Eine Aufnahme mit eigenem Text und eigenen Uhren, auf dem Bildschirm oder im Hintergrund. */
    private inner class Take {
        private val speech = newSpeech()
        val startedAt = now()
        private val transcript = Transcript()
        private var timer: Job? = null
        private var finishing = false
        private var slow = false
        private var over = false
        private var forTyping = false
        private var micLost = false

        /** Vorläufiger Eintrag, sobald die Aufnahme verlassen ist. */
        private var provisional = ""
        private var secured: Deferred<Long?>? = null

        /** Ab jetzt geht kein Wort verloren. */
        var micReady = false
            private set

        /** Alles Gesprochene ist beim Erkenner. Erst ab dann heißt fehlender Text, dass niemand spricht. */
        var caughtUp = false
            private set

        val text get() = transcript.text

        fun start() {
            after(START_TIMEOUT) { conclude(Problem.RECORDING_FAILED) }
            speech.start(::onSpeech)
        }

        fun stop(reason: String) {
            if (over || finishing) return
            log("Aufhören: $reason, bisher ${text.length} Zeichen")
            finishing = true
            caughtUp = false
            show()
            waitForRecognizer()
            speech.stop()
        }

        fun stopForTyping() {
            forTyping = true
            stop("Tippen angetippt")
        }

        fun secure() {
            provisional = text.ifBlank { noText }
            secured = scope.async { insert(provisional, startedAt) }
        }

        fun cancel() {
            over = true
            timer?.cancel()
            speech.cancel()
        }

        private fun show() {
            if (take === this) mutableState.value = CaptureState.Listening(text, micReady, finishing, slow)
        }

        private fun onSpeech(event: SpeechEvent) {
            // Nachzügler einer beendeten Aufnahme zählen nicht mehr.
            if (over) return
            when (event) {
                SpeechEvent.Ready -> {
                    log("Mikrofon bereit nach ${age()} ms")
                    micReady = true
                    show()
                    if (!finishing) after(SLOW_START) {
                        slow = true
                        show()
                        waitForRecognizer()
                    }
                }
                SpeechEvent.CaughtUp -> {
                    log("Erkenner auf dem Stand nach ${age()} ms")
                    caughtUp = true
                    slow = false
                    show()
                    waitForText()
                }
                SpeechEvent.FellBehind -> {
                    caughtUp = false
                    waitForRecognizer()
                }
                SpeechEvent.MicLost -> {
                    micLost = true
                    stop("Mikrofon ausgefallen")
                }
                is SpeechEvent.Partial -> hear { transcript.partial(event.text) }
                is SpeechEvent.Segment -> hear { transcript.segment(event.text) }
                SpeechEvent.Finished -> conclude(Problem.NOTHING_HEARD)
                is SpeechEvent.Failed -> conclude(
                    when (event.failure) {
                        SpeechFailure.NOTHING_HEARD -> Problem.NOTHING_HEARD
                        SpeechFailure.MIC_DENIED -> Problem.MIC_DENIED
                        SpeechFailure.MODEL_MISSING -> Problem.MODEL_MISSING
                        SpeechFailure.NO_RECOGNIZER -> Problem.NO_RECOGNIZER
                        SpeechFailure.BUSY, SpeechFailure.OTHER -> Problem.RECORDING_FAILED
                    },
                )
            }
        }

        private fun hear(change: () -> Unit) {
            val before = text
            change()
            show()
            when {
                text == before -> Unit
                caughtUp -> waitForText()
                else -> waitForRecognizer()
            }
        }

        /** Der Erkenner lädt oder holt auf. Das Mikrofon bleibt offen, der Ton wartet im Arbeitsspeicher. */
        private fun waitForRecognizer() = after(LOAD_TIMEOUT) { conclude(Problem.RECORDING_FAILED) }

        /** Die Sitzung endet nur, wenn die App sie beendet. Deshalb hat die App eine eigene Stille-Uhr. */
        private fun waitForText() = when {
            finishing -> after(ANSWER_TIMEOUT) { conclude(Problem.RECORDING_FAILED) }
            text.isBlank() -> after(FIRST_WORD_TIMEOUT) { stop("kein Wort gehört") }
            else -> after(SILENCE) { stop("Stille-Uhr der App") }
        }

        /**
         * Einziger Ausgang einer Aufnahme: Text speichern, und nur ohne Text das Problem zeigen. NOTHING_HEARD heißt hier,
         * dass der Erkenner es selbst gesagt hat, nicht dass er nicht geantwortet hat.
         */
        private fun conclude(reason: Problem) {
            // Ohne Mikrofon ist "nichts gehört" keine Auskunft darüber, ob jemand gesprochen hat.
            val problem = if (micLost && reason == Problem.NOTHING_HEARD) Problem.RECORDING_FAILED else reason
            log("Aufnahme zu Ende, ${text.length} Zeichen, $problem")
            cancel()
            if (take !== this) {
                scope.launch { complete(nothingSaid = text.isBlank() && problem == Problem.NOTHING_HEARD) }
                return
            }
            take = null
            when {
                text.isBlank() -> {
                    // Auch ohne offenes Mikrofon: Wer gleich losspricht und das Handy weglegt, hält den Gedanken für gesichert.
                    val spoken = micReady && problem != Problem.NOTHING_HEARD
                    if (spoken || problem == Problem.RECORDING_FAILED) failedAt = startedAt
                    mutableState.value = CaptureState.Typing(problem = problem)
                }
                forTyping -> mutableState.value = CaptureState.Typing(text)
                else -> store(text, startedAt)
            }
        }

        private suspend fun complete(nothingSaid: Boolean) {
            val id = secured?.await()
            val final = text.ifBlank { failedText }
            when {
                nothingSaid -> if (id != null) attempt { thoughts.discard(id, provisional) }
                id != null && final == provisional -> Unit
                id != null && (attempt { thoughts.replaceText(id, provisional, final) } ?: 0) > 0 -> log("Text ergänzt")
                // Der vorläufige Eintrag fehlt, ist schon abgehakt oder geändert: Der Text bekommt einen eigenen.
                else -> insertOrRescue(final, startedAt)
            }
        }

        fun age() = Duration.between(startedAt, now()).toMillis()

        private fun after(time: KotlinDuration, action: () -> Unit) {
            timer?.cancel()
            timer = scope.launch {
                delay(time)
                action()
            }
        }
    }

    private fun store(text: String, createdAt: Instant) {
        failedAt = null
        mutableState.value = CaptureState.Saving(text)
        scope.launch {
            if (insert(text, createdAt) == null) {
                // Der Text bleibt sichtbar stehen und lässt sich erneut speichern.
                startAfterSaving = false
                if (left) {
                    mutableState.value = CaptureState.Idle
                    rescue(text)
                } else {
                    mutableState.value = CaptureState.Typing(text, Problem.SAVE_FAILED)
                }
            } else if (startAfterSaving) {
                // Ohne Umweg über Saved, sonst schließt sich der Aufnahme-Bildschirm der Kachel.
                startAfterSaving = false
                begin()
            } else {
                mutableState.value = CaptureState.Saved(text.trim())
            }
        }
    }

    private suspend fun insertOrRescue(text: String, createdAt: Instant) {
        if (insert(text, createdAt) == null) rescue(text)
    }

    private suspend fun insert(text: String, createdAt: Instant): Long? =
        attempt { thoughts.insert(Thought(text = text.trim(), createdAt = createdAt)) }?.also { log("Gespeichert") }

    /** Null, wenn die Datenbank nicht mitspielt. */
    private suspend fun <T : Any> attempt(change: suspend () -> T): T? = try {
        change()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("Speichern gescheitert: $e")
        null
    }

    companion object {
        /** So lange darf das Öffnen des Mikrofons dauern. */
        val START_TIMEOUT = 5.seconds

        /** Öffnet sonst nach 0,1 bis 0,3 s. Wer vorher weggeht, hat sich vertippt und nichts gesagt. */
        val MIC_LATE = 1.seconds

        /** Ein entladener Erkenner braucht gut 1 s, erst danach gibt es einen Hinweis. */
        val SLOW_START = 3.seconds

        /**
         * Nach einem Neustart des Handys lädt der Erkenner gut 20 s (docs/geraetetest.md, Runde 3). Dazu kommt ein zweiter
         * Versuch, falls er sich 40 s lang nicht meldet.
         */
        val LOAD_TIMEOUT = 90.seconds
        val FIRST_WORD_TIMEOUT = 10.seconds

        /** So lange darf eine Denkpause sein. */
        val SILENCE = 6.seconds

        /** So lange darf der Rest brauchen, wenn der ganze Ton beim Erkenner ist. Gemessen: 0,1 bis 0,9 s. */
        val ANSWER_TIMEOUT = 5.seconds
    }
}
