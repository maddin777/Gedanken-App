package de.martin.gedanken.capture

import androidx.lifecycle.ViewModel
import de.martin.gedanken.data.Thought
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
import kotlinx.coroutines.Job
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

    /** Tippen. Jedes Problem mit der Aufnahme landet hier, damit der Gedanke trotzdem sofort aufgeschrieben werden kann. */
    data class Typing(val draft: String = "", val problem: Problem? = null) : CaptureState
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
 * Wer eine Aufnahme verlässt, muss nicht auf ihren Text warten: Sie wird im Hintergrund zu Ende erkannt und gespeichert.
 *
 * [newSpeech] liefert für jede Aufnahme eine eigene Spracheingabe. [scope] muss die Oberfläche überleben, sonst bricht das
 * Speichern beim Verlassen ab. Nur vom Hauptthread benutzen. [log] bekommt Abläufe und Textlängen, nie den Text selbst.
 * [lostText] steht als Eintrag da, wenn eine verlassene Aufnahme nicht erkannt werden konnte.
 */
class CaptureFlow(
    private val newSpeech: () -> SpeechInput,
    private val save: suspend (Thought) -> Unit,
    private val scope: CoroutineScope,
    private val lostText: String,
    private val now: () -> Instant = Instant::now,
    private val log: (String) -> Unit = {},
) : ViewModel() {

    private val mutableState = MutableStateFlow<CaptureState>(CaptureState.Idle)
    val state: StateFlow<CaptureState> = mutableState.asStateFlow()

    private val mutableUnfinished = MutableStateFlow(0)

    /** So viele verlassene Aufnahmen werden noch erkannt oder gespeichert. */
    val unfinished: StateFlow<Int> = mutableUnfinished.asStateFlow()

    /** Die Aufnahme auf dem Bildschirm. */
    private var take: Take? = null
    private var startAfterSaving = false

    /** Text aus dem Hintergrund, der sich nicht speichern ließ. Er wird gezeigt, sobald der Bildschirm frei ist. */
    private var rescued = ""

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
        mutableState.value = CaptureState.Listening()
        // Erst merken, dann starten: Schon der erste Schritt kann scheitern.
        Take().also { take = it }.start()
    }

    fun finish() {
        take?.stop("Fertig angetippt")
    }

    /** Wechselt zum Tippen und nimmt mit, was schon erkannt ist. Fehlt noch etwas, kommt es als eigener Eintrag nach. */
    fun type() {
        if (state.value is CaptureState.Saving || state.value is CaptureState.Typing) return
        val current = take
        val draft = if (current?.caughtUp == true) {
            take = null
            current.cancel()
            current.text
        } else {
            letGo()
            ""
        }
        mutableState.value = CaptureState.Typing(draft)
    }

    fun changeDraft(text: String) {
        val current = state.value as? CaptureState.Typing ?: return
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
        when (state.value) {
            is CaptureState.Listening -> {
                letGo()
                mutableState.value = settled(CaptureState.Idle)
            }
            is CaptureState.Typing -> saveDraft()
            else -> Unit
        }
    }

    /** Zurück zur Liste. Wie beim Verlassen geht nichts verloren, ein leeres Tippfeld wird einfach geschlossen. */
    fun close() {
        leave()
        if ((state.value as? CaptureState.Typing)?.draft?.isBlank() == true) mutableState.value = settled(CaptureState.Idle)
    }

    override fun onCleared() = leave()

    /** Gibt den Bildschirm frei. Das Mikrofon geht zu, das schon Gesprochene wird im Hintergrund fertig erkannt. */
    private fun letGo() {
        val old = take ?: return
        take = null
        if (!old.micReady) {
            log("Aufnahme verlassen, bevor das Mikrofon offen war")
            old.cancel()
            return
        }
        mutableUnfinished.value++
        old.stop("Aufnahme verlassen")
    }

    /** Eine Aufnahme mit eigenem Text und eigenen Uhren, auf dem Bildschirm oder im Hintergrund. */
    private inner class Take {
        private val speech = newSpeech()
        private val startedAt = now()
        private val transcript = Transcript()
        private var timer: Job? = null
        private var finishing = false
        private var slow = false
        private var over = false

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
            finishing -> after(ANSWER_TIMEOUT) { conclude(Problem.NOTHING_HEARD) }
            text.isBlank() -> after(FIRST_WORD_TIMEOUT) { stop("kein Wort gehört") }
            else -> after(SILENCE) { stop("Stille-Uhr der App") }
        }

        /** Einziger Ausgang einer Aufnahme: Text speichern, und nur ohne Text das Problem zeigen. */
        private fun conclude(problem: Problem) {
            log("Aufnahme zu Ende, ${text.length} Zeichen" + if (text.isBlank()) ", $problem" else "")
            cancel()
            if (take === this) {
                take = null
                if (text.isNotBlank()) store(text, startedAt) else mutableState.value = CaptureState.Typing(problem = problem)
            } else {
                storeUnseen(if (text.isBlank() && problem == Problem.RECORDING_FAILED) lostText else text, startedAt)
            }
        }

        private fun age() = Duration.between(startedAt, now()).toMillis()

        private fun after(time: KotlinDuration, action: () -> Unit) {
            timer?.cancel()
            timer = scope.launch {
                delay(time)
                action()
            }
        }
    }

    private fun store(text: String, createdAt: Instant) {
        mutableState.value = CaptureState.Saving(text)
        scope.launch {
            if (!saved(text, createdAt)) {
                // Der Text bleibt sichtbar stehen und lässt sich erneut speichern.
                startAfterSaving = false
                mutableState.value = CaptureState.Typing(text, Problem.SAVE_FAILED)
            } else if (startAfterSaving) {
                // Ohne Umweg über Saved, sonst schließt sich der Aufnahme-Bildschirm der Kachel.
                startAfterSaving = false
                begin()
            } else {
                mutableState.value = settled(CaptureState.Saved(text.trim()))
            }
        }
    }

    private fun storeUnseen(text: String, createdAt: Instant) {
        scope.launch {
            if (text.isNotBlank() && !saved(text, createdAt)) {
                rescued = listOf(rescued, text).filter { it.isNotEmpty() }.joinToString("\n")
                val current = state.value
                if (current is CaptureState.Idle || current is CaptureState.Saved) mutableState.value = settled(current)
            }
            mutableUnfinished.value--
        }
    }

    private suspend fun saved(text: String, createdAt: Instant): Boolean {
        try {
            save(Thought(text = text.trim(), createdAt = createdAt))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Speichern gescheitert: ${e.javaClass.simpleName}")
            return false
        }
        log("Gespeichert")
        return true
    }

    /** Der nächste Ruhezustand, außer es wartet noch geretteter Text. */
    private fun settled(next: CaptureState): CaptureState {
        if (rescued.isEmpty()) return next
        return CaptureState.Typing(rescued, Problem.SAVE_FAILED).also { rescued = "" }
    }

    companion object {
        /** So lange darf das Öffnen des Mikrofons dauern. */
        val START_TIMEOUT = 5.seconds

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
        val ANSWER_TIMEOUT = 3.seconds
    }
}
