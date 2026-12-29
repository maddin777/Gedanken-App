package de.martin.gedanken.probe

import de.martin.gedanken.probe.ProbeEventType.ABORTED
import de.martin.gedanken.probe.ProbeEventType.END
import de.martin.gedanken.probe.ProbeEventType.ERROR
import de.martin.gedanken.probe.ProbeEventType.MISSPOKEN
import de.martin.gedanken.probe.ProbeEventType.PARTIAL
import de.martin.gedanken.probe.ProbeEventType.READY
import de.martin.gedanken.probe.ProbeEventType.RESULT
import de.martin.gedanken.probe.ProbeEventType.SEGMENT
import de.martin.gedanken.probe.ProbeEventType.START
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProbeLogTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun attempt(id: Long, sentence: Int, vararg events: Pair<ProbeEventType, String>) =
        events.mapIndexed { i, (type, text) -> ProbeEvent(id, sentence, i * 100L, type, text) }

    @Test
    fun `zehn Sätze, drei davon mit Pause`() {
        assertEquals((1..10).toList(), PROBE_SENTENCES.map { it.number })
        assertEquals(3, PROBE_SENTENCES.count { it.afterPause != null })
    }

    @Test
    fun `Ergebnisse überstehen den Neustart der App`() {
        val file = folder.newFile()
        val events = attempt(1, 3, START to "flugmodus=true", READY to "", RESULT to "Müll\traus\nbringen", END to "")
        events.forEach { ProbeLog(file).append(it) }

        val reread = ProbeLog(file).read()

        assertEquals(events.map { it.type }, reread.map { it.type })
        assertEquals("Müll raus bringen", countedResults(reread).getValue(3).text)
        assertEquals(100L, countedResults(reread).getValue(3).readyMs)
    }

    @Test
    fun `halb geschriebene letzte Zeile verdirbt den Rest nicht`() {
        val file = folder.newFile()
        attempt(1, 1, START to "", RESULT to "Milch", END to "").forEach { ProbeLog(file).append(it) }
        file.appendText("2\t2\t0\tSTA")

        assertEquals("Milch", countedResults(ProbeLog(file).read()).getValue(1).text)
    }

    @Test
    fun `Teile vor und nach der Pause werden zusammengesetzt`() {
        val events = attempt(
            1, 3,
            PARTIAL to "ich wollte", SEGMENT to "Ich wollte Mama anrufen", PARTIAL to "und sie", SEGMENT to "und sie fragen", END to "",
        )
        assertEquals("Ich wollte Mama anrufen und sie fragen", recognizedText(events))
    }

    @Test
    fun `bei einem Fehler bleibt der letzte Zwischenstand stehen`() {
        val result = summarize(attempt(1, 3, PARTIAL to "ich wollte Mama", ERROR to "NO_MATCH (7)", END to "")).single()
        assertEquals("ich wollte Mama", result.text)
        assertEquals(listOf("NO_MATCH (7)"), result.errors)
    }

    @Test
    fun `gewertet wird der erste fertige Versuch ohne Versprecher`() {
        val events = attempt(1, 1, START to "", PARTIAL to "abgebrochen", ABORTED to "") +
            attempt(2, 1, RESULT to "versprochen", END to "", MISSPOKEN to "") +
            attempt(3, 1, RESULT to "zählt", END to "") +
            attempt(4, 1, RESULT to "zu spät", END to "")
        assertEquals("zählt", countedResults(events).getValue(1).text)
        assertTrue(2 !in countedResults(events))
    }
}
