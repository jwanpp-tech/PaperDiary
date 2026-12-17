package app.paperdiary.core

import app.paperdiary.core.binder.DiarySpec
import app.paperdiary.core.binder.FreePage
import app.paperdiary.core.binder.Leaf
import app.paperdiary.core.binder.Notes
import app.paperdiary.core.binder.Ordering
import app.paperdiary.core.binder.PageKind
import app.paperdiary.core.binder.Placement
import app.paperdiary.core.binder.spineOf
import app.paperdiary.core.binder.todayTarget
import app.paperdiary.core.binder.weekDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class BinderTest {
    private val dec = DiarySpec("2026-12", 12, "MW")

    @Test fun week_across_months_belongs_to_thursday_month() {   // 33
        val s = spineOf(dec, emptySet(), emptyList())
        val i = s.indexOfFirst { it.key == "W2026-11-30" }
        val decDivider = s.indexOfFirst { it.key == "V2026-12" }
        val janDivider = s.indexOfFirst { it.key == "V2027-01" }
        assertTrue(i in decDivider..janDivider)
    }

    @Test fun sunday_start_makes_sunday_weeks() {   // DESIGN.md §6-4 week_start = 7
        val s = spineOf(dec, emptySet(), emptyList(), weekStart = DayOfWeek.SUNDAY)
        val weeks = s.filter { it.kind == PageKind.WEEKLY }
        assertTrue(weeks.all { LocalDate.parse(it.dateText).dayOfWeek == DayOfWeek.SUNDAY })
        assertEquals(weeks.size, weeks.map { it.key }.toSet().size)
        // 11/29(일)~12/5: 가운데 날 12/2가 12월 → 12월 칸막이 뒤
        val i = s.indexOfFirst { it.key == "W2026-11-29" }
        assertTrue(i > s.indexOfFirst { it.key == "V2026-12" } && i < s.indexOfFirst { it.key == "V2027-01" })
        var d = LocalDate.parse("2026-11-29")
        while (d < LocalDate.parse("2027-11-28")) { assertTrue("W$d", weeks.any { it.key == "W$d" }); d = d.plusWeeks(1) }
        assertEquals("11/29 ~ 12/5", weeks.first { it.key == "W2026-11-29" }.label)
    }

    @Test fun today_target_uses_week_start() {
        val s = spineOf(dec, emptySet(), emptyList(), weekStart = DayOfWeek.SUNDAY)
        val wed = LocalDate.parse("2026-12-16")
        assertEquals("W2026-12-13", s[todayTarget(PageKind.WEEKLY, wed, s, DayOfWeek.SUNDAY).first!!].key)
        val mon = spineOf(dec, emptySet(), emptyList())
        assertEquals("W2026-12-14", mon[todayTarget(PageKind.WEEKLY, wed, mon).first!!].key)   // 기본은 월요일 그대로
    }

    @Test fun week_days_start_from_week_start() {
        assertEquals(DayOfWeek.SUNDAY, weekDays(DayOfWeek.SUNDAY).first())
        assertEquals(DayOfWeek.SATURDAY, weekDays(DayOfWeek.SUNDAY).last())
        assertEquals(DayOfWeek.entries.toList(), weekDays(DayOfWeek.MONDAY))
    }

    @Test fun first_month_keeps_leading_week() {   // 33: 시작 달 앞쪽 날짜가 빠지지 않음
        val jan = spineOf(DiarySpec("2027-01", 6, "MW"), emptySet(), emptyList())
        assertTrue(jan.any { it.key == "W2026-12-28" })   // 목요일 12/31 이지만 첫 달이라 품어요
    }

    @Test fun every_week_appears_exactly_once() {   // 39
        val s = spineOf(dec, emptySet(), emptyList())
        val weeks = s.filter { it.kind == PageKind.WEEKLY }.map { it.key }
        assertEquals(weeks.size, weeks.toSet().size)
        var d = LocalDate.parse("2026-11-30")
        while (d < LocalDate.parse("2027-11-29")) { assertTrue("W$d", "W$d" in weeks); d = d.plusWeeks(1) }
    }

    @Test fun inserted_daily_goes_right_after_its_weekly() {   // 34
        val s = spineOf(dec, setOf("D2026-12-09"), emptyList())
        val w = s.indexOfFirst { it.key == "W2026-12-07" }
        assertEquals("D2026-12-09", s[w + 1].key)
    }

    @Test fun legacy_pages_come_last() {   // 38
        val s = spineOf(dec, emptySet(), listOf("Lp1"))
        assertEquals("Lp1", s.last().key)
    }

    private fun free(vararg f: FreePage) = spineOf(dec, emptySet(), emptyList(), f.toList())
    private fun apply(list: MutableList<FreePage>, key: String, p: Placement) {
        p.renumber.forEach { (k, v) -> val i = list.indexOfFirst { it.key == k }; list[i] = list[i].copy(sortKey = v) }
        list += FreePage(key, key, p.anchorKey, p.sortKey)
    }

    @Test fun insert_between_two_free_pages() {   // 83
        val pages = mutableListOf(FreePage("FA", "A", "W2026-12-07", 1.0), FreePage("FB", "B", "W2026-12-07", 2.0))
        val s = free(*pages.toTypedArray())
        apply(pages, "FC", Ordering.before(s, s.indexOfFirst { it.key == "FB" }))
        val s2 = free(*pages.toTypedArray())
        val w = s2.indexOfFirst { it.key == "W2026-12-07" }
        assertEquals(listOf("FA", "FC", "FB"), s2.subList(w + 1, w + 4).map { it.key })
    }

    @Test fun after_dated_leaf_is_immediately_after() {
        val pages = mutableListOf(FreePage("FA", "A", "W2026-12-07", 1.0))
        val s = free(*pages.toTypedArray())
        apply(pages, "FN", Ordering.after(s, s.indexOfFirst { it.key == "W2026-12-07" }))
        val s2 = free(*pages.toTypedArray())
        val w = s2.indexOfFirst { it.key == "W2026-12-07" }
        assertEquals(listOf("FN", "FA"), s2.subList(w + 1, w + 3).map { it.key })
    }

    @Test fun before_dated_leaf_goes_to_end_of_previous_group() {   // 84
        val pages = mutableListOf(FreePage("FA", "A", "W2026-11-30", 1.0))
        val s = free(*pages.toTypedArray())
        val p = Ordering.before(s, s.indexOfFirst { it.key == "W2026-12-07" })
        assertEquals("W2026-11-30", p.anchorKey)
        apply(pages, "FN", p)
        val s2 = free(*pages.toTypedArray())
        val w = s2.indexOfFirst { it.key == "W2026-12-07" }
        assertEquals(listOf("FA", "FN"), s2.subList(w - 2, w).map { it.key })
    }

    @Test fun head_and_tail_stay_put() {   // 85
        val pages = mutableListOf<FreePage>()
        apply(pages, "FH", Ordering.head(free()))
        apply(pages, "FT", Ordering.tail(free(*pages.toTypedArray())))
        val longer = spineOf(DiarySpec("2026-12", 6, "MWD"), emptySet(), emptyList(), pages)
        assertEquals("FH", longer.first().key); assertEquals("FT", longer.last().key)
    }

    @Test fun sixty_inserts_in_same_gap_renumber_and_keep_order() {   // 86
        val pages = mutableListOf(FreePage("FA", "A", "W2026-12-07", 1.0), FreePage("FB", "B", "W2026-12-07", 2.0))
        repeat(60) { n ->
            val s = free(*pages.toTypedArray())
            apply(pages, "F%02d".format(n), Ordering.before(s, s.indexOfFirst { it.key == "FB" }))
        }
        val s = free(*pages.toTypedArray())
        val w = s.indexOfFirst { it.key == "W2026-12-07" }
        val got = s.subList(w + 1, w + 63).map { it.key }
        assertEquals(listOf("FA") + (0 until 60).map { "F%02d".format(it) } + "FB", got)
        assertTrue(pages.any { it.sortKey == 1.0 } )
    }

    @Test fun orphan_free_page_moves_to_end_not_lost() {   // 79
        val s = spineOf(DiarySpec("2026-12", 1, "MW"), emptySet(), emptyList(), listOf(FreePage("FX", "X", "W2027-05-03", 1.0)))
        assertEquals("FX", s.last().key)
    }

    @Test fun month_end_goes_before_next_divider() {
        val s = free()
        val p = Ordering.monthEnd(s, s.indexOfFirst { it.key == "W2026-12-07" })
        val beforeJan = s[s.indexOfFirst { it.key == "V2027-01" } - 1]
        assertEquals(beforeJan.key, p.anchorKey)
    }

    @Test fun today_tab_rules() {   // 36
        val s = spineOf(dec, emptySet(), emptyList())
        val today = LocalDate.parse("2026-12-09")
        val (i, note) = todayTarget(PageKind.DAILY, today, s)
        assertEquals("W2026-12-07", s[i!!].key); assertEquals(Notes.NO_DAILY_TODAY, note)
        assertEquals("M2026-12", s[todayTarget(PageKind.MONTHLY, today, s).first!!].key)
        assertEquals(null to Notes.OUT_OF_RANGE, todayTarget(PageKind.WEEKLY, LocalDate.parse("2030-01-01"), s))
        val withDaily = spineOf(dec, setOf("D2026-12-09"), emptyList())
        assertEquals("D2026-12-09", withDaily[todayTarget(PageKind.DAILY, today, withDaily).first!!].key)
    }

    @Test fun page_ids_are_computable() {
        val leaf = Leaf(PageKind.WEEKLY, "W2026-12-07", "")
        assertEquals("2026-12-07", leaf.dateText)
        assertTrue(Leaf(PageKind.DAILY, "Lp1", "").isLegacy)
    }
}
