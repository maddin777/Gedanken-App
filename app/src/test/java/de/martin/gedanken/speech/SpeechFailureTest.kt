package de.martin.gedanken.speech

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechFailureTest {

    @Test
    fun `Fehlercodes von Android führen zur passenden Meldung`() {
        val expected = mapOf(
            SpeechRecognizer.ERROR_NO_MATCH to SpeechFailure.NOTHING_HEARD,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT to SpeechFailure.NOTHING_HEARD,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS to SpeechFailure.MIC_DENIED,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE to SpeechFailure.MODEL_MISSING,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED to SpeechFailure.MODEL_MISSING,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY to SpeechFailure.BUSY,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED to SpeechFailure.BUSY,
            999 to SpeechFailure.OTHER,
        )
        assertEquals(expected, expected.mapValues { speechFailure(it.key) })
    }
}
