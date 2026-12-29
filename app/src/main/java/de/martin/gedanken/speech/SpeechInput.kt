package de.martin.gedanken.speech

/** Spracherkennung hinter einer Schnittstelle, in Tests durch eine Attrappe ersetzt. Alles auf dem Hauptthread. */
interface SpeechInput {
    /** Beginnt eine neue Aufnahme. Sie endet mit genau einem [SpeechEvent.Finished] oder [SpeechEvent.Failed]. */
    fun start(onEvent: (SpeechEvent) -> Unit)

    /** Hört auf zuzuhören, liefert aber noch den Rest des Gesprochenen. */
    fun stop()

    /** Bricht sofort ab, danach kommt kein Ereignis mehr. */
    fun cancel()

    fun loadModel(onResult: (ModelLoad) -> Unit)
}

sealed interface SpeechEvent {
    /** Das Mikrofon ist offen. */
    data object Ready : SpeechEvent

    /**
     * Alles bisher Gesprochene ist beim Erkenner, und er arbeitet. Kommt einmal bei offenem Mikrofon und noch einmal
     * nach [SpeechInput.stop]. Vorher sagt fehlender Text nichts aus, denn der Erkenner lädt vielleicht noch.
     */
    data object CaughtUp : SpeechEvent

    /** Der Erkenner beginnt noch einmal von vorn, [CaughtUp] gilt nicht mehr und kommt später erneut. */
    data object FellBehind : SpeechEvent

    /** Das Mikrofon ist ausgefallen. Was bis dahin gesprochen ist, wird noch erkannt. */
    data object MicLost : SpeechEvent

    /** Zwischenstand des laufenden Teils, ersetzt den vorigen Zwischenstand. */
    data class Partial(val text: String) : SpeechEvent

    /** Ein Teil ist fertig erkannt. Nach längeren Pausen folgen weitere Teile. */
    data class Segment(val text: String) : SpeechEvent

    data object Finished : SpeechEvent

    data class Failed(val failure: SpeechFailure) : SpeechEvent
}

enum class SpeechFailure { NOTHING_HEARD, MIC_DENIED, MODEL_MISSING, NO_RECOGNIZER, BUSY, OTHER }

enum class ModelLoad { DONE, LATER, FAILED }

/** Setzt fertige Teile und den laufenden Zwischenstand zu einem Text zusammen. */
class Transcript {
    private val segments = mutableListOf<String>()
    private var open = ""

    fun partial(text: String) {
        // Ein leeres Ergebnis darf nie Text löschen, auch unten nicht.
        if (text.isNotBlank()) open = text.trim()
    }

    fun segment(text: String) {
        val finished = text.trim().ifEmpty { open }
        if (finished.isNotEmpty()) segments += finished
        open = ""
    }

    val text: String get() = (segments + open).filter { it.isNotEmpty() }.joinToString(" ")
}
