package app.paperdiary.core.pen

/** ⑨-1 펜 종류. family는 StrokeEntity.brushFamily에 저장되는 이름이에요. */
enum class PenKind(val family: String, val layer: Int) {
    FOUNTAIN("pressurePen", 1),   // 만년필: 필압 반영
    BALL("marker", 1),            // 볼펜: 굵기 일정
    HIGHLIGHTER("highlighter", 0); // 형광펜: 아래층

    companion object {
        fun ofFamily(f: String) = entries.firstOrNull { it.family == f } ?: FOUNTAIN
    }
}

object PenSpec {
    /** DESIGN.md §5 기본 팔레트 8색. 앞 셋(검정·차분한 파랑·빨강)이 기본 세팅 */
    val PEN_COLORS: List<Int> = listOf(
        0xFF1F1F1F, 0xFF3E5C8A, 0xFFC0453A,
        0xFF4F7A5A, 0xFFC9772E, 0xFF6E5A8C, 0xFF8B6A4E, 0xFF8A8A8A,
    ).map { it.toInt() }
    /** DESIGN.md §5 내 색 칸 수 */
    const val MY_COLORS_MAX = 8
    /** 스포이드가 '바탕색이에요'라고 알려 줄 색: 바탕 #FAFAF8 · 속지 바깥 #F1F1EE · 줄·모눈 #E6E6E2 */
    val PAPER_COLORS: List<Int> = listOf(0xFFFAFAF8, 0xFFF1F1EE, 0xFFE6E6E2).map { it.toInt() }
    val HL_COLORS: List<Int> = listOf(0xFFFFE066, 0xFFFFB3C7, 0xFFB5E3C4, 0xFFB8D8FF).map { it.toInt() }
    val SIZE_MM: Map<PenKind, List<Float>> = mapOf(
        PenKind.FOUNTAIN to listOf(0.35f, 0.5f, 0.8f),
        PenKind.BALL to listOf(0.3f, 0.45f, 0.7f),
        PenKind.HIGHLIGHTER to listOf(3f, 4.5f, 6f),
    )
    const val HL_ALPHA = 0x66          // 형광펜 투명도 40%
    const val MIN_SIZE_MM = 0.1f
    const val MAX_SIZE_MM = 12f
}

fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

/** ⑨-1 펜 상태. 펜 종류마다 하나씩 들고 있어요 (Map<PenKind, PenState>). */
data class PenState(
    val kind: PenKind = PenKind.FOUNTAIN,
    val color: Int = PenSpec.PEN_COLORS[0],
    val sizeStep: Int = 1,
    val recent: List<Int> = emptyList(),
) {
    val sizeMm get() = PenSpec.SIZE_MM.getValue(kind)[sizeStep]
    val drawColor get() = if (kind == PenKind.HIGHLIGHTER) withAlpha(color, PenSpec.HL_ALPHA) else color
    fun pick(c: Int) = copy(color = c, recent = (listOf(c) + recent).distinct().take(3))   // 최근 색 3칸

    companion object {
        fun defaults(): Map<PenKind, PenState> = mapOf(
            PenKind.FOUNTAIN to PenState(PenKind.FOUNTAIN),
            PenKind.BALL to PenState(PenKind.BALL),
            PenKind.HIGHLIGHTER to PenState(PenKind.HIGHLIGHTER, PenSpec.HL_COLORS[0]),
        )
    }
}

/** DESIGN.md §5 내 색: 새 색은 맨 앞, 같은 색은 한 번만, 꽉 차면 가장 오래된 색(맨 뒤)부터 빠져요. 투명도는 버려요 */
fun addMyColor(list: List<Int>, c: Int): List<Int> {
    val opaque = c or (0xFF shl 24)
    return (listOf(opaque) + list.filter { it != opaque }).take(PenSpec.MY_COLORS_MAX)
}

/** 스포이드로 집은 색이 바탕·모눈인지 (채널마다 ±tol 안이면 같다고 봐요) */
fun isPaperColor(c: Int, tol: Int = 6): Boolean = PenSpec.PAPER_COLORS.any { p ->
    (0..2).all { k -> kotlin.math.abs(((c shr (k * 8)) and 0xFF) - ((p shr (k * 8)) and 0xFF)) <= tol }
}

/** ⑩-3 올가미 색 바꾸기: 형광펜은 투명도를 지켜요 */
fun recolor(layer: Int, newColor: Int) = if (layer == 0) withAlpha(newColor, PenSpec.HL_ALPHA) else newColor
