package de.martin.gedanken.data

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(time: String): Instant = OffsetDateTime.parse(time).toInstant()

    /** Aufgenommen lange vorher: Es zählt nur, wann abgehakt wurde. */
    private fun review(now: String, vararg doneAt: String) = review(
        doneAt.mapIndexed { i, time -> Thought(i + 1L, time, at("2026-01-01T12:00:00+01:00"), doneAt = at(time)) },
        at(now),
        berlin,
    )

    private fun Review.texts() = groups.flatMap { it.thoughts }.map { it.text }

    @Test
    fun `nichts erledigt`() {
        assertEquals(Review(0, 0, emptyList()), review("2026-12-30T12:00:00+01:00"))
    }

    @Test
    fun `heute und diese Woche, neueste oben, letzte Woche nicht`() {
        val review = review(
            "2026-12-30T12:00:00+01:00", // Mittwoch
            "2026-12-27T23:59:59+01:00", "2026-12-28T00:00:00+01:00", "2026-12-30T08:00:00+01:00", "2026-12-30T11:00:00+01:00",
        )
        assertEquals(2 to 3, review.today to review.week)
        assertEquals(
            listOf("2026-12-30T11:00:00+01:00", "2026-12-30T08:00:00+01:00", "2026-12-28T00:00:00+01:00"),
            review.texts(),
        )
        assertEquals(listOf("2026-12-30", "2026-12-28"), review.groups.map { it.date.toString() })
    }

    @Test
    fun `am Sonntag zählt die ganze Woche, am Montag um Mitternacht beginnt sie neu`() {
        val monday = "2026-12-28T00:00:00+01:00"
        val sunday = "2027-01-03T23:59:59+01:00"
        assertEquals("auch über den Jahreswechsel", 1 to 2, review(sunday, monday, sunday).run { today to week })
        assertEquals(0 to 0, review("2027-01-04T00:00:00+01:00", monday, sunday).run { today to week })
    }

    @Test
    fun `Zeitumstellung am Sonntag verschiebt weder Tag noch Woche`() {
        // Die Woche mit dem Ende der Sommerzeit hat 169 Stunden.
        val october = review("2026-10-25T23:30:00+01:00", "2026-10-19T00:00:00+02:00", "2026-10-18T23:59:00+02:00", "2026-10-25T00:10:00+02:00")
        assertEquals(1 to 2, october.today to october.week)
        // Der Sonntag mit dem Beginn hat 23 Stunden, 24 Stunden vor Montag 00:15 wäre noch Sonntag 00:15 minus eine Stunde.
        val march = review("2026-03-30T00:15:00+02:00", "2026-03-29T23:59:00+02:00", "2026-03-30T00:05:00+02:00")
        assertEquals(1 to 1, march.today to march.week)
    }
}
