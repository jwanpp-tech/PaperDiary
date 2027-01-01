package app.paperdiary.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

object DayBlocks {
    data class Event(val title: String, val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean, val color: Int)
    data class Band(val event: Event, val from: Int, val until: Int, val lane: Int)
    data class Day(val headers: List<String>, val extra: Int, val bands: List<Band>)

    fun layout(date: LocalDate, events: List<Event>, allowed: Boolean): Day {
        if (!allowed) return Day(emptyList(), 0, emptyList())
        val start = date.atStartOfDay()
        val end = start.plusDays(1)
        val active = events.filter { it.start < end && it.end > start && it.end > it.start }.sortedBy { it.start }
        val titles = active.filter { it.allDay }.map { it.title }
        val ends = mutableListOf<Int>()
        val bands = active.filterNot { it.allDay }.map {
            val from = ChronoUnit.MINUTES.between(start, maxOf(start, it.start)).toInt()
            val until = ChronoUnit.MINUTES.between(start, minOf(end, it.end)).toInt().coerceAtLeast(from + 1)
            val lane = ends.indexOfFirst { stop -> stop <= from }.let { i -> if (i < 0) ends.size else i }
            if (lane == ends.size) ends.add(until) else ends[lane] = until
            Band(it, from, until, lane)
        }
        return Day(titles.take(3), (titles.size - 3).coerceAtLeast(0), bands)
    }
}
