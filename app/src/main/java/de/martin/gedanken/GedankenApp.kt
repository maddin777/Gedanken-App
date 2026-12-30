package de.martin.gedanken

import android.app.Application
import android.os.SystemClock
import android.util.Log
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.data.KeepDamagedFile
import de.martin.gedanken.data.ThoughtDao
import de.martin.gedanken.data.ThoughtDatabase
import de.martin.gedanken.drive.DriveFile
import de.martin.gedanken.drive.DriveSync
import de.martin.gedanken.drive.PreferencesSyncStore
import de.martin.gedanken.drive.SafDriveFile
import de.martin.gedanken.drive.isOnlineByWifi
import de.martin.gedanken.list.ListModel
import de.martin.gedanken.speech.AndroidRecognizer
import de.martin.gedanken.speech.BufferedSpeechInput
import de.martin.gedanken.speech.PhoneMicrophone
import de.martin.gedanken.speech.RecognizerTurn
import de.martin.gedanken.speech.SpeechInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

/** Hält, was länger lebt als ein Bildschirm. Abhängigkeiten werden von Hand übergeben. */
open class GedankenApp : Application() {

    /** Überlebt die Activity, damit das Speichern beim Verlassen der App zu Ende läuft. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val database by lazy { ThoughtDatabase.open(this) }

    private val recognizerTurn = RecognizerTurn()

    /** In Tests durch Attrappen ersetzt. */
    protected open fun thoughts(): ThoughtDao = database.thoughts()
    protected open fun driveFile(): DriveFile = SafDriveFile(this)
    protected open val io: CoroutineDispatcher = Dispatchers.IO
    protected open fun speechInput(): SpeechInput = BufferedSpeechInput(
        PhoneMicrophone(),
        AndroidRecognizer(this),
        recognizerTurn,
        scope,
        elapsedMillis = SystemClock::elapsedRealtime,
        log = { Log.i("Gedanken", it) },
    )

    val drive by lazy {
        DriveSync(
            thoughts(),
            driveFile(),
            PreferencesSyncStore(this),
            scope,
            io,
            online = { isOnlineByWifi(this) },
            damagedSince = { KeepDamagedFile.damagedSince(getDatabasePath(ThoughtDatabase.FILE), it) },
            onError = { Log.e("Gedanken", "Abgleich mit Drive gescheitert", it) },
            log = { Log.i("Gedanken", it) },
        )
    }

    /** Auch wenn nur die Kachel die App startet, soll ihr Gedanke in die Tabelle. */
    override fun onCreate() {
        super.onCreate()
        drive.start()
    }

    /**
     * Text, der sich nicht speichern ließ, während niemand hinsah. Nur die App zeigt ihn, nie der Aufnahme-Bildschirm der Kachel,
     * denn der liegt über der Sperre.
     */
    val rescued = MutableStateFlow("")

    private fun rescue(text: String) {
        rescued.value = listOf(rescued.value, text).filter { it.isNotEmpty() }.joinToString("\n")
    }

    private var recording: CaptureFlow? = null

    /**
     * Einziger Weg zum Mikrofon. App und Kachel haben eigene Bildschirme, und der neue startet, bevor der alte
     * verschwindet. Deshalb hört die laufende Aufnahme hier zuerst auf. Was sie noch erkennt, wird gesichert.
     */
    fun record(flow: CaptureFlow) {
        if (recording !== flow) recording?.leave()
        recording = flow
        flow.start()
    }

    fun captureFlow() = CaptureFlow(
        newSpeech = ::speechInput,
        thoughts = thoughts(),
        scope = scope,
        noText = getString(R.string.capture_no_text),
        failedText = getString(R.string.capture_failed),
        rescue = ::rescue,
        log = { Log.i("Gedanken", it) },
    )

    fun listModel() = ListModel(
        thoughts(),
        scope,
        onError = { Log.e("Gedanken", "Ändern gescheitert", it) },
        log = { Log.i("Gedanken", it) },
    )
}
