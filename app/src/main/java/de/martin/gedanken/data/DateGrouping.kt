package de.martin.gedanken.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class DayKind { TODAY, YESTERDAY, OTHER }

data class DayGroup(val date: LocalDate, val kind: DayKind, val thoughts: List<Thought>)

/** Was die Liste zeigt. [current] ist in Arbeit und steht dann nicht noch einmal unter seinem Tag. */
data class OpenList(val current: Thought?, val groups: List<DayGroup>)

fun openList(thoughts: List<Thought>, now: Instant, zone: ZoneId): OpenList {
    val current = thoughts.filter { it.startedAt != null }.maxByOrNull { it.startedAt!! }
    return OpenList(current, groupByDay(thoughts.filter { it != current }, now, zone))
}

/**
 * Gruppiert nach Kalendertag der Aufnahme, neueste zuerst. Gerechnet wird mit Kalendertagen und nicht mit
 * 24 Stunden, weil Tage bei der Zeitumstellung 23 oder 25 Stunden lang sind.
 */
fun groupByDay(thoughts: List<Thought>, now: Instant, zone: ZoneId): List<DayGroup> {
    val today = now.atZone(zone).toLocalDate()
    return thoughts
        .sortedWith(compareByDescending<Thought> { it.createdAt }.thenByDescending { it.id })
        .groupBy { it.createdAt.atZone(zone).toLocalDate() }
        .map { (date, ofDay) ->
            val kind = when (date) {
                today -> DayKind.TODAY
                today.minusDays(1) -> DayKind.YESTERDAY
                else -> DayKind.OTHER
            }
            DayGroup(date, kind, ofDay)
        }
}
