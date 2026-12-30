package de.martin.gedanken.capture

import de.martin.gedanken.capture.CaptureState.Idle
import de.martin.gedanken.capture.CaptureState.Listening
import de.martin.gedanken.capture.CaptureState.Saved
import de.martin.gedanken.capture.CaptureState.Typing
import de.martin.gedanken.data.FakeThoughtDao
import de.martin.gedanken.speech.FakeSpeech
import de.martin.gedanken.speech.ModelLoad
import de.martin.gedanken.speech.SpeechEvent.CaughtUp
import de.martin.gedanken.speech.SpeechEvent.Failed
import de.martin.gedanken.speech.SpeechEvent.FellBehind
import de.martin.gedanken.speech.SpeechEvent.Finished
import de.martin.gedanken.speech.SpeechEvent.MicLost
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

    /** Jede Aufnahme bekommt eine eigene Spracheingabe, [speech] ist die neueste. */
    private val speeches = mutableListOf<FakeSpeech>()
    private val speech get() = speeches.last()
    private val dao = FakeThoughtDao()
    private val saved get() = dao.all.value
    private val rescued = mutableListOf<String>()
    private val logged = mutableListOf<String>()
    private var time = Instant.parse("2026-12-29T22:59:58Z")

    private fun TestScope.flow() = CaptureFlow(
        newSpeech = { FakeSpeech().also { speeches += it } },
        thoughts = dao,
        scope = this,
        noText = "noch ohne Text",
        failedText = "nicht erkannt",
        rescue = { rescued += it },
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
            dao.all.value = emptyList()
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
    fun `leere Ergebnisse mittendrin löschen nichts`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("Pflanzen"))
        speech.emit(Partial(""))
        assertEquals(Listening("Pflanzen", micReady = true), flow.state.value)
        speech.emit(Segment(""))
        speech.emit(Partial("gießen"))
        speech.emit(Finished)
        settle(flow)

        assertEquals(listOf("Pflanzen gießen"), texts())
    }

    @Test
    fun `fällt das Mikrofon aus, hört die App sichtbar auf und sichert das Gesprochene`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(MicLost)
        assertEquals(Listening(micReady = true, finishing = true), flow.state.value)
        speech.emit(Segment("bis hierher"))
        speech.emit(Finished)
        assertEquals(Saved("bis hierher"), settle(flow))
    }

    @Test
    fun `antwortet der Erkenner nach Fertig nicht, wird der Zwischenstand gespeichert`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("Paket abholen"))
        flow.finish()
        assertEquals(1, speech.stops)
        speech.emit(CaughtUp)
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
        speech.emit(CaughtUp)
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

    /** Am Pixel nach einem Neustart: Der Erkenner lädt 20 s. Früher gab die App nach 10 s ohne Wort auf. */
    @Test
    fun `lädt der Erkenner lange, hört die App weiter zu und sagt es`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        assertEquals(Listening(micReady = true), flow.state.value)
        advanceTimeBy(CaptureFlow.SLOW_START + 1.milliseconds)
        assertEquals(Listening(micReady = true, slow = true), flow.state.value)
        advanceTimeBy(30.seconds)
        assertEquals("die Uhren stehen still", 0, speech.stops)

        speech.emit(Partial("Nach dem"))
        advanceTimeBy(20.seconds)
        assertEquals("auch beim Aufholen", 0, speech.stops)
        speech.emit(CaughtUp)
        assertEquals(Listening("Nach dem", micReady = true), flow.state.value)
        speech.emit(Partial("Nach dem Neustart"))
        advanceTimeBy(CaptureFlow.SILENCE + 1.milliseconds)
        assertEquals("jetzt zählt Stille wieder", 1, speech.stops)
        speech.emit(Finished)
        assertEquals(Saved("Nach dem Neustart"), settle(flow))
    }

    @Test
    fun `Fertig, während der Erkenner lädt, wartet auf den Text`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        advanceTimeBy(3.seconds)
        flow.finish()
        advanceTimeBy(20.seconds)
        assertTrue(speech.active)
        speech.emit(Segment("Doch noch"))
        speech.emit(CaughtUp)
        speech.emit(Finished)
        assertEquals(Saved("Doch noch"), settle(flow))
    }

    @Test
    fun `lädt der Erkenner nie, endet das Warten mit einer Meldung`() = runTest {
        listOf(false, true).forEach { finish ->
            val flow = flow()
            flow.start()
            speech.emit(Ready)
            if (finish) flow.finish()
            advanceTimeBy(CaptureFlow.SLOW_START + CaptureFlow.LOAD_TIMEOUT + 1.milliseconds)
            assertEquals(Typing(problem = Problem.RECORDING_FAILED), settle(flow))
            assertFalse(speech.active)
        }
    }

    @Test
    fun `sagt niemand etwas, hört die App von selbst auf`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(CaughtUp)
        advanceTimeBy(CaptureFlow.FIRST_WORD_TIMEOUT + 1.milliseconds)
        assertEquals(1, speech.stops)
        speech.emit(CaughtUp)
        speech.emit(Finished)
        assertEquals(Typing(problem = Problem.NOTHING_HEARD), settle(flow))
    }

    @Test
    fun `antwortet der Erkenner nicht, heißt das nicht, dass niemand gesprochen hat`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        flow.finish()
        speech.emit(CaughtUp)
        advanceTimeBy(CaptureFlow.ANSWER_TIMEOUT + 1.milliseconds)
        assertEquals(Typing(problem = Problem.RECORDING_FAILED), settle(flow))
    }

    @Test
    fun `beginnt der Erkenner von vorn, bekommt er wieder die volle Zeit`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        flow.finish()
        speech.emit(CaughtUp)
        speech.emit(FellBehind)
        advanceTimeBy(30.seconds)
        assertTrue(speech.active)
        speech.emit(Segment("zweiter Versuch"))
        speech.emit(CaughtUp)
        speech.emit(Finished)
        assertEquals(Saved("zweiter Versuch"), settle(flow))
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
        assertTrue(speeches.isEmpty())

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
    fun `App verlassen speichert den Text sofort und ergänzt das letzte Wort`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(CaughtUp)
        speech.emit(Partial("Winterreifen"))
        flow.leave()
        assertEquals("der Bildschirm ist sofort frei", Idle, flow.state.value)
        assertFalse(speech.micOpen)
        settle(flow)
        assertEquals("Android kann die App jederzeit beenden", listOf("Winterreifen"), texts())

        flow.leave()
        speech.emit(Segment("Winterreifen wechseln"))
        speech.emit(Finished)
        assertEquals(Idle, settle(flow))
        assertEquals(listOf("Winterreifen wechseln"), texts())
        assertFalse(speech.active)
    }

    @Test
    fun `antwortet der Erkenner nach dem Verlassen nicht mehr, wird der Zwischenstand gespeichert`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(CaughtUp)
        speech.emit(Partial("Winterreifen"))
        flow.leave()
        speech.emit(CaughtUp)
        advanceTimeBy(CaptureFlow.ANSWER_TIMEOUT + 1.milliseconds)
        settle(flow)
        assertEquals(listOf("Winterreifen"), texts())
    }

    /** Am Pixel verloren gegangen: App geöffnet, gesprochen und nach 3 s verlassen, bevor der erste Text da war. */
    @Test
    fun `App verlassen, bevor Text da ist, sichert das Gesprochene trotzdem`() = runTest {
        val flow = flow()
        val begin = time
        flow.start()
        speech.emit(Ready)
        flow.leave()
        time = time.plusSeconds(20)
        advanceTimeBy(20.seconds)
        assertEquals("bis dahin steht ein vorläufiger Eintrag da", listOf("noch ohne Text"), texts())
        assertTrue("die Erkennung läuft zu Ende", speech.active)
        speech.emit(Segment("Schnell gesagt"))
        speech.emit(Finished)
        settle(flow)
        assertEquals(listOf("Schnell gesagt"), texts())
        assertEquals(begin, saved.single().createdAt)
    }

    @Test
    fun `App verlassen ohne ein Wort hinterlässt nichts`() = runTest {
        val flow = flow()
        flow.start()
        flow.leave()
        assertFalse("ohne offenes Mikrofon gibt es nichts zu erkennen", speech.active)
        listOf(Finished, Failed(SpeechFailure.NOTHING_HEARD)).forEach {
            flow.start()
            speech.emit(Ready)
            flow.leave()
            speech.emit(it)
            assertEquals(Idle, settle(flow))
        }
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `scheitert eine verlassene Aufnahme, bleibt ihr Eintrag stehen`() = runTest {
        val failures = SpeechFailure.entries - SpeechFailure.NOTHING_HEARD
        failures.forEach { failure ->
            dao.all.value = emptyList()
            val flow = flow()
            flow.start()
            speech.emit(Ready)
            flow.leave()
            speech.emit(Failed(failure))
            settle(flow)
            assertEquals("$failure", listOf("nicht erkannt"), texts())
        }
    }

    @Test
    fun `schweigt der Erkenner nach dem Verlassen, bleibt der Eintrag stehen`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        flow.leave()
        speech.emit(CaughtUp)
        advanceTimeBy(CaptureFlow.ANSWER_TIMEOUT + 1.milliseconds)
        settle(flow)
        assertEquals(listOf("nicht erkannt"), texts())
        assertFalse(speech.active)
    }

    /** Handy liegt schon da, der Bildschirm geht aus, und die Kachel schließt sich: Die Meldung sieht niemand. */
    @Test
    fun `scheitert die Aufnahme auf dem Bildschirm, hält nach dem Weggehen ein Eintrag sie fest`() = runTest {
        listOf(CaptureFlow::leave, CaptureFlow::close).forEach { end ->
            dao.all.value = emptyList()
            val flow = flow()
            val begin = time
            flow.start()
            speech.emit(Ready)
            flow.finish()
            speech.emit(Failed(SpeechFailure.OTHER))
            assertEquals(Typing(problem = Problem.RECORDING_FAILED), settle(flow))
            assertTrue("noch steht die Meldung da", saved.isEmpty())
            end(flow)
            end(flow)
            settle(flow)
            assertEquals(listOf("nicht erkannt"), texts())
            assertEquals(begin, saved.single().createdAt)
        }
    }

    @Test
    fun `öffnet das Mikrofon gar nicht, hält nach dem Weggehen ein Eintrag die Aufnahme fest`() = runTest {
        val flow = flow()
        flow.start()
        advanceTimeBy(CaptureFlow.START_TIMEOUT + 1.milliseconds)
        flow.leave()
        settle(flow)
        assertEquals(listOf("nicht erkannt"), texts())

        dao.all.value = emptyList()
        listOf(SpeechFailure.MIC_DENIED, SpeechFailure.MODEL_MISSING).forEach {
            flow.start()
            speech.emit(Failed(it))
            flow.leave()
        }
        settle(flow)
        assertTrue("hier wurde nie zugehört, das behebt der Nutzer selbst", saved.isEmpty())
    }

    @Test
    fun `weggegangen, während das Mikrofon noch hängt, hält ein Eintrag die Aufnahme fest`() = runTest {
        val flow = flow()
        flow.start()
        time = time.plusMillis(300)
        flow.leave()
        settle(flow)
        assertTrue("gleich wieder weg, da war noch nichts", saved.isEmpty())

        flow.start()
        val begin = time
        time = time.plusSeconds(3)
        flow.leave()
        flow.close()
        assertEquals(Idle, settle(flow))
        assertEquals(listOf("nicht erkannt"), texts())
        assertEquals(begin, saved.single().createdAt)
        assertEquals(false, speech.active)

        flow.start()
        time = time.plusSeconds(3)
        flow.type()
        flow.leave()
        settle(flow)
        assertEquals("wer selbst tippen will, braucht keinen", 1, saved.size)
    }

    @Test
    fun `wer nach der Meldung tippt oder neu spricht, bekommt keinen zusätzlichen Eintrag`() = runTest {
        val flow = flow()
        fun fail() {
            flow.start()
            speech.emit(Ready)
            speech.emit(Failed(SpeechFailure.OTHER))
        }
        fail()
        flow.changeDraft("getippt")
        flow.leave()
        settle(flow)
        fail()
        flow.start()
        speech.emit(Ready)
        speech.emit(Segment("gesprochen"))
        speech.emit(Finished)
        settle(flow)
        flow.leave()
        settle(flow)
        assertEquals(listOf("getippt", "gesprochen"), texts())
    }

    @Test
    fun `fällt das Mikrofon aus, heißt nichts gehört nicht, dass niemand gesprochen hat`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(MicLost)
        speech.emit(Finished)
        assertEquals(Typing(problem = Problem.RECORDING_FAILED), settle(flow))

        flow.start()
        speech.emit(Ready)
        speech.emit(MicLost)
        flow.leave()
        speech.emit(Finished)
        settle(flow)
        assertEquals(listOf("nicht erkannt"), texts())
    }

    @Test
    fun `hat der Nutzer den vorläufigen Eintrag schon geändert oder abgehakt, bekommt der Text einen eigenen`() = runTest {
        val changes = listOf<suspend (Long) -> Unit>({ dao.replaceText(it, "noch ohne Text", "von Hand") }, { dao.markDone(it, time) })
        changes.forEach { change ->
            dao.all.value = emptyList()
            val flow = flow()
            flow.start()
            speech.emit(Ready)
            flow.leave()
            settle(flow)
            change(saved.single().id)
            val before = saved.single()
            speech.emit(Segment("gesprochen"))
            speech.emit(Finished)
            settle(flow)
            assertEquals(listOf(before.text, "gesprochen"), texts())
            assertEquals(before, saved.first())
        }
    }

    @Test
    fun `App verlassen beim Tippen speichert den Entwurf`() = runTest {
        val flow = flow()
        flow.type()
        flow.changeDraft("halb getippt")
        flow.leave()
        settle(flow)
        assertEquals(listOf("halb getippt"), texts())
    }

    @Test
    fun `neue Aufnahme, während die alte noch erkannt wird, hält beide auseinander`() = runTest {
        listOf(CaptureFlow::leave, CaptureFlow::finish).forEach { end ->
            dao.all.value = emptyList()
            val flow = flow()
            flow.start()
            val old = speech
            old.emit(Ready)
            end(flow)
            flow.start()
            assertTrue(speech !== old && speech.micOpen && old.active)

            speech.emit(Ready)
            settle(flow)
            old.emit(Segment("alt"))
            old.emit(Finished)
            assertEquals(Listening(micReady = true), settle(flow))
            speech.emit(Segment("neu"))
            speech.emit(Finished)
            assertEquals(Saved("neu"), settle(flow))
            assertEquals(listOf("alt", "neu"), texts())
        }
    }

    @Test
    fun `Nachzügler einer beendeten Aufnahme landen nirgends`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Partial("fertig"))
        speech.emit(Finished)
        speech.emit(Partial("zu spät"))
        speech.emit(Finished)
        assertEquals(Saved("fertig"), settle(flow))
        assertEquals(listOf("fertig"), texts())
    }

    @Test
    fun `scheitert das Speichern im Hintergrund, geht der Text an die App`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        dao.error = IllegalStateException("Speicher voll")
        flow.leave()
        speech.emit(Segment("wichtig"))
        speech.emit(Finished)
        assertEquals(Idle, settle(flow))
        assertEquals(listOf("wichtig"), rescued)
    }

    @Test
    fun `scheitert nur das Ergänzen, geht der Text auch an die App`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        flow.leave()
        settle(flow)
        dao.error = IllegalStateException("Speicher voll")
        speech.emit(Segment("wichtig"))
        speech.emit(Finished)
        settle(flow)
        assertEquals(listOf("wichtig"), rescued)
    }

    @Test
    fun `geretteter Text wartet, bis der Bildschirm frei ist, und lässt sich speichern`() = runTest {
        val flow = flow()
        flow.start()
        assertFalse(flow.showRescued("wichtig"))
        flow.type()
        flow.changeDraft("neu")
        assertFalse(flow.showRescued("wichtig"))
        assertEquals(Typing("neu"), flow.state.value)
        flow.saveDraft()
        assertEquals(Saved("neu"), settle(flow))

        assertTrue(flow.showRescued("wichtig"))
        assertEquals(Typing("wichtig", Problem.SAVE_FAILED, field = 1), flow.state.value)
        flow.saveDraft()
        settle(flow)
        assertEquals(listOf("neu", "wichtig"), texts())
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
    fun `Zurück führt sofort zur Liste, auch während der Erkenner lädt`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        advanceTimeBy(4.seconds)
        flow.close()
        assertEquals(Idle, flow.state.value)
        speech.emit(Segment("Teiltext"))
        speech.emit(Finished)
        assertEquals(Idle, settle(flow))
        assertEquals(listOf("Teiltext"), texts())
    }

    // --- Tippen und Speichern ---

    @Test
    fun `Wechsel zum Tippen nimmt den erkannten Text mit, samt letztem Wort`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(CaughtUp)
        speech.emit(Partial("Kochkurs"))
        flow.type()
        assertFalse(speech.micOpen)
        speech.emit(Segment("Kochkurs buchen"))
        speech.emit(Finished)

        assertEquals(Typing("Kochkurs buchen"), settle(flow))
        assertFalse(speech.active)
        assertTrue("steht nur im Tippfeld, nicht doppelt", saved.isEmpty())
    }

    @Test
    fun `Wechsel zum Tippen, bevor das letzte Wort da ist, verliert es nicht`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(CaughtUp)
        flow.type()
        assertEquals(Typing(), flow.state.value)
        speech.emit(Segment("gerade gesagt"))
        speech.emit(Finished)
        settle(flow)
        assertEquals(listOf("gerade gesagt"), texts())
    }

    @Test
    fun `antwortet der Erkenner beim Wechsel zum Tippen nicht, geht es mit dem Zwischenstand weiter`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(CaughtUp)
        speech.emit(Partial("Kochkurs"))
        flow.type()
        speech.emit(CaughtUp)
        advanceTimeBy(CaptureFlow.ANSWER_TIMEOUT + 1.milliseconds)
        assertEquals(Typing("Kochkurs"), settle(flow))
    }

    @Test
    fun `App verlassen gleich nach dem Wechsel zum Tippen sichert den Text`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(CaughtUp)
        speech.emit(Partial("Kochkurs"))
        flow.type()
        flow.leave()
        assertEquals(Idle, settle(flow))
        assertEquals(listOf("Kochkurs"), texts())
    }

    @Test
    fun `Wechsel zum Tippen, während der Erkenner lädt, sichert das Gesprochene als eigenen Eintrag`() = runTest {
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        flow.type()
        assertEquals(Typing(), flow.state.value)
        assertFalse(speech.micOpen)
        flow.changeDraft("getippt")
        speech.emit(Segment("gesprochen"))
        speech.emit(Finished)
        assertEquals("das Tippfeld bleibt unberührt", Typing("getippt"), settle(flow))
        flow.saveDraft()
        settle(flow)
        assertEquals(listOf("gesprochen", "getippt"), texts())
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
        dao.error = IllegalStateException("Speicher voll")
        val flow = flow()
        flow.start()
        speech.emit(Ready)
        speech.emit(Segment("wichtig"))
        speech.emit(Finished)
        assertEquals(Typing("wichtig", Problem.SAVE_FAILED), settle(flow))

        dao.error = null
        flow.saveDraft()
        settle(flow)
        assertEquals(listOf("wichtig"), texts())
    }
}
