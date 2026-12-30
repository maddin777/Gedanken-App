package de.martin.gedanken.drive

import de.martin.gedanken.data.Thought
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Eine Zeile der Tabelle, Zeiten schon als Ortszeit. */
data class TableRow(val text: String, val status: String, val createdAt: LocalDateTime, val doneAt: LocalDateTime?)

/** In Arbeit, dann offen, dann erledigt, jeweils das Neueste oben. */
fun tableRows(thoughts: List<Thought>, zone: ZoneId): List<TableRow> {
    fun local(time: Instant) = LocalDateTime.ofInstant(time, zone).withNano(0)
    val (done, open) = thoughts.partition { it.doneAt != null }
    val sorted = open.sortedWith(compareBy<Thought> { it.startedAt == null }.thenByDescending { it.createdAt }.thenByDescending { it.id }) +
        done.sortedWith(compareByDescending<Thought> { it.doneAt }.thenByDescending { it.id })
    return sorted.map {
        val status = if (it.doneAt != null) "erledigt" else if (it.startedAt != null) "in Arbeit" else "offen"
        TableRow(it.text, status, local(it.createdAt), it.doneAt?.let(::local))
    }
}

/** Gleiche Prüfsumme heißt, es gibt nichts zu schreiben. Bei jeder Änderung am Aufbau der Datei [FORMAT] erhöhen. */
fun checksum(rows: List<TableRow>): String =
    MessageDigest.getInstance("SHA-256").digest("$FORMAT $rows".toByteArray()).joinToString("") { "%02x".format(it) }

private const val FORMAT = 1

/** Kleinste Excel-Datei mit echten Datumswerten. Gedanken stehen als Text da, auch wenn sie wie eine Formel aussehen. */
/** [at] steht in der Datei, damit auch eine unveränderte Tabelle für Drive eine neue Fassung ist. */
fun xlsx(rows: List<TableRow>, at: Instant = Instant.now()): ByteArray {
    val sheet = buildString {
        append(HEAD).append("<worksheet xmlns=\"$MAIN\">")
        append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>")
        append("<cols><col min=\"1\" max=\"1\" width=\"70\" customWidth=\"1\"/><col min=\"2\" max=\"2\" width=\"12\" customWidth=\"1\"/>")
        append("<col min=\"3\" max=\"4\" width=\"18\" customWidth=\"1\"/></cols><sheetData><row>")
        listOf("Gedanke", "Status", "Aufgenommen", "Erledigt").forEach { text(it, BOLD) }
        append("</row>")
        rows.forEach { row ->
            append("<row>")
            text(row.text, WRAP)
            text(row.status, PLAIN)
            date(row.createdAt)
            row.doneAt?.let { date(it) }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        (PARTS + ("xl/worksheets/sheet1.xml" to sheet)).forEach { (name, content) ->
            zip.putNextEntry(ZipEntry(name).apply { time = at.toEpochMilli() })
            zip.write(content.toByteArray())
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

private fun StringBuilder.text(value: String, style: Int) {
    append("<c s=\"$style\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(escape(value)).append("</t></is></c>")
}

private fun StringBuilder.date(value: LocalDateTime) {
    // Excel zählt Tage seit dem 30.12.1899 in Ortszeit, ohne Zeitzone.
    append("<c s=\"$DATE\"><v>").append(Duration.between(EXCEL_START, value).seconds / 86_400.0).append("</v></c>")
}

/** Ein einziges in XML verbotenes Zeichen, etwa ein halbes Emoji, macht sonst die ganze Datei unlesbar. */
private fun escape(text: String): String {
    val allowed = buildString {
        text.codePoints().forEach {
            if (it == 0x9 || it == 0xA || it == 0xD || it in 0x20..0xD7FF || it in 0xE000..0xFFFD || it >= 0x10000) appendCodePoint(it)
        }
    }
    val cell = if (allowed.length <= CELL_LIMIT) allowed else allowed.take(CELL_LIMIT - 2).trimEnd { it.isHighSurrogate() } + "…"
    return cell.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

/** Mehr Zeichen je Zelle nimmt Excel nicht an. */
private const val CELL_LIMIT = 32_767
private val EXCEL_START = LocalDateTime.of(1899, 12, 30, 0, 0)

// Reihenfolge von cellXfs in styles.xml
private const val PLAIN = 0
private const val BOLD = 1
private const val WRAP = 2
private const val DATE = 3

private const val HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
private const val OPEN = "http://schemas.openxmlformats.org"
private const val MAIN = "$OPEN/spreadsheetml/2006/main"
private const val REL = "$OPEN/officeDocument/2006/relationships"
private const val PACKAGE = "$OPEN/package/2006"
private const val TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml"

private val PARTS = listOf(
    "[Content_Types].xml" to "$HEAD<Types xmlns=\"$PACKAGE/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/xl/workbook.xml\" ContentType=\"$TYPE.sheet.main+xml\"/>" +
        "<Override PartName=\"/xl/styles.xml\" ContentType=\"$TYPE.styles+xml\"/>" +
        "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"$TYPE.worksheet+xml\"/></Types>",
    "_rels/.rels" to "$HEAD<Relationships xmlns=\"$PACKAGE/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"$REL/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
    "xl/workbook.xml" to "$HEAD<workbook xmlns=\"$MAIN\" xmlns:r=\"$REL\"><sheets>" +
        "<sheet name=\"Gedanken\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
    "xl/_rels/workbook.xml.rels" to "$HEAD<Relationships xmlns=\"$PACKAGE/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"$REL/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"$REL/styles\" Target=\"styles.xml\"/></Relationships>",
    "xl/styles.xml" to "$HEAD<styleSheet xmlns=\"$MAIN\">" +
        "<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"dd\\.mm\\.yyyy\\ hh:mm\"/></numFmts>" +
        "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
        "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>" +
        "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
        "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
        "<cellXfs count=\"4\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
        "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
        "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment vertical=\"top\" wrapText=\"1\"/></xf>" +
        "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>",
)
