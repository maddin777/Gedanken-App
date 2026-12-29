package de.martin.gedanken.probe

import java.io.File
import java.io.FileOutputStream

// Sprachprobe aus Einheit 2. Das ganze Paket "probe" fliegt in Einheit 4 wieder raus.

/** Ein Probesatz. [afterPause] ist der Teil, der erst nach 3 Sekunden Stille gesprochen wird. */
data class ProbeSentence(val number: Int, val text: String, val afterPause: String? = null) {
    val expected: String get() = listOfNotNull(text, afterPause).joinToString(" ")
}

val PROBE_SENTENCES = listOf(
    ProbeSentence(1, "Ich muss morgen noch Milch und Brot kaufen."),
    ProbeSentence(2, "Beim Zahnarzt anrufen und einen neuen Termin ausmachen."),
    ProbeSentence(3, "Ich wollte Mama anrufen", "und sie fragen, ob sie am Sonntag Zeit hat."),
    ProbeSentence(4, "Die Winterreifen sind noch im Keller und müssen vor Freitag aufs Auto."),
    ProbeSentence(5, "Idee für ein Geschenk: ein Kochkurs für zwei Personen."),
    ProbeSentence(6, "Für das Treffen am Mittwoch brauche ich die Unterlagen", "und den Schlüssel vom Büro."),
    ProbeSentence(7, "Das Paket bis achtzehn Uhr bei der Post abholen."),
    ProbeSentence(8, "Die Stromrechnung überweisen, einhundertsiebenundzwanzig Euro."),
    ProbeSentence(9, "Wenn ich nach Hause komme, zuerst die Waschmaschine anstellen", "und danach die Pflanzen gießen."),
    ProbeSentence(10, "Nachschauen, warum das WLAN im Schlafzimmer so langsam ist."),
)

enum class ProbeEventType {
    START, READY, SPEECH_BEGIN, SPEECH_END, PARTIAL, SEGMENT, RESULT, SEGMENTS_DONE, ERROR,
    FINISH_TAPPED, NO_ANSWER, ABORTED, END, MISSPOKEN,
}

/** [attempt] ist die Startzeit des Versuchs in Epochen-Millisekunden, [ms] die Zeit seit dem Tipp auf "Aufnehmen". */
data class ProbeEvent(
    val attempt: Long,
    val sentence: Int,
    val ms: Long,
    val type: ProbeEventType,
    val text: String = "",
)

data class ProbeResult(
    val attempt: Long,
    val sentence: Int,
    val text: String,
    val readyMs: Long?,
    val errors: List<String>,
    val ended: Boolean,
    val misspoken: Boolean,
)

/** Rohprotokoll: eine Zeile je Ereignis, sofort geschrieben. Nur Text, kein Ton. */
class ProbeLog(private val file: File) {

    fun append(event: ProbeEvent) {
        val line = listOf(event.attempt, event.sentence, event.ms, event.type, event.text.replace(Regex("[\\t\\r\\n]+"), " "))
            .joinToString("\t", postfix = "\n")
        FileOutputStream(file, true).use {
            it.write(line.toByteArray())
            if (event.type == ProbeEventType.END) it.fd.sync()
        }
    }

    /** Eine halb geschriebene Zeile (Absturz, Akku leer) wird übergangen, der Rest bleibt lesbar. */
    fun read(): List<ProbeEvent> {
        if (!file.exists()) return emptyList()
        return file.readLines().mapNotNull { line ->
            val fields = line.split("\t")
            val type = ProbeEventType.entries.find { it.name == fields.getOrNull(3) }
            if (fields.size != 5 || type == null) return@mapNotNull null
            ProbeEvent(fields[0].toLong(), fields[1].toInt(), fields[2].toLong(), type, fields[4])
        }
    }
}

fun summarize(events: List<ProbeEvent>): List<ProbeResult> =
    events.groupBy { it.attempt }.map { (attempt, own) ->
        ProbeResult(
            attempt = attempt,
            sentence = own.first().sentence,
            text = recognizedText(own),
            readyMs = own.find { it.type == ProbeEventType.READY }?.ms,
            errors = own.filter { it.type == ProbeEventType.ERROR || it.type == ProbeEventType.NO_ANSWER }
                .map { it.text.ifEmpty { it.type.name } },
            ended = own.any { it.type == ProbeEventType.END },
            misspoken = own.any { it.type == ProbeEventType.MISSPOKEN },
        )
    }

/** Gewertet wird der erste zu Ende gebrachte Versuch ohne Versprecher, damit niemand den schönsten aussucht. */
fun countedResults(events: List<ProbeEvent>): Map<Int, ProbeResult> =
    summarize(events).filter { it.ended && !it.misspoken }.groupBy { it.sentence }.mapValues { it.value.first() }

/** Abgeschlossene Teile plus der letzte Zwischenstand, falls dazu kein Abschluss mehr kam. */
fun recognizedText(events: List<ProbeEvent>): String {
    val parts = mutableListOf<String>()
    var open = ""
    for (event in events) {
        when (event.type) {
            ProbeEventType.PARTIAL -> open = event.text
            ProbeEventType.SEGMENT, ProbeEventType.RESULT -> if (event.text.isNotBlank()) {
                parts += event.text.trim()
                open = ""
            }
            else -> Unit
        }
    }
    return (parts + open.trim()).filter { it.isNotEmpty() }.joinToString(" ")
}
