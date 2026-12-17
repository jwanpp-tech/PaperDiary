package app.paperdiary.core

import app.paperdiary.core.db.ExpenseState.CONFIRMED
import app.paperdiary.core.db.ExpenseState.NEEDS_CHECK
import app.paperdiary.core.db.ExpenseState.RECOGNIZED
import app.paperdiary.core.weekly.ExpenseSummary
import app.paperdiary.core.weekly.WeeklyRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** DESIGN.md §6-3 합계 · §6-4 mood 범위 */
class WeeklyRulesTest {
    @Test fun needs_check_is_left_out_and_recognized_is_counted() {   // §7-2
        val s = ExpenseSummary.of(listOf(4500L to RECOGNIZED, 9000L to CONFIRMED, 3000L to NEEDS_CHECK, null to NEEDS_CHECK))
        assertEquals(13500L, s.total)
        assertEquals(1, s.unconfirmed)
        assertEquals(2, s.needsCheck)
        assertTrue(s.isEstimate)
    }

    @Test fun all_confirmed_is_plain_total() {
        val s = ExpenseSummary.of(listOf(1000L to CONFIRMED))
        assertFalse(s.isEstimate)
        assertEquals(ExpenseSummary(0, 0, 0), ExpenseSummary.of(emptyList()))
    }

    @Test fun mood_levels_are_one_to_five() {
        assertFalse(WeeklyRules.isValidMood(0))
        assertTrue((1..5).all(WeeklyRules::isValidMood))
        assertFalse(WeeklyRules.isValidMood(6))
    }
}
