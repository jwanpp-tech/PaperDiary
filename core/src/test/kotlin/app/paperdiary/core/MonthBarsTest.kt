package app.paperdiary.core

import app.paperdiary.core.MonthBars.Bar
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

class MonthBarsTest {
    private val month = YearMonth.of(2026, 6)
    private val first = month.atDay(1)
    private fun day(n: Int) = first.plusDays(n - 1L).atStartOfDay()

    @Test fun splitAtSundayAndClipToMonth() {
        val bars = MonthBars.layout(month, first.minusDays(1), 2,
            listOf(day(0) to day(2), day(6) to day(8).plusHours(1), day(30) to day(35)))
        assertEquals(listOf(Bar(0,0,1,1,0), Bar(1,0,6,1,0), Bar(1,1,0,2,0), Bar(2,4,2,1,0)), bars)
    }

    @Test fun exclusiveMidnightOverlapsAndLaneReuse() {
        val events = listOf(day(1) to day(4), day(2) to day(3), day(3) to day(4), day(4) to day(4))
        assertEquals(listOf(Bar(0,0,0,3,0), Bar(1,0,1,1,1), Bar(2,0,2,1,1), Bar(3,0,3,1,0)),
            MonthBars.layout(month, first, 2, events))
        assertEquals(listOf(0,3), MonthBars.layout(month, first, 1, events).map { it.index })
    }
}
