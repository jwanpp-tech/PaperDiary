package app.paperdiary.core.weekly

import app.paperdiary.core.db.ExpenseState

/** DESIGN.md §6-2 · §6-3 위클리 블록 규칙 (화면·저장이 같은 값을 써요) */
object WeeklyRules {
    /** §6-4 mood.level 1~5. DB에는 막는 조건이 없어서 화면·Repository가 이 범위를 지켜요 */
    val MOOD_LEVELS = 1..5

    /** §6-2 해빗은 M 블록 하나에 최대 5줄 (숨긴 해빗은 세지 않아요) */
    const val MAX_HABITS = 5

    fun isValidMood(level: Int) = level in MOOD_LEVELS
}

/**
 * §3 · §3-2 위클리 올인원 날짜 줄 칸 폭.
 * 제안값 9·38·26·11·17 (합 101%)을 100%로 정규화해요.
 */
object WeeklyLayout {
    val RAW = listOf(9f, 38f, 26f, 11f, 17f)
    val COLS: List<Float> = RAW.map { it / RAW.sum() }
    val LABELS = listOf("날짜", "일정·할 일", "자유 필기", "식단", "지출")
    const val DATE = 0; const val PLAN = 1; const val FREE = 2; const val MEAL = 3; const val SPEND = 4

    /** 좌 3일 · 우 4일 */
    val LEFT_DAYS = 0..2
    val RIGHT_DAYS = 3..6

    /** 필기 칸(일정·할 일 + 자유 필기)이 날짜 줄 폭에서 차지하는 몫 */
    val WRITING_SHARE get() = COLS[PLAN] + COLS[FREE]

    /** 칸 경계 x (0, …, width) — 6개 */
    fun edges(width: Float): List<Float> = COLS.runningFold(0f) { acc, c -> acc + c * width }
}

/** §6-2 주간 회고 칸 모양. MetaEntity 'retro_style' = 0 자유형 / 1 KPT (행이 없으면 자유형) */
enum class RetroStyle(val meta: Long, val label: String) {
    FREE(0, "자유형"), KPT(1, "KPT");

    companion object {
        fun fromMeta(v: Long?): RetroStyle = entries.firstOrNull { it.meta == v } ?: FREE
        /** KPT 안내선: Keep · Problem · Try (배경에만 그리고 필기와 따로예요) */
        val KPT_ROWS = listOf("K" to "Keep", "P" to "Problem", "T" to "Try")
    }
}

/** §6-3 주간 지출 합계 한 줄 */
data class ExpenseSummary(
    val total: Long,            // state != NEEDS_CHECK 인 금액의 합 (RECOGNIZED + CONFIRMED)
    val unconfirmed: Int,       // RECOGNIZED 건수 → "미확정 n건 포함"
    val needsCheck: Int,        // NEEDS_CHECK 건수 → "확인 필요 n건 제외"
) {
    /** "예상 주간 합계"(미확정 있음) / "주간 합계" */
    val isEstimate get() = unconfirmed > 0

    companion object {
        fun of(rows: List<Pair<Long?, ExpenseState>>): ExpenseSummary = ExpenseSummary(
            total = rows.filter { it.second != ExpenseState.NEEDS_CHECK }.sumOf { it.first ?: 0L },
            unconfirmed = rows.count { it.second == ExpenseState.RECOGNIZED },
            needsCheck = rows.count { it.second == ExpenseState.NEEDS_CHECK },
        )
    }
}

object ExpenseInk {
    private val token = Regex("""[0-9][0-9,.]*[천만]?원?""")
    fun parse(text: String): Pair<Long?, ExpenseState> {
        val check = null to ExpenseState.NEEDS_CHECK
        if (text.any { it in "-−환불" }) return check
        val matches = token.findAll(text.replace(Regex("""\s+(?=[천만원])"""), "")).toList()
        val raw = matches.lastOrNull()?.value?.removeSuffix("원") ?: return check
        val scale = when (raw.last()) { '천' -> 3; '만' -> 4; else -> 0 }
        val number = if (scale > 0) raw.dropLast(1) else raw
        if (!number.matches(Regex("""(?:\d+|\d{1,3}(?:,\d{3})+)(?:\.\d+)?""")) ||
            (scale == 0 && '.' in number)) return check
        val amount = runCatching { number.replace(",", "").toBigDecimal().movePointRight(scale).longValueExact() }.getOrNull() ?: return check
        return amount to if (matches.size == 1) ExpenseState.RECOGNIZED else ExpenseState.NEEDS_CHECK
    }
}
