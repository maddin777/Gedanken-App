package de.martin.gedanken.drive

import de.martin.gedanken.data.Thought
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class XlsxTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(time: String) = OffsetDateTime.parse(time).toInstant()

    private val thoughts = listOf(
        Thought(1, "=1+1", at("2026-12-29T09:00:00+01:00")),
        Thought(2, "Müll & <Öl> „holen“ 🙂\nzweite Zeile", at("2026-12-29T10:30:00+01:00")),
        Thought(3, "fertig", at("2026-07-01T00:30:15+02:00"), doneAt = at("2026-12-30T18:00:00+01:00")),
        Thought(4, "gerade dran", at("2026-12-01T08:00:00+01:00"), startedAt = at("2026-12-30T08:00:00+01:00")),
    )

    /** Liest wie ein fremdes Programm: alle Teile müssen gültiges XML sein. */
    private fun parts(bytes: ByteArray): Map<String, Document> = ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        generateSequence { zip.nextEntry }.associate {
            it.name to DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(zip.readBytes()))
        }
    }

    private fun rows(bytes: ByteArray): List<List<Element>> {
        val rows = parts(bytes).getValue("xl/worksheets/sheet1.xml").getElementsByTagName("row")
        return (0 until rows.length).map { r ->
            val cells = (rows.item(r) as Element).getElementsByTagName("c")
            (0 until cells.length).map { cells.item(it) as Element }
        }
    }

    private fun texts(vararg text: String) =
        rows(xlsx(tableRows(text.mapIndexed { i, t -> Thought(i + 1L, t, at("2026-12-29T09:00:00+01:00").minusSeconds(i * 60L)) }, berlin)))
            .drop(1).map { it[0].textContent }

    @Test
    fun `alle Einträge mit Status und Datum, in Arbeit zuerst, Erledigtes zuletzt`() {
        val rows = tableRows(thoughts, berlin)
        assertEquals(listOf("gerade dran" to "in Arbeit", thoughts[1].text to "offen", "=1+1" to "offen", "fertig" to "erledigt"), rows.map { it.text to it.status })
        assertEquals(LocalDateTime.parse("2026-07-01T00:30:15"), rows.last().createdAt)
        assertEquals(LocalDateTime.parse("2026-12-30T18:00:00"), rows.last().doneAt)

        val cells = rows(xlsx(rows))
        assertEquals(listOf("Gedanke", "Status", "Aufgenommen", "Erledigt"), cells[0].map { it.textContent })
        assertEquals(rows.map { it.text }, cells.drop(1).map { it[0].textContent })
        assertEquals("ohne Erledigt-Datum bleibt die Zelle weg", listOf(3, 3, 3, 4), cells.drop(1).map { it.size })
    }

    @Test
    fun `Gedanken sind immer Text, auch wenn sie wie eine Formel aussehen`() {
        val bytes = xlsx(tableRows(thoughts, berlin))
        assertTrue(rows(bytes).flatMap { it.take(2) }.all { it.getAttribute("t") == "inlineStr" })
        assertEquals(0, parts(bytes).getValue("xl/worksheets/sheet1.xml").getElementsByTagName("f").length)
    }

    @Test
    fun `Zeiten sind Zahlen in Ortszeit, Sommerzeit eingeschlossen`() {
        fun serial(time: String) = rows(xlsx(tableRows(listOf(Thought(1, "x", at(time))), berlin)))[1][2].textContent.toDouble()
        // 46023 ist in Excel der 1.1.2026.
        assertEquals(46023.5, serial("2026-01-01T12:00:00+01:00"), 0.000001)
        assertEquals(46023.0 + 181 + 0.25, serial("2026-07-01T06:00:00+02:00"), 0.000001)
    }

    @Test
    fun `verbotene Zeichen und halbe Emojis machen die Datei nicht unlesbar`() {
        val broken = "a" + Char(0) + "b" + Char(0x1B) + "c" + Char(0xD83D) + "d" + Char(0xFFFF) + "\te"
        assertEquals(listOf("abcd\te"), texts(broken))
    }

    @Test
    fun `sehr langer Text wird auf das Höchste gekürzt, was Excel annimmt, ohne ein Emoji zu zerteilen`() {
        val (long) = texts("x" + "🙂".repeat(20_000))
        assertTrue("Länge ${long.length}", long.length in 32_000..32_767)
        assertTrue(long.endsWith("🙂…"))
    }

    @Test
    fun `leere Liste ergibt eine Tabelle nur mit Überschriften`() = assertEquals(1, rows(xlsx(emptyList())).size)

    @Test
    fun `die Prüfsumme ändert sich nur, wenn sich die Tabelle ändert`() {
        fun sum(list: List<Thought>) = checksum(tableRows(list, berlin))
        assertEquals(sum(thoughts), sum(thoughts.reversed()))
        assertNotEquals(sum(thoughts), sum(thoughts.drop(1)))
        assertNotEquals(sum(thoughts), sum(thoughts.map { it.copy(startedAt = null) }))
    }

    /** Zum Ansehen mit einem fremden Programm. */
    @Test
    fun `Beispiel ablegen`() = File("build/beispiel.xlsx").writeBytes(xlsx(tableRows(thoughts, berlin)))
}
