package app.paperdiary.core

import app.paperdiary.core.binder.weekStartFromMeta
import app.paperdiary.core.binder.weekStartOf
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** DESIGN.md §6-4 week_start (MetaEntity 1~7, ISO 요일) */
class WeekStartTest {
    @Test fun missing_or_bad_value_is_monday() {
        assertEquals(DayOfWeek.MONDAY, weekStartFromMeta(null))
        assertEquals(DayOfWeek.MONDAY, weekStartFromMeta(0))
        assertEquals(DayOfWeek.MONDAY, weekStartFromMeta(8))
    }

    @Test fun iso_values() {
        assertEquals(DayOfWeek.MONDAY, weekStartFromMeta(1))
        assertEquals(DayOfWeek.SUNDAY, weekStartFromMeta(7))
    }

    @Test fun week_start_of_date() {
        val wed = LocalDate.of(2026, 12, 16)
        assertEquals(LocalDate.of(2026, 12, 14), weekStartOf(wed, DayOfWeek.MONDAY))
        assertEquals(LocalDate.of(2026, 12, 13), weekStartOf(wed, DayOfWeek.SUNDAY))
        assertEquals(wed, weekStartOf(wed, DayOfWeek.WEDNESDAY))
    }
}
