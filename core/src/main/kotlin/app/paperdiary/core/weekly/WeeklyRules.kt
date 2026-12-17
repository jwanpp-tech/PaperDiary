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
