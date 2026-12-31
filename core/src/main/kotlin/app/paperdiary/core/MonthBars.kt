package app.paperdiary.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit.DAYS

object MonthBars {
    const val KEY = "month_bars"
    fun enabled(value: Long?) = value == 1L
    fun encode(enabled: Boolean) = if (enabled) 1L else 0L

    data class Bar(val index: Int, val week: Int, val column: Int, val span: Int, val lane: Int)

    // CalendarSource supplies events in start order. End times are exclusive.
    fun layout(month: YearMonth, first: LocalDate, rows: Int,
               events: List<Pair<LocalDateTime, LocalDateTime>>): List<Bar> = buildList {
        val next = Array(6) { IntArray(rows) }
        events.forEachIndexed { index, (start, end) ->
            var date = maxOf(start.toLocalDate(), month.atDay(1))
            val last = minOf(if (end > start) end.minusNanos(1).toLocalDate() else start.toLocalDate(),
                month.atEndOfMonth())
            while (date <= last) {
                val offset = DAYS.between(first, date).toInt()
                val week = offset / 7
                val column = offset % 7
                val span = minOf(7 - column, DAYS.between(date, last).toInt() + 1)
                val lane = next[week].indexOfFirst { it <= column }
                if (lane >= 0) {
                    add(Bar(index, week, column, span, lane))
                    next[week][lane] = column + span
                }
                date = date.plusDays(span.toLong())
            }
        }
    }
}
