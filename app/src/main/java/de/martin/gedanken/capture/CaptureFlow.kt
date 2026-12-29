package de.martin.gedanken.capture

import androidx.lifecycle.ViewModel
import de.martin.gedanken.data.Thought
import de.martin.gedanken.speech.ModelLoad
import de.martin.gedanken.speech.SpeechEvent
import de.martin.gedanken.speech.SpeechFailure
import de.martin.gedanken.speech.SpeechInput
import de.martin.gedanken.speech.Transcript
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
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

    /** [slow]: Der Erkenner lädt ungewöhnlich lange, etwa nach einem Neustart des Handys. */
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
 * [scope] muss die Oberfläche überleben, sonst bricht das Speichern beim Verlassen ab. Nur vom Hauptthread benutzen.
 * [log] bekommt Abläufe und Textlängen, nie den Text selbst.
 */
class CaptureFlow(
    private val speech: SpeechInput,
    private val save: suspend (Thought) -> Unit,
    private val scope: CoroutineScope,
    private val now: () -> Instant = Instant::now,
    private val log: (String) -> Unit = {},
) : ViewModel() {

    private val mutableState = MutableStateFlow<CaptureState>(CaptureState.Idle)
    val state: StateFlow<CaptureState> = mutableState.asStateFlow()

    private var session = 0
    private var startedAt = Instant.EPOCH
    private var transcript = Transcript()
    private var timer: Job? = null
    private var startAfterSaving = false
    private var busyRetries = 0

    /** Neue Aufnahme. Ein noch offener Entwurf wird vorher gespeichert und nicht verworfen. */
    fun start() {
        when (val current = state.value) {
            is CaptureState.Listening -> return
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
        startedAt = now()
        transcript = Transcript()
        busyRetries = 0
        mutableState.value = CaptureState.Listening()
        listen()
    }

    private fun listen() {
        val own = ++session
        after(SLOW_START) {
            (state.value as? CaptureState.Listening)?.let { mutableState.value = it.copy(slow = true) }
            after(START_TIMEOUT - SLOW_START) { conclude(Problem.RECORDING_FAILED) }
        }
        // Nachzügler einer alten Aufnahme dürfen nicht in der neuen landen.
        speech.start { event -> if (session == own) onSpeech(event) }
    }

    fun finish() = stopListening("Fertig angetippt")

    private fun stopListening(reason: String) {
        val current = state.value as? CaptureState.Listening ?: return
        if (current.finishing) return
        log("Aufhören: $reason, bisher ${current.text.length} Zeichen")
        mutableState.value = current.copy(finishing = true)
        after(ANSWER_TIMEOUT) { conclude(Problem.NOTHING_HEARD) }
        speech.stop()
    }

    /** Wechselt zum Tippen und nimmt mit, was schon erkannt ist. */
    fun type() {
        if (state.value is CaptureState.Saving || state.value is CaptureState.Typing) return
        val draft = if (state.value is CaptureState.Listening) transcript.text else ""
        endSession()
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
        speech.loadModel { result ->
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

    /** Die App ist nicht mehr zu sehen: aufhören zuzuhören und sichern, was da ist. */
    fun leave() {
        startAfterSaving = false
        when (state.value) {
            is CaptureState.Listening -> {
                log("App verlassen während der Aufnahme")
                conclude(problem = null)
            }
            is CaptureState.Typing -> saveDraft()
            else -> Unit
        }
    }

    /** Zurück zur Liste. Wie beim Verlassen geht nichts verloren, ein leeres Tippfeld wird einfach geschlossen. */
    fun close() {
        leave()
        if ((state.value as? CaptureState.Typing)?.draft?.isBlank() == true) mutableState.value = CaptureState.Idle
    }

    override fun onCleared() = leave()

    private fun onSpeech(event: SpeechEvent) {
        val current = state.value as? CaptureState.Listening ?: return
        when (event) {
            SpeechEvent.Ready -> {
                log("Mikrofon bereit nach ${java.time.Duration.between(startedAt, now()).toMillis()} ms")
                mutableState.value = current.copy(micReady = true, slow = false)
                if (!current.finishing) after(FIRST_WORD_TIMEOUT) { stopListening("kein Wort gehört") }
            }
            is SpeechEvent.Partial -> {
                transcript.partial(event.text)
                mutableState.value = current.copy(text = transcript.text)
                // Eigene Stille-Uhr: Erkenner dürfen die eingestellte Pausenlänge ignorieren.
                if (!current.finishing && transcript.text != current.text) after(SILENCE) { stopListening("Stille-Uhr der App") }
            }
            is SpeechEvent.Segment -> {
                transcript.segment(event.text)
                mutableState.value = current.copy(text = transcript.text)
            }
            SpeechEvent.Finished -> conclude(Problem.NOTHING_HEARD)
            is SpeechEvent.Failed -> if (mayRetry(event.failure, current)) {
                busyRetries++
                log("Erkenner noch belegt, Versuch $busyRetries")
                mutableState.value = current.copy(micReady = false)
                after(BUSY_PAUSE) { listen() }
            } else conclude(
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

    /**
     * Der Erkenner braucht einen Moment, bis er nach einer abgebrochenen Aufnahme wieder frei ist (Gerätetest,
     * 29.12.2026). Solange noch nichts erkannt ist, gleich noch einmal.
     */
    private fun mayRetry(failure: SpeechFailure, current: CaptureState.Listening) =
        failure == SpeechFailure.BUSY && busyRetries < BUSY_RETRIES && transcript.text.isBlank() && !current.finishing

    /** Einziger Ausgang einer Aufnahme: Text speichern, und nur ohne Text das Problem zeigen. */
    private fun conclude(problem: Problem?) {
        val text = transcript.text
        log("Aufnahme zu Ende, ${text.length} Zeichen" + if (text.isBlank()) ", $problem" else "")
        endSession()
        when {
            text.isNotBlank() -> store(text, startedAt)
            problem != null -> mutableState.value = CaptureState.Typing(problem = problem)
            else -> mutableState.value = CaptureState.Idle
        }
    }

    private fun endSession() {
        session++
        timer?.cancel()
        speech.cancel()
    }

    private fun store(text: String, createdAt: Instant) {
        mutableState.value = CaptureState.Saving(text)
        scope.launch {
            try {
                save(Thought(text = text.trim(), createdAt = createdAt))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Der Text bleibt sichtbar stehen und lässt sich erneut speichern.
                startAfterSaving = false
                mutableState.value = CaptureState.Typing(text, Problem.SAVE_FAILED)
                return@launch
            }
            log("Gespeichert")
            if (startAfterSaving) {
                // Ohne Umweg über Saved, sonst schließt sich der Aufnahme-Bildschirm der Kachel.
                startAfterSaving = false
                begin()
            } else {
                mutableState.value = CaptureState.Saved(text.trim())
            }
        }
    }

    private fun after(time: Duration, action: () -> Unit) {
        timer?.cancel()
        timer = scope.launch {
            delay(time)
            action()
        }
    }

    companion object {
        /**
         * So lange darf der Start dauern. Normal sind 0,25 s, nach einem Neustart des Handys lädt das Sprachmodell aber
         * gut 13 s. Wer vorher abbricht, lässt es wieder von vorn anfangen.
         */
        val START_TIMEOUT = 40.seconds
        val SLOW_START = 2.seconds
        val FIRST_WORD_TIMEOUT = 10.seconds

        /** Etwas mehr als die 5 s des Erkenners, damit er normalerweise selbst abschließt. */
        val SILENCE = 6.seconds
        val ANSWER_TIMEOUT = 3.seconds

        /** Zusammen gut 3 s, danach steht die Meldung da. */
        val BUSY_PAUSE = 200.milliseconds
        const val BUSY_RETRIES = 15
    }
}
