package de.martin.gedanken

import android.app.Application
import android.util.Log
import de.martin.gedanken.capture.CaptureFlow
import de.martin.gedanken.data.ThoughtDatabase
import de.martin.gedanken.list.ListModel
import de.martin.gedanken.speech.AndroidSpeechInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hält, was länger lebt als ein Bildschirm. Abhängigkeiten werden von Hand übergeben. */
class GedankenApp : Application() {

    /** Überlebt die Activity, damit das Speichern beim Verlassen der App zu Ende läuft. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val database by lazy { ThoughtDatabase.open(this) }

    fun captureFlow() = CaptureFlow(
        speech = AndroidSpeechInput(this),
        save = { thought ->
            try {
                database.thoughts().insert(thought)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Gedanken", "Speichern gescheitert", e)
                throw e
            }
        },
        scope = scope,
        log = { Log.i("Gedanken", it) },
    )

    fun listModel() = ListModel(database.thoughts(), scope, onError = { Log.e("Gedanken", "Ändern gescheitert", it) })
}
