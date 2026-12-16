package app.paperdiary.ui.page

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.paperdiary.core.db.PaperBg
import app.paperdiary.core.geom.Paper
import app.paperdiary.core.media.MediaRef
import app.paperdiary.ui.theme.PaperColors

private val LINE = PaperColors.Line   // DESIGN.md §2 줄·모눈
private val DOT = PaperColors.Line
private val HEAD = PaperColors.Muted

/**
 * 종이 + 배경 그림을 (0,0)부터 ppm(px/mm) 배율로 그려요. 호출하는 쪽이 속지 위치로 옮겨 둬요.
 * 기본 그림(b:이름)은 코드로 그려서 확대해도 선이 안 깨져요 (⑭-1).
 */
fun DrawScope.drawPaper(bg: PaperBg, art: String?, ppm: Float, artBitmap: ImageBitmap?) {
    val w = Paper.WIDTH_MM * ppm; val h = Paper.HEIGHT_MM * ppm
    drawRect(PaperColors.Paper, Offset.Zero, Size(w, h))
    val sw = (0.2f * ppm).coerceAtLeast(1f)
    when (bg) {
        PaperBg.PLAIN -> Unit
        PaperBg.LINED -> { var y = 20f; while (y < Paper.HEIGHT_MM - 8f) { drawLine(LINE, Offset(8f * ppm, y * ppm), Offset(w - 8f * ppm, y * ppm), sw); y += 7f } }
        PaperBg.GRID -> {
            var x = 4f; while (x < Paper.WIDTH_MM) { drawLine(LINE, Offset(x * ppm, 0f), Offset(x * ppm, h), sw * 0.7f); x += 5f }
            var y = 5f; while (y < Paper.HEIGHT_MM) { drawLine(LINE, Offset(0f, y * ppm), Offset(w, y * ppm), sw * 0.7f); y += 5f }
        }
        PaperBg.DOT -> {
            var y = 5f
            while (y < Paper.HEIGHT_MM) { var x = 4f; while (x < Paper.WIDTH_MM) { drawCircle(DOT, 0.35f * ppm, Offset(x * ppm, y * ppm)); x += 5f }; y += 5f }
        }
    }
    if (artBitmap != null && MediaRef.hashOf(art) != null) {
        drawImage(artBitmap, IntOffset.Zero, IntSize(artBitmap.width, artBitmap.height), IntOffset.Zero, IntSize(w.toInt(), h.toInt()))
        return
    }
    when (MediaRef.builtinName(art)) {
        "reading" -> builtinReading(ppm)
        "budget" -> builtinBudget(ppm)
        "workout" -> builtinWorkout(ppm)
        "cornell" -> builtinCornell(ppm)
    }
}

private fun DrawScope.label(text: String, xMm: Float, yMm: Float, ppm: Float, sizeMm: Float = 3.2f) = drawIntoCanvas {
    it.nativeCanvas.drawText(text, xMm * ppm, yMm * ppm, android.graphics.Paint().apply {
        color = android.graphics.Color.rgb(0x9C, 0x8F, 0x7C); textSize = sizeMm * ppm; isAntiAlias = true
        app.paperdiary.ui.theme.PaperTypeface.applyTo(this, 400)
    })
}

private fun DrawScope.hLine(yMm: Float, ppm: Float, from: Float = 8f, to: Float = Paper.WIDTH_MM - 8f, c: Color = LINE) =
    drawLine(c, Offset(from * ppm, yMm * ppm), Offset(to * ppm, yMm * ppm), (0.25f * ppm).coerceAtLeast(1f))

private fun DrawScope.box(l: Float, t: Float, r: Float, b: Float, ppm: Float) =
    drawRect(LINE, Offset(l * ppm, t * ppm), Size((r - l) * ppm, (b - t) * ppm), style = Stroke((0.3f * ppm).coerceAtLeast(1f)))

/** 📚 독서 기록: 책 제목·저자·별점·인상 깊은 문장 */
private fun DrawScope.builtinReading(ppm: Float) {
    label("독서 기록", 8f, 16f, ppm, 5f)
    label("책 제목", 8f, 28f, ppm); hLine(30f, ppm, 26f)
    label("저자", 8f, 38f, ppm); hLine(40f, ppm, 26f, 90f)
    label("별점  ☆ ☆ ☆ ☆ ☆", 95f, 38f, ppm)
    label("인상 깊은 문장", 8f, 52f, ppm); box(8f, 55f, 140f, 105f, ppm)
    label("생각", 8f, 115f, ppm)
    var y = 124f; while (y < 202f) { hLine(y, ppm); y += 7f }
}

/** 💰 가계부: 날짜·내용·수입·지출 4열 + 합계 */
private fun DrawScope.builtinBudget(ppm: Float) {
    label("가계부", 8f, 16f, ppm, 5f)
    val cols = listOf(8f, 30f, 92f, 116f, 140f)
    listOf("날짜", "내용", "수입", "지출").forEachIndexed { i, t -> label(t, cols[i] + 1.5f, 27f, ppm) }
    var y = 30f; while (y <= 190f) { hLine(y, ppm, c = if (y == 30f) HEAD else LINE); y += 8f }
    cols.forEach { x -> drawLine(LINE, Offset(x * ppm, 22f * ppm), Offset(x * ppm, 190f * ppm), (0.25f * ppm).coerceAtLeast(1f)) }
    label("합계", 32f, 198f, ppm); hLine(200f, ppm, c = HEAD)
}

/** 🏃 운동 기록: 종목·세트·횟수 표 (아래 습관 위젯은 템플릿 배치로) */
private fun DrawScope.builtinWorkout(ppm: Float) {
    label("운동 기록", 8f, 16f, ppm, 5f)
    val cols = listOf(8f, 60f, 85f, 110f, 140f)
    listOf("종목", "세트", "횟수", "무게").forEachIndexed { i, t -> label(t, cols[i] + 1.5f, 27f, ppm) }
    var y = 30f; while (y <= 140f) { hLine(y, ppm); y += 10f }
    cols.forEach { x -> drawLine(LINE, Offset(x * ppm, 22f * ppm), Offset(x * ppm, 140f * ppm), (0.25f * ppm).coerceAtLeast(1f)) }
}

/** 코넬 노트: 키워드 칸 · 필기 · 요약 */
private fun DrawScope.builtinCornell(ppm: Float) {
    drawLine(HEAD, Offset(45f * ppm, 14f * ppm), Offset(45f * ppm, 165f * ppm), (0.35f * ppm).coerceAtLeast(1f))
    hLine(14f, ppm, c = HEAD); hLine(165f, ppm, c = HEAD)
    label("키워드", 9f, 22f, ppm); label("요약", 9f, 172f, ppm)
}
