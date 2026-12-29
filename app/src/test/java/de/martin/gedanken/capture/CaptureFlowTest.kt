package de.martin.gedanken.capture

import de.martin.gedanken.capture.CaptureState.Idle
import de.martin.gedanken.capture.CaptureState.Listening
import de.martin.gedanken.capture.CaptureState.Saved
import de.martin.gedanken.capture.CaptureState.Typing
import de.martin.gedanken.data.Thought
import de.martin.gedanken.speech.FakeSpeech
import de.martin.gedanken.speech.ModelLoad
import de.martin.gedanken.speech.SpeechEvent.Failed
import de.martin.gedanken.speech.SpeechEvent.Finished
import de.martin.gedanken.speech.SpeechEvent.Partial
import de.martin.gedanken.speech.SpeechEvent.Ready
import de.martin.gedanken.speech.SpeechEvent.Segment
import de.martin.gedanken.speech.SpeechFailure
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CaptureFlowTest {

    private val speech = FakeSpeech()
    private val saved = mutableListOf<Thought>()
    private val logged = mutableListOf<String>()
    private var saveError: Exception? = null
    private var time = Instant.parse("2026-12-29T22:59:58Z")

    private fun TestScope.flow() = CaptureFlow(
        speech = speech,
        save = { thought ->
            saveError?.let { throw it }
            saved += thought
        },
        scope = this,
        now = { time },
        log = { logged += it },
    )

    private fun texts() = saved.map { it.text }

    /** Lässt anstehende Arbeit laufen, ohne die Uhr zu stellen. */
    private fun TestScope.settle(flow: CaptureFlow): CaptureState {
        runCurrent()
        return flow.state.value
    }

    // --- Erfolg ---

    @Test
    fun `gesprochen, live mitgelesen und ohne weiteren Tipp gespeichert`() = runTest {
        val flow = flow()
        flow.start()
        assertEquals(Listening(), flow.state.value)
        speech.emit(Ready)
        speech.emit(Partial("Milch"))
        assertEquals(Listening("Milch", micReady = true), flow.state.value)
        speech.emit(Segment("Milch kaufen."))
        speech.emit(Finished)

        assertEquals(Saved("Milch kaufen."), settle(flow))
        assertEquals(listOf("Milch kaufen."), texts())
        assertFalse(speech.active)
        assertFalse("Der Text darf nicht ins Protokoll: $logged", logged.any { "Milch" in it })
    }

    @Test
    fun `Teile vor und nach einer Pause ergeben einen Eintrag`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Segment("Ich wollte Mama anrufen."))
        speech.emit(Partial(" Und sie"))
        speech.emit(Segment(" Und sie fragen."))
        flow.finish()
        speech.emit(Finished)
        settle(flow)

        assertEquals(listOf("Ich wollte Mama anrufen. Und sie fragen."), texts())
    }

    @Test
    fun `es zählt der Beginn der Aufnahme, auch über Mitternacht`() = runTest {
        val flow = flow()
        val begin = time
        flow.start()
        speech.emit(Ready)
        time = time.plusSeconds(10)
        speech.emit(Segment("spät"))
        speech.emit(Finished)
        settle(flow)

        assertEquals(begin, saved.single().createdAt)
    }

    // --- Abbruch nach Teiltext ---

    @Test
    fun `bricht die Aufnahme nach Teiltext ab, ist der Text gespeichert`() = runTest {
        SpeechFailure.entries.forEach { failure ->
            saved.clear()
            val flow = flow()
            flow.start()
            speech.emit(Ready)
            speech.emit(Segment("Erster Teil."))
            speech.emit(Partial("und der halbe zw"))
            speech.emit(Failed(failure))

            assertEquals("$failure", Saved("Erster Teil. und der halbe zw"), settle(flow))
            assertEquals("$failure", listOf("Erster Teil. und der halbe zw"), texts())
        }
    }

    @Test
    fun `leerer Abschluss löscht den Zwischenstand nicht`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("Pflanzen gießen"))
        speech.emit(Segment(""))
        speech.emit(Finished)
        settle(flow)

        assertEquals(listOf("Pflanzen gießen"), texts())
    }

    @Test
    fun `antwortet der Erkenner nach Fertig nicht, wird der Zwischenstand gespeichert`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("Paket abholen"))
        flow.finish()
        assertEquals(1, speech.stops)
        advanceTimeBy(CaptureFlow.ANSWER_TIMEOUT + 1.milliseconds)
        settle(flow)

        assertEquals(listOf("Paket abholen"), texts())
    }

    // --- Stille ---

    @Test
    fun `drei Sekunden Pause beenden nichts, längere Stille beendet und speichert`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("Unterlagen"))
        advanceTimeBy(3_000)
        speech.emit(Partial("Unterlagen und Schlüssel"))
        advanceTimeBy(CaptureFlow.SILENCE - 1.milliseconds)
        runCurrent()
        assertEquals(0, speech.stops)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, speech.stops)
        speech.emit(Segment("Unterlagen und Schlüssel."))
        speech.emit(Finished)
        settle(flow)
        assertEquals(listOf("Unterlagen und Schlüssel."), texts())
    }

    /** Am Pixel gemessen: Nach einem Neustart lädt der Erkenner 13 s, vorher gab die App nach 5 s auf. */
    @Test
    fun `lädt der Erkenner nach einem Neustart lange, wartet die App und sagt es`() = runTest {
        val flow = flow()
        flow.start()
        advanceTimeBy(CaptureFlow.SLOW_START + 1.milliseconds)
        assertEquals(Listening(slow = true), flow.state.value)
        advanceTimeBy(18.seconds)
        assertEquals("nicht neu gestartet", 1, speech.starts)
        assertTrue(speech.active)

        speech.emit(Ready)
        assertEquals(Listening(micReady = true), flow.state.value)
        speech.emit(Partial("Nach dem Neustart"))
        speech.emit(Finished)
        assertEquals(Saved("Nach dem Neustart"), settle(flow))
    }

    @Test
    fun `bricht der Dienst direkt nach dem Öffnen des Mikrofons ab, geht es trotzdem weiter`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Failed(SpeechFailure.BUSY))
        assertEquals(Listening(), settle(flow))
        advanceTimeBy(CaptureFlow.BUSY_PAUSE + 1.milliseconds)
        assertEquals(2, speech.starts)
        flow.leave()
    }

    /** So am Pixel gesehen, als die Kachel eine laufende Aufnahme der App ablöste. */
    @Test
    fun `ist der Erkenner noch belegt, versucht es die App gleich noch einmal`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Failed(SpeechFailure.BUSY))
        assertEquals(Listening(), settle(flow))
        advanceTimeBy(CaptureFlow.BUSY_PAUSE + 1.milliseconds)
        assertEquals(2, speech.starts)

        speech.emit(Ready)
        speech.emit(Partial("Doch noch"))
        speech.emit(Finished)
        assertEquals(Saved("Doch noch"), settle(flow))
    }

    @Test
    fun `bleibt der Erkenner belegt, steht es da`() = runTest {
        val flow = flow()
        flow.start()
        repeat(CaptureFlow.BUSY_RETRIES + 1) {
            assertEquals(Listening(), flow.state.value)
            speech.emit(Failed(SpeechFailure.BUSY))
            advanceTimeBy(CaptureFlow.BUSY_PAUSE + 1.milliseconds)
        }
        assertEquals(Typing(problem = Problem.RECORDING_FAILED), settle(flow))
        assertFalse(speech.active)
    }

    @Test
    fun `App verlassen, während der Erkenner belegt ist, öffnet das Mikrofon nicht mehr`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Failed(SpeechFailure.BUSY))
        flow.leave()
        advanceTimeBy(CaptureFlow.BUSY_PAUSE + 1.milliseconds)
        assertEquals(1, speech.starts)
        assertEquals(Idle, settle(flow))
    }

    @Test
    fun `öffnet das Mikrofon nicht, endet das Warten mit einer Meldung`() = runTest {
        val flow = flow()
        flow.start()
        advanceTimeBy(CaptureFlow.START_TIMEOUT + 1.milliseconds)

        assertEquals(Typing(problem = Problem.RECORDING_FAILED), settle(flow))
        assertFalse(speech.active)
    }

    // --- Nichts verstanden, Mikrofon, Sprachmodell ---

    @Test
    fun `nichts verstanden speichert nichts und bietet Tippen an`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Failed(SpeechFailure.NOTHING_HEARD))
        assertEquals(Typing(problem = Problem.NOTHING_HEARD), settle(flow))

        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("  "))
        speech.emit(Finished)
        assertEquals(Typing(problem = Problem.NOTHING_HEARD), settle(flow))
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `Mikrofon verweigert, Tippen geht trotzdem`() = runTest {
        val flow = flow()
        flow.micDenied()
        assertEquals(Typing(problem = Problem.MIC_DENIED), flow.state.value)
        assertEquals(0, speech.starts)

        flow.changeDraft("Getippt")
        flow.saveDraft()
        assertEquals(Saved("Getippt"), settle(flow))
        assertEquals(listOf("Getippt"), texts())
    }

    @Test
    fun `Sprachmodell fehlt, laden und danach aufnehmen`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Failed(SpeechFailure.MODEL_MISSING))
        assertEquals(Typing(problem = Problem.MODEL_MISSING), flow.state.value)

        flow.loadModel()
        assertEquals(Problem.MODEL_LOADING, (flow.state.value as Typing).problem)
        flow.changeDraft("inzwischen getippt")
        speech.modelResult(ModelLoad.DONE)
        assertEquals(Typing("inzwischen getippt", Problem.MODEL_READY), flow.state.value)

        flow.start()
        settle(flow)
        assertEquals(listOf("inzwischen getippt"), texts())
        assertTrue(flow.state.value is Listening)
        flow.leave()
    }

    @Test
    fun `misslingt das Laden des Sprachmodells, steht es da`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Failed(SpeechFailure.MODEL_MISSING))
        flow.loadModel()
        speech.modelResult(ModelLoad.FAILED)
        assertEquals(Typing(problem = Problem.MODEL_FAILED), flow.state.value)
    }

    // --- App verlassen ---

    @Test
    fun `App verlassen speichert den Teiltext und schließt das Mikrofon`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("Winterreifen"))
        flow.leave()

        assertEquals(Saved("Winterreifen"), settle(flow))
        assertEquals(listOf("Winterreifen"), texts())
        assertFalse(speech.active)
    }

    @Test
    fun `App verlassen ohne Text speichert nichts, App verlassen beim Tippen speichert den Entwurf`() = runTest {
        val flow = flow()
        flow.start()
        flow.leave()
        assertEquals(Idle, settle(flow))
        assertTrue(saved.isEmpty())

        flow.type()
        flow.changeDraft("halb getippt")
        flow.leave()
        settle(flow)
        assertEquals(listOf("halb getippt"), texts())
    }

    @Test
    fun `Nachzügler einer beendeten Aufnahme landen nicht in der nächsten`() = runTest {
        val flow = flow()
        flow.start()
        val old = speech.emit
        flow.leave()
        flow.start()
        speech.emit(Ready)
        old(Partial("alt"))
        old(Finished)

        assertEquals(Listening(micReady = true), settle(flow))
        flow.leave()
    }

    @Test
    fun `Zurück schließt ein leeres Tippfeld und sichert ein gefülltes`() = runTest {
        val flow = flow()
        flow.type()
        flow.close()
        assertEquals(Idle, settle(flow))

        flow.type()
        flow.changeDraft("Zurück gedrückt")
        flow.close()
        settle(flow)
        assertEquals(listOf("Zurück gedrückt"), texts())
    }

    @Test
    fun `Zurück während der Aufnahme sichert den Teiltext und führt sonst still zur Liste`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        flow.close()
        assertEquals(Idle, settle(flow))
        assertFalse(speech.active)
        assertTrue(saved.isEmpty())

        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("Teiltext"))
        flow.close()
        assertEquals(Saved("Teiltext"), settle(flow))
        assertEquals(listOf("Teiltext"), texts())
        assertFalse(speech.active)
    }

    // --- Tippen und Speichern ---

    @Test
    fun `Wechsel zum Tippen nimmt den erkannten Text mit`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("Kochkurs"))
        flow.type()

        assertEquals(Typing("Kochkurs"), settle(flow))
        assertFalse(speech.active)
    }

    @Test
    fun `doppelter Tipp auf Speichern legt nur einen Eintrag an`() = runTest {
        val flow = flow()
        flow.type()
        flow.changeDraft(" Rechnung ")
        flow.saveDraft()
        flow.saveDraft()
        settle(flow)
        assertEquals(listOf("Rechnung"), texts())
    }

    @Test
    fun `scheitert das Speichern, bleibt der Text stehen und lässt sich erneut speichern`() = runTest {
        saveError = IllegalStateException("Speicher voll")
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Segment("wichtig"))
        speech.emit(Finished)
        assertEquals(Typing("wichtig", Problem.SAVE_FAILED), settle(flow))

        saveError = null
        flow.saveDraft()
        settle(flow)
        assertEquals(listOf("wichtig"), texts())
    }
}
