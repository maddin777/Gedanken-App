package de.martin.gedanken.probe

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.martin.gedanken.probe.ProbeEventType.ABORTED
import de.martin.gedanken.probe.ProbeEventType.END
import de.martin.gedanken.probe.ProbeEventType.ERROR
import de.martin.gedanken.probe.ProbeEventType.FINISH_TAPPED
import de.martin.gedanken.probe.ProbeEventType.MISSPOKEN
import de.martin.gedanken.probe.ProbeEventType.NO_ANSWER
import de.martin.gedanken.probe.ProbeEventType.PARTIAL
import de.martin.gedanken.probe.ProbeEventType.READY
import de.martin.gedanken.probe.ProbeEventType.RESULT
import de.martin.gedanken.probe.ProbeEventType.SEGMENT
import de.martin.gedanken.probe.ProbeEventType.SEGMENTS_DONE
import de.martin.gedanken.probe.ProbeEventType.SPEECH_BEGIN
import de.martin.gedanken.probe.ProbeEventType.SPEECH_END
import de.martin.gedanken.probe.ProbeEventType.START

enum class ModelState { CHECKING, READY, MISSING, DOWNLOADING, PROBLEM }

/** Steuert die Sprachprobe mit dem Erkenner auf dem Gerät. Nur vom Hauptthread aus benutzen. */
class ProbeController(private val context: Context, private val log: ProbeLog) {

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var attempt = 0L
    private var startedAt = 0L

    var events by mutableStateOf(log.read())
        private set
    var model by mutableStateOf(ModelState.CHECKING)
        private set
    var modelDetail by mutableStateOf("")
        private set
    var listening by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var finishing by mutableStateOf(false)
        private set

    val airplaneMode: Boolean
        get() = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

    // --- Sprachmodell ---

    /** Einzige Stelle, die den Erkenner anlegt. Ohne Erkenner steht der Grund auf dem Bildschirm, kein Absturz. */
    private fun createRecognizer(): SpeechRecognizer? = try {
        SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
    } catch (e: UnsupportedOperationException) {
        Log.e(TAG, "Kein Erkenner auf dem Gerät", e)
        model = ModelState.PROBLEM
        modelDetail = "Android meldet: keine Spracherkennung auf dem Gerät verfügbar (${e.message})."
        null
    }

    fun checkModel() {
        val checker = createRecognizer() ?: return
        checker.checkRecognitionSupport(intent(), context.mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) {
                checker.destroy()
                Log.i(TAG, "Erkenner da. $support")
                modelDetail = ""
                model = when (LANGUAGE) {
                    in support.installedOnDeviceLanguages -> ModelState.READY
                    in support.pendingOnDeviceLanguages -> ModelState.DOWNLOADING
                    in support.supportedOnDeviceLanguages -> ModelState.MISSING
                    else -> {
                        modelDetail = "$LANGUAGE fehlt. Gemeldet: ${support.supportedOnDeviceLanguages}"
                        ModelState.PROBLEM
                    }
                }
            }

            override fun onError(error: Int) {
                checker.destroy()
                Log.e(TAG, "Modellprüfung: ${errorName(error)}")
                model = ModelState.PROBLEM
                modelDetail = "Prüfung fehlgeschlagen: ${errorName(error)}"
            }
        })
    }

    fun downloadModel() {
        val loader = createRecognizer() ?: return
        model = ModelState.DOWNLOADING
        modelDetail = ""
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            loader.triggerModelDownload(intent())
            return
        }
        loader.triggerModelDownload(intent(), context.mainExecutor, object : ModelDownloadListener {
            override fun onProgress(completedPercent: Int) {
                modelDetail = "$completedPercent %"
            }

            override fun onSuccess() {
                loader.destroy()
                checkModel()
            }

            override fun onScheduled() {
                loader.destroy()
                modelDetail = "Android lädt das Modell später im Hintergrund. Danach auf \"Neu prüfen\" tippen."
            }

            override fun onError(error: Int) {
                loader.destroy()
                model = ModelState.PROBLEM
                modelDetail = "Laden fehlgeschlagen: ${errorName(error)}"
            }
        })
    }

    // --- Aufnahme ---

    fun start(sentence: ProbeSentence) {
        if (listening) return
        // Ab hier zählt die Zeit bis zum bereiten Mikrofon, das Anlegen des Erkenners gehört dazu.
        startedAt = SystemClock.elapsedRealtime()
        val created = createRecognizer() ?: return
        attempt = System.currentTimeMillis()
        currentSentence = sentence.number
        listening = true
        ready = false
        finishing = false
        record(START, "flugmodus=$airplaneMode wlan=${wifiOn()} android=${Build.VERSION.RELEASE}")
        recognizer = created.apply {
            setRecognitionListener(Listener(attempt))
            startListening(intent())
        }
    }

    fun finish() {
        if (!listening || finishing) return
        finishing = true
        record(FINISH_TAPPED)
        recognizer?.stopListening()
        val waitingFor = attempt
        main.postDelayed({
            if (listening && attempt == waitingFor) {
                record(NO_ANSWER)
                end()
            }
        }, ANSWER_TIMEOUT_MS)
    }

    /** App verlassen: Der Versuch zählt nicht, das bisher Erkannte steht trotzdem im Protokoll. */
    fun abort() {
        if (!listening) return
        record(ABORTED)
        release()
    }

    fun markMisspoken(result: ProbeResult) {
        val event = ProbeEvent(result.attempt, result.sentence, 0, MISSPOKEN)
        log.append(event)
        events = events + event
    }

    private var currentSentence = 0

    private fun end() {
        record(END)
        release()
    }

    private fun release() {
        listening = false
        ready = false
        finishing = false
        recognizer?.destroy()
        recognizer = null
    }

    private fun record(type: ProbeEventType, text: String = "") {
        val event = ProbeEvent(attempt, currentSentence, SystemClock.elapsedRealtime() - startedAt, type, text)
        log.append(event)
        events = events + event
    }

    private fun wifiOn(): String = try {
        @Suppress("DEPRECATION")
        (Settings.Global.getInt(context.contentResolver, Settings.Global.WIFI_ON) != 0).toString()
    } catch (e: Settings.SettingNotFoundException) {
        "unbekannt"
    } catch (e: SecurityException) {
        "unbekannt"
    }

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
        // Weiterhören über Sprechpausen hinweg: Die Sitzung endet erst nach so viel Stille oder bei "Fertig".
        .putExtra(
            RecognizerIntent.EXTRA_SEGMENTED_SESSION,
            RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
        )
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)

    /** Nachzügler eines alten Versuchs dürfen nicht im neuen landen, daher der Abgleich mit [owner]. */
    private inner class Listener(private val owner: Long) : RecognitionListener {
        private var lastPartial = ""

        private fun ifCurrent(block: () -> Unit) {
            if (listening && attempt == owner) block()
        }

        override fun onReadyForSpeech(params: Bundle?) = ifCurrent {
            ready = true
            record(READY)
        }

        override fun onBeginningOfSpeech() = ifCurrent { record(SPEECH_BEGIN) }
        override fun onEndOfSpeech() = ifCurrent { record(SPEECH_END) }

        override fun onPartialResults(partialResults: Bundle?) = ifCurrent {
            val text = partialResults.bestText()
            if (text != lastPartial) {
                lastPartial = text
                record(PARTIAL, text)
            }
        }

        override fun onSegmentResults(segmentResults: Bundle) = ifCurrent { record(SEGMENT, segmentResults.bestText()) }

        override fun onEndOfSegmentedSession() = ifCurrent {
            record(SEGMENTS_DONE)
            end()
        }

        override fun onResults(results: Bundle?) = ifCurrent {
            record(RESULT, results.bestText())
            end()
        }

        override fun onError(error: Int) = ifCurrent {
            record(ERROR, errorName(error))
            end()
        }

        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun Bundle?.bestText(): String =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    private companion object {
        const val TAG = "Sprachprobe"
        const val LANGUAGE = "de-DE"
        const val SILENCE_MS = 5_000
        const val ANSWER_TIMEOUT_MS = 5_000L
    }
}

fun errorName(code: Int): String = when (code) {
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "NETWORK_TIMEOUT"
    SpeechRecognizer.ERROR_NETWORK -> "NETWORK"
    SpeechRecognizer.ERROR_AUDIO -> "AUDIO"
    SpeechRecognizer.ERROR_SERVER -> "SERVER"
    SpeechRecognizer.ERROR_CLIENT -> "CLIENT"
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "SPEECH_TIMEOUT"
    SpeechRecognizer.ERROR_NO_MATCH -> "NO_MATCH"
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "RECOGNIZER_BUSY"
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "INSUFFICIENT_PERMISSIONS"
    SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "TOO_MANY_REQUESTS"
    SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "SERVER_DISCONNECTED"
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "LANGUAGE_NOT_SUPPORTED"
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "LANGUAGE_UNAVAILABLE"
    SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> "CANNOT_CHECK_SUPPORT"
    else -> "UNBEKANNT"
} + " ($code)"
