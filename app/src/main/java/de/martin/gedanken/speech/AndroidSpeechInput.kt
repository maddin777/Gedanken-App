package de.martin.gedanken.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Erkennung auf dem Gerät, geprüft in docs/sprachprobe.md. Ins Android-Protokoll kommen nur Abläufe und
 * Fehlercodes, nie der gesprochene Text.
 */
class AndroidSpeechInput(private val context: Context) : SpeechInput {

    private var recognizer: SpeechRecognizer? = null

    override fun start(onEvent: (SpeechEvent) -> Unit) {
        cancel()
        val created = createRecognizer()
        if (created == null) {
            onEvent(SpeechEvent.Failed(SpeechFailure.NO_RECOGNIZER))
            return
        }
        recognizer = created
        created.setRecognitionListener(Listener(onEvent))
        created.startListening(recognizeIntent())
    }

    override fun stop() {
        recognizer?.stopListening()
    }

    override fun cancel() {
        recognizer?.destroy()
        recognizer = null
    }

    override fun loadModel(onResult: (ModelLoad) -> Unit) {
        val loader = createRecognizer() ?: return onResult(ModelLoad.FAILED)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 13 meldet nicht zurück, wann das Modell da ist.
            loader.triggerModelDownload(recognizeIntent())
            return onResult(ModelLoad.LATER)
        }
        fun done(result: ModelLoad) {
            loader.destroy()
            onResult(result)
        }
        loader.triggerModelDownload(recognizeIntent(), context.mainExecutor, object : ModelDownloadListener {
            override fun onProgress(completedPercent: Int) = Unit
            override fun onSuccess() = done(ModelLoad.DONE)
            override fun onScheduled() = done(ModelLoad.LATER)
            override fun onError(error: Int) {
                Log.w(TAG, "Sprachmodell laden: Fehler $error")
                done(ModelLoad.FAILED)
            }
        })
    }

    private fun createRecognizer(): SpeechRecognizer? = try {
        SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
    } catch (e: UnsupportedOperationException) {
        Log.e(TAG, "Kein Erkenner auf dem Gerät", e)
        null
    }

    private fun recognizeIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
        // Über Sprechpausen hinweg weiterhören: Die Sitzung endet erst nach so viel Stille.
        .putExtra(
            RecognizerIntent.EXTRA_SEGMENTED_SESSION,
            RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
        )
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 5_000)

    private class Listener(private val onEvent: (SpeechEvent) -> Unit) : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = onEvent(SpeechEvent.Ready)
        override fun onPartialResults(partialResults: Bundle?) = onEvent(SpeechEvent.Partial(partialResults.bestText()))
        override fun onSegmentResults(segmentResults: Bundle) = onEvent(SpeechEvent.Segment(segmentResults.bestText()))

        override fun onEndOfSegmentedSession() {
            Log.i(TAG, "Erkenner hat die Sitzung abgeschlossen")
            onEvent(SpeechEvent.Finished)
        }

        /** Kommt statt der Teile, wenn ein Erkenner die Sitzung in Teilen nicht beherrscht. */
        override fun onResults(results: Bundle?) {
            Log.i(TAG, "Erkenner hat ein Gesamtergebnis geliefert")
            onEvent(SpeechEvent.Segment(results.bestText()))
            onEvent(SpeechEvent.Finished)
        }

        override fun onError(error: Int) {
            Log.w(TAG, "Erkenner meldet Fehler $error")
            onEvent(SpeechEvent.Failed(speechFailure(error)))
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onEndOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        private fun Bundle?.bestText(): String =
            this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
    }

    private companion object {
        const val TAG = "Gedanken"
    }
}

fun speechFailure(code: Int): SpeechFailure = when (code) {
    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechFailure.NOTHING_HEARD
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechFailure.MIC_DENIED
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> SpeechFailure.MODEL_MISSING
    // Beides kam am Pixel vor, wenn eine Aufnahme eine andere ablöst (docs/geraetetest.md).
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> SpeechFailure.BUSY
    else -> SpeechFailure.OTHER
}
