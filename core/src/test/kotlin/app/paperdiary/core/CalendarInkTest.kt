package app.paperdiary.core

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarInkTest {
    private val start = LocalDate.of(2026, 12, 31)
    @Test fun switchingPeriodsAndReturning() {
        for (next in listOf(start.plusDays(1), start.plusWeeks(1), start.plusMonths(1))) {
            val old = CalendarInk.owner("w", start)
            val fresh = CalendarInk.owner("w", next)
            assertFalse(CalendarInk.visible(old, next))
            assertTrue(CalendarInk.visible(fresh, next))
            assertTrue(CalendarInk.visible(old, start))
            assertFalse(CalendarInk.visible(fresh, start))
        }
    }
    @Test fun legacyAndUndated() {
        assertTrue(CalendarInk.visible("w", start))
        assertEquals("w", CalendarInk.owner("w", null))
        assertTrue(CalendarInk.visible("w", null))
    }
    @Test fun duplicateKeepsDateAndLocalFrame() {
        val copied = CalendarInk.remap(CalendarInk.owner("a", start), "b")
        assertEquals("b", CalendarInk.base(copied))
        assertTrue(CalendarInk.visible(copied, start))
        assertFalse(CalendarInk.visible(copied, start.plusDays(1)))
        assertEquals("b", CalendarInk.remap("a", "b"))
    }
}
