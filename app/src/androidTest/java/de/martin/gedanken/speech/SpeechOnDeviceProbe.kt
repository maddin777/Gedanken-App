package de.martin.gedanken.speech

import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.capture.CaptureState
import de.martin.gedanken.data.Thought
import de.martin.gedanken.data.ThoughtDao
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Der echte Ablauf mit dem echten Erkenner, nur das Mikrofon spielt Sätze einer Computerstimme ab. Schreibt nichts in
 * die Datenbank. Nie über Gradle starten (connectedAndroidTest deinstalliert die App samt Einträgen), sondern nur wie in
 * docs/geraetetest.md beschrieben mit adb.
 */
class SpeechOnDeviceProbe {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val turn = RecognizerTurn()
    private val dao = MemoryDao()
    private val saved get() = dao.all.map { it.text }
    private val running = AtomicInteger()

    /** Nur im Arbeitsspeicher, damit die Probe nichts in die echte Liste schreibt. */
    private class MemoryDao : ThoughtDao {
        val all = CopyOnWriteArrayList<Thought>()

        override suspend fun insert(thought: Thought): Long {
            val id = all.size + 1L
            all += thought.copy(id = id)
            return id
        }

        override suspend fun replaceText(id: Long, before: String, after: String): Int {
            val index = all.indexOfFirst { it.id == id && it.text == before }
            if (index >= 0) all[index] = all[index].copy(text = after)
            return if (index >= 0) 1 else 0
        }

        override suspend fun discard(id: Long, provisional: String) =
            if (all.removeIf { it.id == id && it.text == provisional }) 1 else 0

        override suspend fun markDone(id: Long, doneAt: Instant) = 0
        override suspend fun restore(id: Long) = 0
        override suspend fun markStarted(id: Long, startedAt: Instant) = 0
        override suspend fun stopOthers(id: Long) = 0
        override suspend fun stop(id: Long) = 0
        override suspend fun reopen(id: Long) = 0
        override fun observeAll() = emptyFlow<List<Thought>>()
        override fun observeDone() = emptyFlow<List<Thought>>()
        override fun observeOpen() = emptyFlow<List<Thought>>()
    }

    /** Spielt die Datei in Echtzeit ab, danach Stille. Ohne Datei von Anfang an Stille. */
    private inner class FileMicrophone(file: String) : Microphone {
        private val sound = if (file.isEmpty()) ByteArray(0) else {
            instrumentation.context.assets.open(file).use { it.readBytes() }.drop(44).toByteArray()
        }

        override fun open() = object : OpenMicrophone {
            private val openedAt = SystemClock.elapsedRealtime()
            private var delivered = 0

            override fun read(into: ByteArray): Int {
                val due = ((SystemClock.elapsedRealtime() - openedAt) * BufferedSpeechInput.BYTES_PER_MILLI).toInt()
                val count = minOf(into.size, due - delivered)
                repeat(count) { into[it] = sound.getOrElse(delivered + it) { 0 } }
                delivered += count
                return count
            }

            override fun close() = Unit
        }
    }

    private fun flow(name: String, file: String): CaptureFlow {
        fun log(text: String) {
            Log.i("Probe", "$name: $text")
            if (text == "Aufnahme beginnt") running.incrementAndGet()
            if (text.startsWith("Aufnahme zu Ende")) running.decrementAndGet()
        }
        fun input(): SpeechInput {
            val recognizer = AndroidRecognizer(instrumentation.targetContext)
            return BufferedSpeechInput(FileMicrophone(file), recognizer, turn, scope, SystemClock::elapsedRealtime, ::log)
        }
        return CaptureFlow(::input, dao, scope, "OHNE TEXT", "NICHT ERKANNT", { log("GERETTET $it") }, log = ::log)
    }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    /** Wartet, bis alle Aufnahmen zu Ende erkannt sind, auch die verlassenen. */
    private fun await() {
        val end = SystemClock.elapsedRealtime() + 80_000
        while (running.get() > 0) {
            assertTrue("Nicht fertig: $saved", SystemClock.elapsedRealtime() < end)
            Thread.sleep(50)
        }
        instrumentation.waitForIdleSync()
        Log.i("Probe", "In der Liste: $saved")
    }

    @After
    fun stop() = scope.cancel()

    @Test
    fun pauseImSatz() {
        val flow = flow("Pause", "pause.wav")
        onMain { flow.start() }
        await()
        assertEquals(
            listOf("Morgen muss ich die Winterreifen aufziehen lassen. Und danach noch das Paket bei der Post abholen."),
            saved,
        )
    }

    /** Am Pixel fehlte einmal das erste Wort: "Test zwölf Flugmodus" wurde zu "12. Flugmodus!". */
    @Test
    fun erstesWort() {
        repeat(3) {
            listOf("anfang0.wav", "anfang3.wav").forEach { file ->
                val flow = flow(file, file)
                onMain { flow.start() }
                await()
            }
        }
        assertTrue("$saved", saved.all { it.startsWith("Test") })
    }

    /** Nach 40 s Ruhe ist der Erkenner entladen und braucht gut 1 s. So lange steht noch kein Wort da. */
    @Test
    fun verlassenBevorTextDaIst() {
        Thread.sleep(40_000)
        val flow = flow("Verlassen", "kurz.wav")
        onMain { flow.start() }
        Thread.sleep(1_100)
        onMain {
            assertEquals("", (flow.state.value as CaptureState.Listening).text)
            flow.leave()
        }
        assertEquals("steht sofort da", listOf("OHNE TEXT"), saved)
        await()
        assertTrue("$saved", saved.single().startsWith("Milch"))
    }

    /** Wie App und Kachel: Die zweite Aufnahme beginnt, während die erste noch nicht erkannt ist. */
    @Test
    fun ueberschneidung() {
        Thread.sleep(40_000)
        val first = flow("Erste", "kurz.wav")
        val second = flow("Zweite", "pause.wav")
        onMain { first.start() }
        Thread.sleep(1_100)
        onMain {
            assertEquals("", (first.state.value as CaptureState.Listening).text)
            first.leave()
            second.start()
        }
        await()
        assertTrue("$saved", saved[0].startsWith("Milch"))
        assertTrue("$saved", saved[1].startsWith("Morgen muss ich die Winterreifen"))
    }

    /** App geöffnet und gleich wieder zu, ohne zu sprechen: Der vorläufige Eintrag muss wieder verschwinden. */
    @Test
    fun stilleVerlassen() {
        listOf(500L, 3_000L).forEach { time ->
            val flow = flow("Stille $time ms", "")
            onMain { flow.start() }
            Thread.sleep(time)
            onMain { flow.leave() }
            await()
        }
        assertEquals(emptyList<String>(), saved)
    }
}
