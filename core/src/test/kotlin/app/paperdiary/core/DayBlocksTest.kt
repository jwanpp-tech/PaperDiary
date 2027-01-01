package app.paperdiary.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class DayBlocksTest {
    private val date = LocalDate.of(2027, 1, 1)
    private val start = date.atStartOfDay()
    private fun event(a: Long, b: Long, all: Boolean = false) =
        DayBlocks.Event("event", start.plusMinutes(a), start.plusMinutes(b), all, 0)

    @Test fun noAccessOrEmpty() {
        val empty = DayBlocks.Day(emptyList(), 0, emptyList())
        assertEquals(empty, DayBlocks.layout(date, emptyList(), true))
        assertEquals(empty, DayBlocks.layout(date, listOf(event(0, 60), event(0, 1440, true)), false))
    }

    @Test fun allDayOverflowAndExclusiveEnd() {
        val day = DayBlocks.layout(date, List(7) { event(0, 1440, true) } + event(-1440, 0, true), true)
        assertEquals(3, day.headers.size)
        assertEquals(4, day.extra)
        assertEquals(0, day.bands.size)
    }

    @Test fun midnightAndOverlap() {
        val day = DayBlocks.layout(date, listOf(event(-60, 30), event(15, 75), event(1410, 1470), event(1440, 1500)), true)
        assertEquals(listOf(0 to 30, 15 to 75, 1410 to 1440), day.bands.map { it.from to it.until })
        assertEquals(listOf(0, 1, 0), day.bands.map { it.lane })
    }
}
