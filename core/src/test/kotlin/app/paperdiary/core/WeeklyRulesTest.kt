package app.paperdiary.core

import app.paperdiary.core.db.ExpenseState.CONFIRMED
import app.paperdiary.core.db.ExpenseState.NEEDS_CHECK
import app.paperdiary.core.db.ExpenseState.RECOGNIZED
import app.paperdiary.core.template.BuiltinTemplates
import app.paperdiary.core.weekly.ExpenseSummary
import app.paperdiary.core.weekly.RetroStyle
import app.paperdiary.core.weekly.WeeklyLayout
import app.paperdiary.core.weekly.WeeklyRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** DESIGN.md §6-3 합계 · §6-4 mood 범위 */
class WeeklyRulesTest {
    @Test fun mixedAmounts() {
        for ((text, value) in mapOf("칠천" to 7000L, "칠천원" to 7000L, "만오천" to 15000L,
            "삼만 이천오백" to 32500L, "천이백원" to 1200L, "3만5천" to 35000L, "일십" to 10L))
            assertEquals(value to RECOGNIZED, app.paperdiary.core.weekly.ExpenseInk.parse(text))
    }

    @Test fun uncertainCandidatesStayOutOfTotal() {
        val ink = app.paperdiary.core.weekly.ExpenseInk
        assertEquals(7000L to RECOGNIZED, ink.choose(listOf("?", "칠천원", "7000")))
        assertEquals(7000L to NEEDS_CHECK, ink.choose(listOf("0", "700", "7000")))
        for (s in listOf("0", "백천", "만만", "칠칠천", "환불 칠천"))
            assertEquals(NEEDS_CHECK, ink.choose(listOf(s)).second)
    }

    @Test fun newInkImmediatelyChangesWeeklyTotal() {
        val rows = mutableListOf<Pair<Long?, app.paperdiary.core.db.ExpenseState>>(100L to CONFIRMED)
        for (s in listOf("4500", "4,500", "4500원", "4.5천", "1만", "-500", "2개 3000", "메모", "1.5"))
            rows += app.paperdiary.core.weekly.ExpenseInk.parse(s)
        val result = ExpenseSummary.of(rows)
        assertEquals(28100L, result.total)
        assertEquals(5, result.unconfirmed)
        assertEquals(4, result.needsCheck)
    }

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

    @Test fun column_widths_are_normalized_to_100() {   // §3-2 합 101% → 100%
        assertEquals(1f, WeeklyLayout.COLS.sum(), 1e-5f)
        val e = WeeklyLayout.edges(132f)
        assertEquals(5, e.size); assertEquals(0f, e.first(), 0f); assertEquals(132f, e.last(), 1e-3f)
        assertEquals(64f / 101f, WeeklyLayout.WRITING_SHARE, 1e-5f)
        assertEquals(7, WeeklyLayout.LEFT_DAYS.count() + WeeklyLayout.RIGHT_DAYS.count())   // 좌 3일 · 우 4일
    }

    @Test fun mergedWritingKeepsOldExpenseBoundsAndAmounts() {
        val grid = app.paperdiary.core.geom.Grid
        val width = grid.box(0, 0, 4, 4).width
        val old = listOf(9f, 38f, 26f, 11f, 17f).runningFold(0f) { x, n -> x + n / 101f * width }
        val edges = WeeklyLayout.edges(width)
        assertEquals(listOf(old[0], old[1], old[3], old[4], old[5]), edges)
        assertEquals(listOf("날짜", "일정 · 할 일", "식단", "지출"), WeeklyLayout.LABELS)
        val stored = listOf(old[3] + 1 to 900L, old[4] to 3500L, width - 1 to 7000L)
        val amounts = stored.filter { (x, _) ->
            grid.insideWidget(app.paperdiary.core.geom.Pt(x, 10f), width, 120f) && x >= edges[WeeklyLayout.SPEND]
        }.map { it.second to CONFIRMED }
        assertEquals(10500L, ExpenseSummary.of(amounts).total)
        assertFalse(grid.insideWidget(app.paperdiary.core.geom.Pt(width - .2f, 10f), width, 120f))
    }

    @Test fun retro_style_defaults_to_free() {
        assertEquals(RetroStyle.FREE, RetroStyle.fromMeta(null))
        assertEquals(RetroStyle.FREE, RetroStyle.fromMeta(9))
        assertEquals(RetroStyle.KPT, RetroStyle.fromMeta(1))
        assertEquals(listOf("K", "P", "T"), RetroStyle.KPT_ROWS.map { it.first })
    }

    @Test fun weekly_template_has_two_pages_with_blocks() {
        val t = BuiltinTemplates.byId("weekly_all")!!
        assertEquals(setOf("WEEK_ROWS_L", "CHECKLIST", "WISHLIST"), t.layout.widgets.map { it.type }.toSet())
        assertEquals(setOf("WEEK_ROWS_R", "HABIT_WEEK", "MOOD_WEEK", "RETRO"), t.second!!.widgets.map { it.type }.toSet())
        for (page in listOf(t.layout, t.second!!)) {                 // 4 × 6 칸 안, 겹치지 않기
            val cells = page.widgets.flatMap { s -> (s.col until s.col + s.spanW).flatMap { c -> (s.row until s.row + s.spanH).map { r -> c to r } } }
            assertTrue(cells.all { (c, r) -> c in 0..3 && r in 0..5 })
            assertEquals(cells.size, cells.toSet().size)
        }
        assertEquals(4, t.second!!.widgets.first { it.type == "HABIT_WEEK" }.spanW)   // M = 전체 폭
        assertEquals(2, t.second!!.widgets.first { it.type == "RETRO" }.spanW)        // S = 폭 1/2
    }

    @Test fun mood_levels_are_one_to_five() {
        assertFalse(WeeklyRules.isValidMood(0))
        assertTrue((1..5).all(WeeklyRules::isValidMood))
        assertFalse(WeeklyRules.isValidMood(6))
    }
}
