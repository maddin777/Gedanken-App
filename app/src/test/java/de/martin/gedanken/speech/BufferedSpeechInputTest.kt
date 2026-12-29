package de.martin.gedanken.speech

import de.martin.gedanken.speech.SpeechEvent.CaughtUp
import de.martin.gedanken.speech.SpeechEvent.Failed
import de.martin.gedanken.speech.SpeechEvent.FellBehind
import de.martin.gedanken.speech.SpeechEvent.Finished
import de.martin.gedanken.speech.SpeechEvent.MicLost
import de.martin.gedanken.speech.SpeechEvent.Partial
import de.martin.gedanken.speech.SpeechEvent.Ready
import de.martin.gedanken.speech.SpeechEvent.Segment
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MILLI = BufferedSpeechInput.BYTES_PER_MILLI

@OptIn(ExperimentalCoroutinesApi::class)
class BufferedSpeechInputTest {

    /** Liefert in Echtzeit fortlaufende Bytes, damit Lücken, Doppeltes und Vertauschtes auffallen. */
    private class FakeMicrophone(val test: TestScope) : Microphone {
        var error: RuntimeException? = null
        var failing = false
        var open = 0
        var delivered = 0
        private var openedAt = 0L

        override fun open(): OpenMicrophone {
            error?.let { throw it }
            open++
            delivered = 0
            openedAt = test.currentTime
            return object : OpenMicrophone {
                override fun read(into: ByteArray): Int {
                    if (failing) return -6
                    val count = minOf(into.size, ((test.currentTime - openedAt) * MILLI).toInt() - delivered)
                    repeat(count) { into[it] = byteAt(delivered + it) }
                    delivered += count
                    return count
                }

                override fun close() {
                    open--
                }
            }
        }
    }

    /** Wie am Pixel: Solange er lädt, passen nur gut 2 s in die Leitung, dann stockt sie. */
    private class FakeRecognizer(val test: TestScope) : Recognizer {
        inner class Session(val onLevel: () -> Unit, val emit: (SpeechEvent) -> Unit) : AudioSink {
            val got = ByteArrayOutputStream()
            val arrivals = mutableListOf<Pair<Long, Int>>()
            var loaded = false
            var gone = false
            var closed = false

            override fun write(bytes: ByteArray, offset: Int, count: Int): Int {
                check(!closed)
                if (gone) return -1
                val taken = if (loaded) count else minOf(count, 65_536 - got.size())
                got.write(bytes, offset, taken)
                if (taken > 0) arrivals += test.currentTime to taken
                if (loaded) onLevel()
                return taken
            }

            override fun close() {
                closed = true
            }

            fun load() {
                loaded = true
                onLevel()
            }
        }

        var missing = false
        var noPipe = false
        var destroyed = 0
        val sessions = mutableListOf<Session>()
        var active: Session? = null

        override fun start(onLevel: () -> Unit, onEvent: (SpeechEvent) -> Unit): AudioSink? {
            if (missing) return null
            if (noPipe) throw IOException()
            check(active == null) { "Zwei Sitzungen zugleich" }
            return Session(onLevel, onEvent).also {
                sessions += it
                active = it
            }
        }

        override fun destroy() {
            active = null
            destroyed++
        }

        override fun loadModel(onResult: (ModelLoad) -> Unit) = Unit
    }

    private class Setup(test: TestScope, turn: RecognizerTurn = RecognizerTurn(), val recognizer: FakeRecognizer = FakeRecognizer(test)) {
        val mic = FakeMicrophone(test)
        val events = mutableListOf<SpeechEvent>()
        val input = BufferedSpeechInput(mic, recognizer, turn, test, { test.currentTime })
        val session get() = recognizer.sessions.last()
        fun start() = input.start { events += it }
    }

    private fun TestScope.pass(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    private fun assertComplete(expected: Int, session: FakeRecognizer.Session) =
        assertArrayEquals(ByteArray(expected) { byteAt(it) }, session.got.toByteArray())

    @Test
    fun `lädt der Erkenner nach einem Neustart 20 Sekunden, kommt trotzdem jeder Ton an`() = runTest {
        val s = Setup(this)
        s.start()
        pass(100)
        assertEquals("das Mikrofon ist sofort offen", listOf(Ready), s.events)
        pass(20_000)
        assertEquals("ohne Lebenszeichen gilt nichts als gehört", listOf(Ready), s.events)
        assertEquals(1, s.mic.open)

        s.session.load()
        pass(12_000)
        assertEquals(listOf(Ready, CaughtUp), s.events)
        s.input.stop()
        assertEquals("nach dem Aufhören ist das Mikrofon sofort zu", 0, s.mic.open)
        pass(1_000)
        assertTrue(s.session.closed)
        assertComplete(s.mic.delivered, s.session)
        assertEquals(listOf(Ready, CaughtUp, CaughtUp), s.events)
        s.input.cancel()
    }

    @Test
    fun `Aufgestautes kommt gebremst an, und der Strom steht beim Laden nie still`() = runTest {
        val s = Setup(this)
        s.start()
        pass(12_000)
        val early = s.session.arrivals.toList()
        assertTrue("Vorlauf ${s.session.got.size() / MILLI} ms", s.session.got.size() / MILLI in 1_500..2_100)
        assertTrue("es tröpfelt weiter", early.any { it.first > 5_000 })

        s.session.load()
        val before = s.session.arrivals.size
        pass(10_000)
        val fast = s.session.arrivals.drop(before)
        fast.forEach { (at, _) ->
            val millis = fast.filter { it.first in at until at + 1_000 }.sumOf { it.second } / MILLI
            assertTrue("$millis ms Ton in einer Sekunde", millis <= 4_100)
        }
        assertComplete(s.mic.delivered, s.session)
        s.input.cancel()
    }

    @Test
    fun `Aufhören, während der Erkenner lädt, verliert nichts`() = runTest {
        val s = Setup(this)
        s.start()
        pass(6_010) // zwischen zwei Schritten der Schleife
        s.input.stop()
        val spoken = s.mic.delivered
        assertEquals("auch der letzte Rest ist abgeholt", 6_010 * MILLI, spoken)
        pass(14_000)
        assertFalse(s.session.closed)
        assertEquals(listOf(Ready), s.events)

        s.session.load()
        pass(3_000)
        assertTrue(s.session.closed)
        assertComplete(spoken, s.session)
        s.session.emit(Segment("alles da"))
        s.session.emit(Finished)
        assertEquals(listOf(Ready, CaughtUp, Segment("alles da"), Finished), s.events)
    }

    @Test
    fun `ist der Erkenner belegt, bekommt der nächste Versuch den Ton von Anfang an`() = runTest {
        val s = Setup(this)
        s.start()
        pass(500)
        s.session.emit(Failed(SpeechFailure.BUSY))
        assertEquals("das Mikrofon bleibt offen", 1, s.mic.open)
        pass(BufferedSpeechInput.BUSY_PAUSE + 100)
        assertEquals(2, s.recognizer.sessions.size)
        s.session.load()
        pass(2_000)
        assertComplete(s.mic.delivered, s.session)
        assertEquals(listOf(Ready, CaughtUp), s.events)
        s.input.cancel()
    }

    @Test
    fun `bleibt er belegt, ist irgendwann Schluss`() = runTest {
        val s = Setup(this)
        s.start()
        repeat(BufferedSpeechInput.BUSY_RETRIES + 1) {
            pass(BufferedSpeechInput.BUSY_PAUSE + 100)
            s.session.emit(Failed(SpeechFailure.BUSY))
        }
        assertEquals(listOf(Ready, Failed(SpeechFailure.BUSY)), s.events)
        assertEquals(0, s.mic.open)
    }

    @Test
    fun `gibt der Erkenner beim Laden auf, bekommt er den ganzen Ton ein zweites Mal`() = runTest {
        val giveUp = mapOf<String, (FakeRecognizer.Session) -> Unit>(
            "Fehler" to { it.emit(Failed(SpeechFailure.OTHER)) },
            "nichts gehört" to { it.emit(Failed(SpeechFailure.NOTHING_HEARD)) },
            "beendet" to { it.emit(Finished) },
            "nimmt nichts mehr an" to { it.gone = true },
            "meldet sich nie" to { pass(BufferedSpeechInput.NO_LEVEL_TIMEOUT) },
        )
        giveUp.forEach { (name, happens) ->
            val s = Setup(this)
            s.start()
            pass(5_000)
            happens(s.session)
            pass(BufferedSpeechInput.BUSY_PAUSE + 2_000)
            assertEquals(name, 2, s.recognizer.sessions.size)
            assertEquals("$name: das Mikrofon bleibt offen", 1, s.mic.open)
            s.session.load()
            pass(30_000)
            s.input.stop()
            pass(1_000)
            assertComplete(s.mic.delivered, s.session)
            assertEquals(name, listOf(Ready, CaughtUp, CaughtUp), s.events)
            s.input.cancel()
        }
    }

    @Test
    fun `gibt er auch beim zweiten Mal auf, wird es gemeldet`() = runTest {
        val s = Setup(this)
        s.start()
        repeat(2) {
            pass(1_000)
            s.session.emit(Failed(SpeechFailure.OTHER))
        }
        assertEquals(listOf(Ready, Failed(SpeechFailure.OTHER)), s.events)
        assertEquals(0, s.mic.open)
    }

    @Test
    fun `fehlt das Sprachmodell, wird es sofort gemeldet`() = runTest {
        val s = Setup(this)
        s.start()
        pass(1_000)
        s.session.emit(Failed(SpeechFailure.MODEL_MISSING))
        assertEquals(listOf(Ready, Failed(SpeechFailure.MODEL_MISSING)), s.events)
    }

    @Test
    fun `nach erkanntem Text gibt es keinen neuen Versuch, sonst stünde er doppelt da`() = runTest {
        val s = Setup(this)
        s.start()
        pass(100)
        s.session.emit(Partial("Milch"))
        s.session.emit(Failed(SpeechFailure.BUSY))
        assertEquals(listOf(Ready, Partial("Milch"), Failed(SpeechFailure.BUSY)), s.events)
        pass(1_000)
        assertEquals(1, s.recognizer.sessions.size)
    }

    @Test
    fun `auch nach erkanntem Text fehlt kein Ton`() = runTest {
        val s = Setup(this)
        s.start()
        pass(100)
        s.session.load()
        repeat(20) {
            pass(700)
            s.session.emit(Partial("Teil $it"))
        }
        s.input.stop()
        pass(500)
        assertComplete(s.mic.delivered, s.session)
        s.input.cancel()
    }

    @Test
    fun `die nächste Aufnahme hört schon zu, bekommt den Erkenner aber erst nach der alten`() = runTest {
        val turn = RecognizerTurn()
        val recognizer = FakeRecognizer(this)
        val old = Setup(this, turn, recognizer)
        val new = Setup(this, turn, recognizer)
        old.start()
        pass(1_000)
        old.input.stop()
        new.start()
        pass(2_000)
        assertEquals(1, recognizer.sessions.size)
        assertEquals(listOf(Ready), new.events)

        recognizer.sessions.single().load()
        recognizer.sessions.single().emit(Finished)
        pass(100)
        assertEquals(2, recognizer.sessions.size)
        new.session.load()
        pass(3_000)
        assertComplete(new.mic.delivered, new.session)
        new.input.cancel()
    }

    @Test
    fun `Abbrechen schließt alles, danach kommt nichts mehr`() = runTest {
        val s = Setup(this)
        s.start()
        pass(1_000)
        val session = s.session
        s.input.cancel()
        session.emit(Partial("zu spät"))
        session.load()
        pass(1_000)
        assertEquals(listOf(Ready), s.events)
        assertEquals(0, s.mic.open)
        assertTrue(session.closed)
        assertEquals(null, s.recognizer.active)
    }

    /** Beides sieht von außen gleich aus: Der Rest des Tons käme nie an. */
    private val breakdowns = mapOf<String, (FakeRecognizer.Session) -> Unit>(
        "nimmt nichts mehr an" to { it.gone = true },
        "beendet sich vorzeitig" to { it.emit(Finished) },
        "will nichts gehört haben" to { it.emit(Failed(SpeechFailure.NOTHING_HEARD)) },
    )

    @Test
    fun `steigt der Erkenner vor dem ersten Text aus, bekommt er allen Ton noch einmal`() = runTest {
        breakdowns.forEach { (name, happens) ->
            val s = Setup(this)
            s.start()
            pass(100)
            s.session.load()
            pass(1_000)
            happens(s.session)
            pass(1_000)
            assertEquals(name, 2, s.recognizer.sessions.size)
            assertEquals(name, listOf(Ready, CaughtUp, FellBehind), s.events)
            s.session.load()
            pass(5_000)
            s.input.stop()
            pass(1_000)
            assertComplete(s.mic.delivered, s.session)
            assertEquals(name, listOf(Ready, CaughtUp, FellBehind, CaughtUp, CaughtUp), s.events)
            s.input.cancel()
        }
    }

    @Test
    fun `steigt der Erkenner nach dem ersten Text aus, wird es sofort gemeldet`() = runTest {
        breakdowns.forEach { (name, happens) ->
            val s = Setup(this)
            s.start()
            pass(100)
            s.session.load()
            s.session.emit(Partial("Milch"))
            pass(100)
            happens(s.session)
            pass(100)
            assertEquals(name, Failed(SpeechFailure.OTHER), s.events.last())
            assertEquals("$name: das Mikrofon ist zu", 0, s.mic.open)
        }
    }

    @Test
    fun `nichts gehört zählt nur, wenn der Erkenner den ganzen Ton verarbeitet hat`() = runTest {
        val worked = Setup(this)
        worked.start()
        pass(500)
        worked.session.load()
        worked.input.stop()
        pass(500)
        worked.session.emit(Finished)
        assertEquals(Finished, worked.events.last())

        val idle = Setup(this)
        idle.start()
        pass(500)
        idle.input.stop()
        repeat(2) {
            pass(500)
            idle.session.emit(Finished)
        }
        assertEquals(listOf(Ready, Failed(SpeechFailure.OTHER)), idle.events)
    }

    @Test
    fun `entsteht kein Tonstrom, wird es gemeldet und der Erkenner freigegeben`() = runTest {
        val s = Setup(this).apply { recognizer.noPipe = true }
        s.start()
        pass(100)
        assertEquals(Failed(SpeechFailure.OTHER), s.events.last())
        assertEquals(1, s.recognizer.destroyed)
        assertEquals(0, s.mic.open)
    }

    @Test
    fun `Fehler am Mikrofon und fehlender Erkenner werden gemeldet`() = runTest {
        val denied = Setup(this).apply { mic.error = SecurityException() }
        denied.start()
        val blocked = Setup(this).apply { mic.error = IllegalStateException() }
        blocked.start()
        val broken = Setup(this).apply { mic.failing = true }
        broken.start()
        val missing = Setup(this).apply { recognizer.missing = true }
        missing.start()
        pass(100)
        assertEquals(listOf(Failed(SpeechFailure.MIC_DENIED)), denied.events)
        assertEquals(listOf(Failed(SpeechFailure.OTHER)), blocked.events)
        assertEquals(listOf(Failed(SpeechFailure.OTHER)), broken.events)
        assertEquals(listOf(Failed(SpeechFailure.NO_RECOGNIZER)), missing.events)
        assertEquals(0, broken.mic.open + missing.mic.open)
    }

    @Test
    fun `fällt das Mikrofon mittendrin aus, wird das Gesprochene noch erkannt`() = runTest {
        val s = Setup(this)
        s.start()
        pass(3_000)
        s.mic.failing = true
        pass(100)
        assertEquals(listOf(Ready, MicLost), s.events)
        s.session.load()
        pass(2_000)
        assertTrue(s.session.closed)
        assertComplete(s.mic.delivered, s.session)
        s.input.cancel()
    }
}

/** 251 ist teilerfremd zu allen Blockgrößen. */
private fun byteAt(index: Int) = (index % 251).toByte()
