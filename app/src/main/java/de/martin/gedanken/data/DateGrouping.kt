package de.martin.gedanken.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class DayKind { TODAY, YESTERDAY, OTHER }

data class DayGroup(val date: LocalDate, val kind: DayKind, val thoughts: List<Thought>)

/** Was die Liste zeigt. [current] ist in Arbeit und steht dann nicht noch einmal unter seinem Tag. */
data class OpenList(val current: Thought?, val groups: List<DayGroup>)

fun openList(thoughts: List<Thought>, now: Instant, zone: ZoneId): OpenList {
    val current = thoughts.filter { it.startedAt != null }.maxByOrNull { it.startedAt!! }
    return OpenList(current, groupByDay(thoughts.filter { it != current }, now, zone))
}

/** Was diese Woche abgehakt wurde, ab Montag und nach dem Tag des Abhakens. */
data class Review(val today: Int, val week: Int, val groups: List<DayGroup>)

fun review(done: List<Thought>, now: Instant, zone: ZoneId): Review {
    val today = now.atZone(zone).toLocalDate()
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val groups = groupByDay(done, now, zone) { it.doneAt!! }.filter { it.date >= monday }
    return Review(
        today = groups.filter { it.kind == DayKind.TODAY }.sumOf { it.thoughts.size },
        week = groups.sumOf { it.thoughts.size },
        groups,
    )
}

/**
 * Gruppiert nach Kalendertag, sonst dem der Aufnahme, neueste zuerst. Gerechnet wird mit Kalendertagen und nicht mit
 * 24 Stunden, weil Tage bei der Zeitumstellung 23 oder 25 Stunden lang sind.
 */
fun groupByDay(
    thoughts: List<Thought>,
    now: Instant,
    zone: ZoneId,
    time: (Thought) -> Instant = Thought::createdAt,
): List<DayGroup> {
    val today = now.atZone(zone).toLocalDate()
    return thoughts
        .sortedWith(compareByDescending(time).thenByDescending { it.id })
        .groupBy { time(it).atZone(zone).toLocalDate() }
        .map { (date, ofDay) ->
            val kind = when (date) {
                today -> DayKind.TODAY
                today.minusDays(1) -> DayKind.YESTERDAY
                else -> DayKind.OTHER
            }
            DayGroup(date, kind, ofDay)
        }
}
