package de.martin.gedanken.speech

import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.capture.CaptureState
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
    private val saved = CopyOnWriteArrayList<String>()

    /** Spielt die Datei in Echtzeit ab, danach Stille. */
    private inner class FileMicrophone(file: String) : Microphone {
        private val sound = instrumentation.context.assets.open(file).use { it.readBytes() }.drop(44).toByteArray()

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
        fun log(text: String) = Log.i("Probe", "$name: $text")
        fun input(): SpeechInput {
            val recognizer = AndroidRecognizer(instrumentation.targetContext)
            return BufferedSpeechInput(FileMicrophone(file), recognizer, turn, scope, SystemClock::elapsedRealtime, ::log)
        }
        return CaptureFlow(::input, { log("SPEICHERT ${it.text}"); saved += it.text }, scope, "NICHT ERKANNT", log = ::log)
    }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun await(vararg flows: CaptureFlow) {
        val end = SystemClock.elapsedRealtime() + 80_000
        fun busy(flow: CaptureFlow) = flow.unfinished.value > 0 ||
            flow.state.value !is CaptureState.Idle && flow.state.value !is CaptureState.Saved
        while (flows.any(::busy)) {
            assertTrue("Nicht gespeichert: ${flows.map { it.state.value }}", SystemClock.elapsedRealtime() < end)
            Thread.sleep(50)
        }
    }

    @After
    fun stop() = scope.cancel()

    @Test
    fun pauseImSatz() {
        val flow = flow("Pause", "pause.wav")
        onMain { flow.start() }
        await(flow)
        assertEquals(
            listOf("Morgen muss ich die Winterreifen aufziehen lassen. Und danach noch das Paket bei der Post abholen."),
            saved.toList(),
        )
    }

    /** Am Pixel fehlte einmal das erste Wort: "Test zwölf Flugmodus" wurde zu "12. Flugmodus!". */
    @Test
    fun erstesWort() {
        repeat(3) {
            listOf("anfang0.wav", "anfang3.wav").forEach { file ->
                val flow = flow(file, file)
                onMain { flow.start() }
                await(flow)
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
        await(flow)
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
        await(first, second)
        assertTrue("$saved", saved[0].startsWith("Milch"))
        assertTrue("$saved", saved[1].startsWith("Morgen muss ich die Winterreifen"))
    }
}
