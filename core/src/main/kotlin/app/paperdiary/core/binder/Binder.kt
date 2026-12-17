package app.paperdiary.core.binder

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** ④-1 / ⑭-2 속지 종류. DB에는 이름(TEXT)으로 저장돼요 → 값은 더하기만 해요. */
enum class PageKind { DIVIDER, MONTHLY, WEEKLY, DAILY, FREE }

/** 다이어리 한 권의 '모양' (DiaryEntity에서 순서 계산에 필요한 것만) */
data class DiarySpec(
    val startMonth: String,     // "2026-12"
    val months: Int,            // 6 또는 12
    val kinds: String = "MW",   // M 먼슬리 · W 위클리 · D 데일리
)

/** ⑭ 직접 넣은 속지 (FREE) */
data class FreePage(val key: String, val title: String, val anchorKey: String, val sortKey: Double)

/**
 * 바인더 속 한 장.
 * group: FREE 속지가 실제로 놓인 묶음의 앞 기준 열쇠 (앞 속지가 사라졌으면 TAIL)
 */
data class Leaf(
    val kind: PageKind,
    val key: String,
    val label: String,
    val group: String? = null,
    val sortKey: Double = 0.0,
) {
    val isFree get() = kind == PageKind.FREE
    val isLegacy get() = key.startsWith(LEGACY_PREFIX)
    /** 날짜 속지·칸막이 열쇠의 날짜 부분 */
    val dateText get() = key.drop(1)

    companion object {
        const val LEGACY_PREFIX = "L"
        const val FREE_PREFIX = "F"
    }
}

object Labels {
    private val DOW = listOf("월", "화", "수", "목", "금", "토", "일")
    fun week(first: LocalDate): String {
        val last = first.plusDays(6)
        return "${first.monthValue}/${first.dayOfMonth} ~ ${last.monthValue}/${last.dayOfMonth}"
    }
    fun day(d: LocalDate) = "${d.monthValue}/${d.dayOfMonth} (${DOW[d.dayOfWeek.value - 1]})"
}

/** DESIGN.md §6-4 week_start 값(1~7, ISO 요일) → 요일. 없거나 범위 밖이면 월요일 */
fun weekStartFromMeta(v: Long?): DayOfWeek = v?.takeIf { it in 1L..7L }?.let { DayOfWeek.of(it.toInt()) } ?: DayOfWeek.MONDAY

/** d가 들어 있는 주의 첫날 (start 요일 기준). 예전 mondayOf(d) = weekStartOf(d, MONDAY) */
fun weekStartOf(d: LocalDate, start: DayOfWeek): LocalDate = d.with(TemporalAdjusters.previousOrSame(start))

/** 주 첫날부터 7일의 요일 순서 (해빗·무드 머리줄) */
fun weekDays(start: DayOfWeek): List<DayOfWeek> = (0L..6L).map { start.plus(it) }

/**
 * ④-3 + ⑭-3 바인더 순서. 속지는 계산만 하고, DB 행은 처음 열 때 생겨요 (④-4).
 *
 * - 주는 weekStart(§6-4 week_start, 기본 월요일)부터 7일
 * - 두 달에 걸친 주는 **주 가운데 날(4번째 날)이 있는 달**에만 한 장 (월요일 시작이면 목요일 = ISO 규칙)
 * - 첫 달 앞쪽·마지막 달 뒤쪽 주도 품어서 기간 안 날짜가 빠지지 않아요
 * - FREE 속지는 anchorKey 뒤에 sortKey 순으로. 앞 속지가 없어지면 맨 뒤(TAIL 묶음)로 가요
 * - 위클리 열쇠는 "W<주 첫날>"이라 week_start를 바꾸면 열쇠도 바뀌어요 (DESIGN.md §6-4 주의)
 */
fun spineOf(
    d: DiarySpec,
    inserted: Set<String>,
    legacy: List<String>,
    free: List<FreePage> = emptyList(),
    weekStart: DayOfWeek = DayOfWeek.MONDAY,
): List<Leaf> {
    val dated = buildList {
        val start = YearMonth.parse(d.startMonth)
        for (i in 0 until d.months) {
            val ym = start.plusMonths(i.toLong())
            add(Leaf(PageKind.DIVIDER, "V$ym", "${ym.monthValue}월"))
            if ('M' in d.kinds) add(Leaf(PageKind.MONTHLY, "M$ym", "${ym.monthValue}월 먼슬리"))
            var first = weekStartOf(ym.atDay(1), weekStart)
            while (first <= ym.atEndOfMonth()) {
                val mid = first.plusDays(3)
                val mine = YearMonth.from(mid) == ym ||
                    (i == 0 && mid < ym.atDay(1)) ||
                    (i == d.months - 1 && mid > ym.atEndOfMonth())
                if (mine) {
                    if ('W' in d.kinds) add(Leaf(PageKind.WEEKLY, "W$first", Labels.week(first)))
                    for (k in 0L..6L) {
                        val day = first.plusDays(k)
                        if ('D' in d.kinds || "D$day" in inserted) add(Leaf(PageKind.DAILY, "D$day", Labels.day(day)))
                    }
                }
                first = first.plusWeeks(1)
            }
        }
        legacy.forEach { add(Leaf(PageKind.DAILY, it, "이전 속지")) }
    }

    val anchors = dated.mapTo(HashSet()) { it.key }
    val byGroup = free
        .map { f -> f to (if (f.anchorKey == Ordering.HEAD || f.anchorKey in anchors) f.anchorKey else Ordering.TAIL) }
        .groupBy({ it.second }, { (f, g) -> Leaf(PageKind.FREE, f.key, f.title, g, f.sortKey) })
        .mapValues { (_, v) -> v.sortedWith(compareBy({ it.sortKey }, { it.key })) }

    return buildList {
        addAll(byGroup[Ordering.HEAD].orEmpty())
        for (leaf in dated) { add(leaf); addAll(byGroup[leaf.key].orEmpty()) }
        addAll(byGroup[Ordering.TAIL].orEmpty())
    }
}

/** ④-5 오늘 탭: 보던 속지 종류 그대로. (자리, 쪽지) */
fun todayTarget(current: PageKind, today: LocalDate, spine: List<Leaf>, weekStart: DayOfWeek = DayOfWeek.MONDAY): Pair<Int?, String?> {
    val week = "W" + weekStartOf(today, weekStart)
    val want = when (current) {
        PageKind.DAILY -> "D$today"
        PageKind.WEEKLY -> week
        else -> "M" + YearMonth.from(today)
    }
    val i = spine.indexOfFirst { it.key == want }
    if (i >= 0) return i to null
    val w = spine.indexOfFirst { it.key == week }
    return when {
        current == PageKind.DAILY && w >= 0 -> w to Notes.NO_DAILY_TODAY
        w >= 0 -> w to null
        else -> null to Notes.OUT_OF_RANGE
    }
}

object Notes {
    const val NO_DAILY_TODAY = "오늘 데일리가 없어요 · 끼우기"
    const val OUT_OF_RANGE = "이 다이어리 기간 밖이에요"
}

/** ⑭-2′ 자리 = (앞 기준 열쇠, 사이값). renumber가 있으면 같은 트랜잭션에서 그 열쇠들의 sortKey도 바꿔요. */
data class Placement(val anchorKey: String, val sortKey: Double, val renumber: Map<String, Double> = emptyMap())

object Ordering {
    const val HEAD = "^HEAD"
    const val TAIL = "\$TAIL"
    const val MIN_GAP = 1e-9

    fun between(prev: Double?, next: Double?): Double = when {
        prev == null && next == null -> 1.0
        prev == null -> next!! - 1.0
        next == null -> prev + 1.0
        else -> (prev + next) / 2
    }

    /** X 뒤에 */
    fun after(spine: List<Leaf>, i: Int): Placement {
        val x = spine[i]
        val group = if (x.isFree) x.group!! else x.key
        return place(spine, group, afterKey = if (x.isFree) x.key else null)
    }

    /** X 앞에. 날짜 속지 앞이면 "바로 앞 날짜 속지 묶음의 맨 끝" */
    fun before(spine: List<Leaf>, i: Int): Placement {
        val x = spine[i]
        if (x.isFree) {
            val prev = spine.getOrNull(i - 1)?.takeIf { it.isFree && it.group == x.group }
            return place(spine, x.group!!, afterKey = prev?.key)
        }
        val prevDated = (i - 1 downTo 0).firstOrNull { !spine[it].isFree }?.let { spine[it].key } ?: HEAD
        return place(spine, prevDated, afterKey = lastOf(spine, prevDated))
    }

    fun head(spine: List<Leaf>) = place(spine, HEAD, afterKey = null)
    fun tail(spine: List<Leaf>) = place(spine, TAIL, afterKey = lastOf(spine, TAIL))

    /** 이 달 끝: 다음 칸막이 바로 앞. 마지막 달이면 날짜 속지 맨 끝 */
    fun monthEnd(spine: List<Leaf>, i: Int): Placement {
        val nextDivider = (i + 1 until spine.size).firstOrNull { spine[it].kind == PageKind.DIVIDER }
        if (nextDivider != null) return before(spine, nextDivider)
        val lastDated = spine.indexOfLast { !it.isFree && !it.isLegacy }
        return if (lastDated >= 0) place(spine, spine[lastDated].key, lastOf(spine, spine[lastDated].key)) else tail(spine)
    }

    private fun lastOf(spine: List<Leaf>, group: String) = spine.lastOrNull { it.isFree && it.group == group }?.key

    /** group 묶음 안에서 afterKey 바로 뒤(null이면 묶음 맨 앞)에 넣을 자리 */
    private fun place(spine: List<Leaf>, group: String, afterKey: String?): Placement {
        val members = spine.filter { it.isFree && it.group == group }
        val pos = if (afterKey == null) 0 else members.indexOfFirst { it.key == afterKey } + 1
        val prev = members.getOrNull(pos - 1)?.sortKey
        val next = members.getOrNull(pos)?.sortKey
        if (prev != null && next != null && next - prev < MIN_GAP) {
            // 다시 번호 매기기: 1.0, 2.0, … (새 속지 자리도 하나 비워 둬요)
            val renumber = LinkedHashMap<String, Double>()
            members.forEachIndexed { idx, m -> renumber[m.key] = (if (idx < pos) idx + 1 else idx + 2).toDouble() }
            return Placement(group, (pos + 1).toDouble(), renumber)
        }
        return Placement(group, between(prev, next))
    }
}
