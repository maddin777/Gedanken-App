package de.martin.gedanken.speech

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Mikrofon, 16 kHz, 16 Bit, ein Kanal. */
interface Microphone {
    /** Beginnt die Aufnahme. Wirft [SecurityException] ohne Erlaubnis, sonst [IllegalStateException]. */
    fun open(): OpenMicrophone
}

interface OpenMicrophone {
    /** Holt, was seit dem letzten Aufruf aufgelaufen ist, ohne zu warten. Negativ bei einem Fehler. */
    fun read(into: ByteArray): Int
    fun close()
}

/** Ein Erkenner, der seinen Ton von der App bekommt. */
interface Recognizer {
    /**
     * Beginnt eine Sitzung. [onLevel] kommt, sobald und solange der Erkenner Ton verarbeitet. Null, wenn es keinen gibt.
     * Die Sitzung endet, wenn der Tonstrom geschlossen wird. Wirft [IOException], wenn es keinen Tonstrom gibt.
     */
    fun start(onLevel: () -> Unit, onEvent: (SpeechEvent) -> Unit): AudioSink?

    /** Danach kommt kein Ereignis mehr. */
    fun destroy()

    fun loadModel(onResult: (ModelLoad) -> Unit)
}

interface AudioSink {
    /** Nimmt so viel, wie gerade Platz hat, ohne zu warten. Negative Fehlernummer, wenn der Erkenner nichts mehr annimmt. */
    fun write(bytes: ByteArray, offset: Int, count: Int): Int
    fun close()
}

/** App und Kachel teilen sich den Erkenner. Die neue Aufnahme hört schon zu, während die alte noch erkannt wird. */
class RecognizerTurn {
    private var owner: Any? = null

    fun take(who: Any): Boolean {
        if (owner == null) owner = who
        return owner === who
    }

    fun release(who: Any) {
        if (owner === who) owner = null
    }
}

/**
 * Nimmt selbst auf und reicht den Ton an den Erkenner weiter. Nötig, weil der Erkenner des Pixels nach einem Neustart
 * lange lädt und sein eigenes Mikrofon vorher wieder schließt (docs/geraetetest.md, Runde 3).
 *
 * Der Ton liegt nur im Arbeitsspeicher und nur, bis er erkannt oder die Aufnahme zu Ende ist. Alles auf dem Hauptthread.
 */
class BufferedSpeechInput(
    private val microphone: Microphone,
    private val recognizer: Recognizer,
    private val turn: RecognizerTurn,
    private val scope: CoroutineScope,
    private val elapsedMillis: () -> Long,
    private val log: (String) -> Unit = {},
) : SpeechInput {

    private var recording: Recording? = null

    override fun start(onEvent: (SpeechEvent) -> Unit) {
        cancel()
        // Erst merken, dann starten: Schon der erste Schritt kann scheitern und cancel() auslösen.
        Recording(onEvent).also { recording = it }.start()
    }

    override fun stop() {
        recording?.closeMicrophone()
    }

    override fun cancel() {
        recording?.end()
        recording = null
    }

    override fun loadModel(onResult: (ModelLoad) -> Unit) = recognizer.loadModel(onResult)

    private inner class Recording(private val onEvent: (SpeechEvent) -> Unit) {
        private val audio = AudioBacklog()
        private val chunk = ByteArray(BYTES_PER_MILLI * 1_000)
        private var job: Job? = null
        private var ended = false

        private var mic: OpenMicrophone? = null
        private var heard = false
        private var stopped = false

        private var sink: AudioSink? = null
        private var connection = 0
        private var handedOver = false
        private var working = false
        private var textSeen = false
        private var credit = 0L
        private var lastFeed = 0L
        private var retries = 0
        private var retryAt = 0L
        private var connectedAt = 0L
        private var replayed = false
        private var caughtUpOpen = false
        private var caughtUpClosed = false

        fun start() {
            job = scope.launch {
                if (stopped) return@launch finish(SpeechEvent.Failed(SpeechFailure.NOTHING_HEARD))
                mic = try {
                    microphone.open()
                } catch (e: SecurityException) {
                    log("Mikrofon verweigert: $e")
                    return@launch finish(SpeechEvent.Failed(SpeechFailure.MIC_DENIED))
                } catch (e: IllegalStateException) {
                    log("Mikrofon öffnet nicht: $e")
                    return@launch finish(SpeechEvent.Failed(SpeechFailure.OTHER))
                }
                while (isActive && !ended) {
                    listen()
                    connect()
                    feed()
                    reportCaughtUp()
                    delay(TICK)
                }
            }
        }

        /** Holt noch ab, was aufgelaufen ist, damit das letzte Wort nicht fehlt. */
        fun closeMicrophone() {
            stopped = true
            listen()
            mic?.close()
            mic = null
        }

        fun end() {
            if (ended) return
            ended = true
            job?.cancel()
            mic?.close()
            mic = null
            disconnect()
            turn.release(this)
            audio.clear()
        }

        private fun finish(event: SpeechEvent) {
            end()
            onEvent(event)
        }

        private fun listen() {
            while (true) {
                val count = mic?.read(chunk) ?: return
                if (count < 0) {
                    log("Mikrofon bricht ab: Fehler $count")
                    mic?.close()
                    mic = null
                    if (heard) onEvent(SpeechEvent.MicLost) else finish(SpeechEvent.Failed(SpeechFailure.OTHER))
                    return
                }
                if (count == 0) return
                audio.add(chunk, count)
                if (!heard) {
                    heard = true
                    onEvent(SpeechEvent.Ready)
                }
                if (count < chunk.size) return
            }
        }

        private fun connect() {
            if (ended || sink != null || elapsedMillis() < retryAt || !turn.take(this)) return
            val own = ++connection
            audio.rewind()
            handedOver = false
            working = false
            credit = LEAD * BYTES_PER_MILLI
            lastFeed = elapsedMillis()
            connectedAt = lastFeed
            val opened = try {
                recognizer.start(
                    onLevel = { if (connection == own) onLevel() },
                    onEvent = { if (connection == own) onRecognizer(it) },
                )
            } catch (e: IOException) {
                log("Kein Tonstrom zum Erkenner: $e")
                recognizer.destroy()
                return finish(SpeechEvent.Failed(SpeechFailure.OTHER))
            }
            if (opened == null) finish(SpeechEvent.Failed(SpeechFailure.NO_RECOGNIZER)) else sink = opened
        }

        private fun disconnect() {
            connection++
            val open = sink ?: return
            sink = null
            open.close()
            recognizer.destroy()
        }

        private fun onLevel() {
            if (!working) log("Erkenner arbeitet nach ${elapsedMillis() - connectedAt} ms")
            working = true
        }

        private fun reconnect() {
            disconnect()
            working = false
            retryAt = elapsedMillis() + BUSY_PAUSE
            val wasCaughtUp = caughtUpOpen || caughtUpClosed
            caughtUpOpen = false
            caughtUpClosed = false
            if (wasCaughtUp) onEvent(SpeechEvent.FellBehind)
        }

        /**
         * Gibt der Erkenner auf, bevor Text da ist, bekommt er den ganzen Ton ein zweites Mal. So brach er am Pixel nach
         * einem Neustart ab, ohne es zu melden. Nach dem ersten Text ginge das nicht, er stünde sonst doppelt da.
         */
        private fun replay(reason: String): Boolean {
            if (textSeen || replayed || !heard) return false
            replayed = true
            log("Noch einmal von vorn: $reason")
            reconnect()
            return true
        }

        /**
         * Zu schnell geliefert, lässt der Erkenner Sätze aus (ab 8-fachem Tempo gemessen). Ganz anhalten darf der Strom
         * aber auch nicht, solange der Erkenner lädt: Auf 0,2 s Ton allein meldet er sich nie.
         */
        private fun feed() {
            val open = sink ?: return
            val time = elapsedMillis()
            if (!working && time - connectedAt > NO_LEVEL_TIMEOUT && replay("kein Lebenszeichen")) return
            if (handedOver) return
            val gained = (time - lastFeed) * BYTES_PER_MILLI
            lastFeed = time
            credit = minOf(credit + if (working) gained * CATCH_UP else gained / TRICKLE, LEAD * BYTES_PER_MILLI)
            val count = audio.sendTo(open, credit.toInt())
            if (count < 0) {
                val reason = "Erkenner nimmt keinen Ton mehr an, Fehler ${-count}"
                if (!replay(reason)) {
                    log(reason)
                    finish(SpeechEvent.Failed(SpeechFailure.OTHER))
                }
                return
            }
            credit -= count
            if (textSeen) audio.dropSent()
            if (mic == null && audio.pending == 0) {
                open.close()
                handedOver = true
            }
        }

        private fun reportCaughtUp() {
            if (ended || !working) return
            if (mic != null) {
                if (caughtUpOpen || audio.pending > SLACK * BYTES_PER_MILLI) return
                caughtUpOpen = true
            } else {
                if (caughtUpClosed || !handedOver) return
                caughtUpClosed = true
            }
            onEvent(SpeechEvent.CaughtUp)
        }

        private fun onRecognizer(event: SpeechEvent) {
            when (event) {
                is SpeechEvent.Partial -> seen(event.text)
                is SpeechEvent.Segment -> seen(event.text)
                is SpeechEvent.Failed -> return when {
                    event.failure == SpeechFailure.NOTHING_HEARD -> ended(event)
                    !retry(event.failure) -> finish(event)
                    else -> Unit
                }
                SpeechEvent.Finished -> return ended(event)
                SpeechEvent.Ready, SpeechEvent.CaughtUp, SpeechEvent.FellBehind, SpeechEvent.MicLost -> return
            }
            onEvent(event)
        }

        private fun retry(failure: SpeechFailure): Boolean = when (failure) {
            SpeechFailure.BUSY -> (!textSeen && retries < BUSY_RETRIES).also {
                if (it) {
                    retries++
                    log("Erkenner noch belegt, Versuch $retries")
                    reconnect()
                }
            }
            // Hier hilft kein zweiter Versuch.
            SpeechFailure.MIC_DENIED, SpeechFailure.MODEL_MISSING, SpeechFailure.NO_RECOGNIZER -> false
            SpeechFailure.NOTHING_HEARD, SpeechFailure.OTHER -> replay("$failure")
        }

        /** Der Erkenner sagt, er sei fertig. Das zählt nur, wenn er den ganzen Ton hatte und auch gearbeitet hat. */
        private fun ended(event: SpeechEvent) {
            if (working && handedOver) return finish(event)
            if (replay("vorzeitig beendet")) return
            finish(SpeechEvent.Failed(SpeechFailure.OTHER))
        }

        private fun seen(text: String) {
            working = true
            if (text.isNotBlank()) textSeen = true
        }
    }

    companion object {
        const val BYTES_PER_MILLI = 32

        /** Schritt der Schleife, das Mikrofon puffert deutlich länger. */
        const val TICK = 30L

        /** So viel Ton darf auf einmal hinüber. */
        const val LEAD = 1_000L

        /** Aufholen mit dreifachem Tempo, am Pixel ohne Verlust geprüft. */
        const val CATCH_UP = 3

        /** Solange der Erkenner lädt: ein Zehntel des normalen Tempos. */
        const val TRICKLE = 10

        /** So weit darf der Erkenner hinterher sein und gilt trotzdem als auf dem Stand. */
        const val SLACK = 300

        /** Doppelt so lang wie das Laden nach einem Neustart: Zu früh abgebrochen, finge es womöglich von vorn an. */
        const val NO_LEVEL_TIMEOUT = 40_000L

        const val BUSY_PAUSE = 200L
        const val BUSY_RETRIES = 15
    }
}

/** Aufgenommener Ton, der noch gebraucht wird: für den Erkenner oder für einen neuen Versuch von vorn. */
class AudioBacklog {
    private var bytes = ByteArray(0)
    private var end = 0
    private var sent = 0

    val pending: Int get() = end - sent

    fun add(chunk: ByteArray, count: Int) {
        if (end + count > bytes.size) bytes = bytes.copyOf(maxOf(end + count, bytes.size * 2))
        chunk.copyInto(bytes, end, 0, count)
        end += count
    }

    fun sendTo(sink: AudioSink, limit: Int): Int {
        val count = minOf(limit, pending)
        if (count <= 0) return 0
        val taken = sink.write(bytes, sent, count)
        if (taken > 0) sent += taken
        return taken
    }

    fun rewind() {
        sent = 0
    }

    fun dropSent() {
        bytes.copyInto(bytes, 0, sent, end)
        end -= sent
        sent = 0
    }

    fun clear() {
        bytes = ByteArray(0)
        end = 0
        sent = 0
    }
}
