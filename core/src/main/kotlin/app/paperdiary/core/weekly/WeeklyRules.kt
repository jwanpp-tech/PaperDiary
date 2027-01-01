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
    private val original = listOf(9f, 38f, 26f, 11f, 17f)
    val RAW = listOf(9f, 64f, 11f, 17f)
    val COLS: List<Float> = RAW.map { it / RAW.sum() }
    /** 예전 식단 자리는 지출 항목, 예전 지출 자리는 금액 (금액 인식 범위는 그대로) */
    val LABELS = listOf("날짜", "일정 · 할 일", "지출", "금액")
    const val DATE = 0; const val PLAN = 1; const val ITEM = 2; const val SPEND = 3

    /** 좌 3일 · 우 4일 */
    val LEFT_DAYS = 0..2
    val RIGHT_DAYS = 3..6

    /** 필기 칸(일정·할 일 + 자유 필기)이 날짜 줄 폭에서 차지하는 몫 */
    val WRITING_SHARE get() = COLS[PLAN]

    // Keep the original float rounding at meal and expense boundaries.
    fun edges(width: Float): List<Float> =
        original.runningFold(0f) { acc, c -> acc + (c / 101f) * width }.filterIndexed { i, _ -> i != 2 }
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
    private val korean = Regex("[0-9일이삼사오육칠팔구십백천만]+")
    private fun readUnits(raw: String): Long? {
        val parts = raw.split('만')
        if (parts.size > 2) return null
        fun section(s: String): Long? {
            var sum = 0L
            var last = 10000
            var start = 0
            fun number(t: String): Long? {
                val digit = "일이삼사오육칠팔구".indexOf(t)
                return if (t.length == 1 && digit >= 0) digit + 1L else t.toLongOrNull()
            }
            for ((i, c) in s.withIndex()) {
                val unit = when (c) { '천' -> 1000; '백' -> 100; '십' -> 10; else -> continue }
                if (unit >= last) return null
                val n = if (start == i) 1L else number(s.substring(start, i)) ?: return null
                if (n !in 1..9) return null
                sum += n * unit
                last = unit
                start = i + 1
            }
            val rest = if (start == s.length) 0L else number(s.substring(start)) ?: return null
            return if (rest < last) sum + rest else null
        }
        val high = if (parts.size == 1) 0L else if (parts.first().isEmpty()) 1L else section(parts.first()) ?: return null
        return high * 10000 + (section(parts.last()) ?: return null)
    }

    fun choose(texts: List<String>): Pair<Long?, ExpenseState> {
        val check = null to ExpenseState.NEEDS_CHECK
        if (texts.firstOrNull()?.any { it in "-−환불" } == true) return check
        val amounts = texts.map(::parse).filter { it.second == ExpenseState.RECOGNIZED }
            .mapNotNull { it.first }.distinct()
        val best = amounts.maxByOrNull { it.toString().length } ?: return check
        return best to if (amounts.size == 1 && best > 0) ExpenseState.RECOGNIZED else ExpenseState.NEEDS_CHECK
    }

    private val token = Regex("""[0-9][0-9,.]*[천만]?원?""")
    fun parse(text: String): Pair<Long?, ExpenseState> {
        val check = null to ExpenseState.NEEDS_CHECK
        if (text.any { it in "-−환불" }) return check
        val compact = text.trim().removeSuffix("원").filterNot { it.isWhitespace() }
        if (korean.matches(compact) && compact.any { !it.isDigit() } &&
            !compact.matches(Regex("[0-9]+[천만]"))) {
            if (compact.none { it in "십백천만" } && !text.trim().endsWith("원")) return check
            return (readUnits(compact) ?: return check) to ExpenseState.RECOGNIZED
        }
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
