package de.martin.gedanken.speech

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.IOException

/**
 * Erkennung auf dem Gerät, geprüft in docs/sprachprobe.md. Ins Android-Protokoll kommen nur Abläufe und
 * Fehlercodes, nie der gesprochene Text.
 */
class AndroidRecognizer(private val context: Context) : Recognizer {

    private var recognizer: SpeechRecognizer? = null
    private var readEnd: ParcelFileDescriptor? = null

    override fun start(onLevel: () -> Unit, onEvent: (SpeechEvent) -> Unit): AudioSink? {
        destroy()
        val created = createRecognizer() ?: return null
        recognizer = created
        val (read, write) = ParcelFileDescriptor.createPipe()
        readEnd = read
        val sink = PipeSink(write)
        created.setRecognitionListener(Listener(onReady = ::closeReadEnd, onLevel, onEvent))
        created.startListening(recognizeIntent().withAudioFrom(read))
        return sink
    }

    override fun destroy() {
        recognizer?.destroy()
        recognizer = null
        closeReadEnd()
    }

    /** Erst wenn der Dienst seine Kopie hat. Bliebe diese hier offen, fiele nicht auf, dass er nicht mehr liest. */
    private fun closeReadEnd() {
        readEnd?.close()
        readEnd = null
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

    /** Die Sitzung läuft über Sprechpausen hinweg und endet genau dann, wenn die App den Strom schließt. */
    private fun Intent.withAudioFrom(read: ParcelFileDescriptor) = this
        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, PhoneMicrophone.SAMPLE_RATE)
        .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)

    /** Schreibt, ohne je zu warten: Ein ladender Erkenner liest lange nicht. */
    private class PipeSink(private val write: ParcelFileDescriptor) : AudioSink {
        init {
            try {
                Os.fcntlInt(write.fileDescriptor, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)
            } catch (e: ErrnoException) {
                write.close()
                throw IOException(e)
            }
        }

        override fun write(bytes: ByteArray, offset: Int, count: Int): Int = try {
            Os.write(write.fileDescriptor, bytes, offset, count)
        } catch (e: ErrnoException) {
            if (e.errno == OsConstants.EAGAIN) 0 else -e.errno
        }

        override fun close() = write.close()
    }

    private class Listener(
        private val onReady: () -> Unit,
        private val onLevel: () -> Unit,
        private val onEvent: (SpeechEvent) -> Unit,
    ) : RecognitionListener {
        /** Heißt nur, dass der Dienst den Auftrag hat. Er meldet sich bereit, während er noch lädt. */
        override fun onReadyForSpeech(params: Bundle?) = onReady()
        override fun onRmsChanged(rmsdB: Float) = onLevel()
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
