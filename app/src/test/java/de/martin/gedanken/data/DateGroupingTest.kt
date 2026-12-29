package de.martin.gedanken.data

import de.martin.gedanken.data.DayKind.OTHER
import de.martin.gedanken.data.DayKind.TODAY
import de.martin.gedanken.data.DayKind.YESTERDAY
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class DateGroupingTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    /** Ortszeit mit Versatz, damit die doppelte Stunde im Oktober eindeutig ist. */
    private fun at(time: String): Instant = OffsetDateTime.parse(time).toInstant()

    private fun thought(time: String, id: Long = 0) = Thought(id, time, at(time))

    private fun kinds(now: String, vararg times: String) =
        groupByDay(times.map { thought(it) }, at(now), berlin).map { it.kind to it.thoughts.map(Thought::text) }

    @Test
    fun `leere Liste ergibt keine Gruppen`() {
        assertEquals(emptyList<DayGroup>(), groupByDay(emptyList(), at("2026-12-29T12:00:00+01:00"), berlin))
    }

    @Test
    fun `heute, gestern und ältere Tage, neueste oben`() {
        val groups = groupByDay(
            listOf(
                thought("2026-12-24T18:00:00+01:00"),
                thought("2026-12-29T08:00:00+01:00"),
                thought("2026-12-28T20:00:00+01:00"),
                thought("2026-12-29T11:00:00+01:00"),
            ),
            now = at("2026-12-29T12:00:00+01:00"),
            zone = berlin,
        )

        assertEquals(listOf("2026-12-29", "2026-12-28", "2026-12-24"), groups.map { it.date.toString() })
        assertEquals(listOf(TODAY, YESTERDAY, OTHER), groups.map { it.kind })
        assertEquals(listOf("2026-12-29T11:00:00+01:00", "2026-12-29T08:00:00+01:00"), groups[0].thoughts.map { it.text })
    }

    @Test
    fun `gleicher Zeitpunkt, der zuletzt gespeicherte steht oben`() {
        val time = "2026-12-29T11:00:00+01:00"
        val groups = groupByDay(listOf(thought(time, id = 1), thought(time, id = 2)), at(time), berlin)
        assertEquals(listOf(2L, 1L), groups.single().thoughts.map { it.id })
    }

    @Test
    fun `Mitternacht trennt die Tage auch bei zwei Minuten Abstand`() {
        val before = "2026-12-28T23:59:00+01:00"
        val after = "2026-12-29T00:01:00+01:00"

        assertEquals(listOf(TODAY to listOf(after), YESTERDAY to listOf(before)), kinds("2026-12-29T00:02:00+01:00", before, after))
        // Eine Minute nach dem Tageswechsel rutscht "heute" auf "gestern", über den Jahreswechsel genauso.
        assertEquals(
            listOf(YESTERDAY to listOf("2026-12-31T23:59:00+01:00")),
            kinds("2027-01-01T00:00:00+01:00", "2026-12-31T23:59:00+01:00"),
        )
    }

    @Test
    fun `Sommerzeit beginnt, der 29 März hat nur 23 Stunden`() {
        // 24 Stunden vor 00:15 ist schon der 28. März, gestern ist aber der 29.
        assertEquals(
            listOf(
                YESTERDAY to listOf("2026-03-29T00:05:00+01:00"),
                OTHER to listOf("2026-03-28T23:30:00+01:00"),
            ),
            kinds("2026-03-30T00:15:00+02:00", "2026-03-28T23:30:00+01:00", "2026-03-29T00:05:00+01:00"),
        )
    }

    @Test
    fun `Sommerzeit endet, der 25 Oktober hat 25 Stunden`() {
        // 00:05 am 25. liegt mehr als 25 Stunden zurück und ist trotzdem gestern.
        // 02:30 gibt es zweimal, die zweite (Winterzeit) ist die neuere.
        assertEquals(
            listOf(
                YESTERDAY to listOf("2026-10-25T02:30:00+01:00", "2026-10-25T02:30:00+02:00", "2026-10-25T00:05:00+02:00"),
            ),
            kinds(
                "2026-10-26T00:15:00+01:00",
                "2026-10-25T00:05:00+02:00", "2026-10-25T02:30:00+01:00", "2026-10-25T02:30:00+02:00",
            ),
        )
    }
}
