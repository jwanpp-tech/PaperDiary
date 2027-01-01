package app.paperdiary.ui.widgets

import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import app.paperdiary.core.binder.weekStartOf
import app.paperdiary.core.db.ExpenseState
import app.paperdiary.core.db.WishState
import app.paperdiary.core.weekly.RetroStyle
import app.paperdiary.core.weekly.WeeklyLayout
import app.paperdiary.core.weekly.WeeklyRules
import app.paperdiary.data.WeekData
import app.paperdiary.data.db.WidgetEntity
import app.paperdiary.data.db.WidgetType
import app.paperdiary.data.db.calendarDate
import app.paperdiary.ui.theme.PaperColors
import app.paperdiary.ui.theme.PaperTypeface
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * v10 위클리 올인원 블록 (DESIGN.md §3 · §3-1~3-4 · §6-2 · §6-3).
 * 내용(체크·해빗·무드·지출)은 v10 표에서 오고, 손글씨는 다른 위젯처럼 위젯 획(ownerId)으로 위에 얹혀요.
 * 그리기와 톡 판정은 WeeklyGeom 값을 같이 써요.
 */
object WeeklyGeom {
    const val HEAD_MM = 6.5f                   // 블록 제목·칸 이름 줄 (테두리 1.5mm 안쪽에서 위아래 가운데)
    const val ROW_MM = 8f                      // 체크리스트·위시 한 줄
    const val MARK_MM = 7f                     // 줄 왼쪽 표시 칸 (체크·○✕△)
    const val SUM_MM = 9f                      // 회고 밑 주간 합계 두 줄 (§3-5 TBD-2: 높이는 실기기에서 조정)

    fun listRows(w: WidgetEntity) = ((w.box().height - HEAD_MM) / ROW_MM).toInt().coerceAtLeast(1)

    fun days(type: WidgetType): IntRange = if (type == WidgetType.WEEK_ROWS_L) WeeklyLayout.LEFT_DAYS else WeeklyLayout.RIGHT_DAYS

    data class HabitGrid(val nameW: Float, val cell: Float, val rowH: Float)
    fun habitGrid(w: WidgetEntity): HabitGrid {
        val b = w.box(); val nameW = b.width * 0.3f
        return HabitGrid(nameW, (b.width - nameW - 1f) / 7f, (b.height - HEAD_MM) / WeeklyRules.MAX_HABITS)
    }

    fun moodCell(w: WidgetEntity) = w.box().width / 7f

    /** 이 블록이 보여 주는 주의 첫날 */
    fun weekOf(w: WidgetEntity, pageDate: LocalDate?, start: DayOfWeek): LocalDate? =
        w.calendarDate(pageDate)?.let { weekStartOf(it, start) }
}

private val LINE = PaperColors.Line
private val SOFT = PaperColors.Muted
private val DOW_KO = listOf("월", "화", "수", "목", "금", "토", "일")
private fun dow(d: LocalDate) = DOW_KO[d.dayOfWeek.value - 1]
private fun won(n: Long) = "%,d".format(n)

internal fun DrawScope.drawWeekly(w: WidgetEntity, ppm: Float, look: WidgetLook) {
    val bw = w.box().width; val bh = w.box().height
    val start = WeeklyGeom.weekOf(w, look.pageDate, look.weekStart)
    val data = start?.let(look.weeks::get)
    frame(bw, bh, ppm)
    when (w.type) {
        WidgetType.WEEK_ROWS_L, WidgetType.WEEK_ROWS_R -> weekRows(w, bw, bh, ppm, start, data, look)
        WidgetType.CHECKLIST -> checklist(w, bw, ppm, data)
        WidgetType.WISHLIST -> wishlist(w, bw, ppm, data)
        WidgetType.HABIT_WEEK -> habits(w, bw, ppm, start, data)
        WidgetType.MOOD_WEEK -> moods(w, bw, bh, ppm, start, data)
        WidgetType.RETRO -> retro(bw, bh, ppm, look.retroStyle, data)
        else -> Unit
    }
}

private fun textWidthMm(s: String, sizeMm: Float): Float =
    Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sizeMm * 10f; PaperTypeface.applyTo(this, 400) }.measureText(s) / 10f

private fun DrawScope.hLine(y: Float, x0: Float, x1: Float, ppm: Float, w: Float = 0.2f) =
    drawLine(LINE, Offset(x0 * ppm, y * ppm), Offset(x1 * ppm, y * ppm), w * ppm)
private fun DrawScope.vLine(x: Float, y0: Float, y1: Float, ppm: Float) =
    drawLine(LINE, Offset(x * ppm, y0 * ppm), Offset(x * ppm, y1 * ppm), 0.2f * ppm)

/** 오른쪽 끝을 xMm에 맞춘 글씨 */
private fun DrawScope.textRight(s: String, xMm: Float, yMm: Float, ppm: Float, sizeMm: Float, color: Color) = drawIntoCanvas { c ->
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toArgb(); textSize = sizeMm * ppm; PaperTypeface.applyTo(this, 400) }
    c.nativeCanvas.drawText(s, xMm * ppm - p.measureText(s), yMm * ppm, p)
}

/** §3 날짜 줄: 날짜 | 일정 · 할 일 | 식단 | 지출. 칸 폭은 §3-2 정규화 값 */
private fun DrawScope.weekRows(w: WidgetEntity, bw: Float, bh: Float, ppm: Float, start: LocalDate?, data: WeekData?, look: WidgetLook) {
    val head = WeeklyGeom.HEAD_MM
    val x = WeeklyLayout.edges(bw)
    val base = headBaseline(2.2f)
    WeeklyLayout.LABELS.forEachIndexed { i, label ->
        if (i == WeeklyLayout.SPEND) { textRight(label, bw - PAD_MM, base, ppm, 2.2f, SOFT); return@forEachIndexed }
        val lx = if (i == 0) PAD_MM else x[i] + 1.2f
        text(label, lx, base, ppm, 2.2f, SOFT, maxWidthMm = x[i + 1] - lx - 1.2f)
    }
    if (!look.calendarAllowed) textRight("톡 = 구글 일정 보기", x[WeeklyLayout.ITEM] - 1.2f, base, ppm, 1.9f, PaperColors.Accent)
    hLine(head, 0f, bw, ppm, 0.3f)
    // 지출 = 왼쪽 항목 | 오른쪽 금액. 둘 사이 선은 머리줄 밑에서만 (머리줄은 '지출' 한 칸처럼)
    for (i in 1 until x.lastIndex) vLine(x[i], if (i == WeeklyLayout.SPEND) head else 0f, bh, ppm)
    val days = WeeklyGeom.days(w.type)
    val rowH = (bh - head) / days.count()
    days.forEachIndexed { r, k ->
        val top = head + r * rowH
        if (r > 0) hLine(top, 0f, bw, ppm)
        val d = start?.plusDays(k.toLong()) ?: return@forEachIndexed
        val red = d.dayOfWeek == DayOfWeek.SUNDAY
        text("${d.dayOfMonth}", PAD_MM, top + 5.2f, ppm, 3.6f, if (red) PaperColors.Sunday else PaperColors.Ink, bold = true)
        text(dow(d), PAD_MM, top + 9.2f, ppm, 2.6f, if (red) PaperColors.Sunday else SOFT)
        var guide = WeeklyGeom.ROW_MM
        while (guide + 4f < rowH) {
            hLine(top + guide, x[WeeklyLayout.ITEM], bw, ppm)
            guide += WeeklyGeom.ROW_MM
        }
        data?.let { spendCell(it, d, x[WeeklyLayout.SPEND], x[WeeklyLayout.SPEND + 1], top, ppm) }
        if (look.calendarAllowed) dayEvents(eventsOn(look.events, d), x[WeeklyLayout.PLAN], x[WeeklyLayout.PLAN + 1], top, rowH, ppm)
    }
}

/**
 * 그날 구글 일정 (읽기만). '일정 · 할 일' 칸 위쪽에 작은 칩으로, 손글씨 자리를 남기려고 칸 폭의 절반 · 줄 높이의 절반까지만.
 * 넘치면 마지막 줄에 '+N개 더'. 필기는 이 위에 얹혀요
 */
private fun DrawScope.dayEvents(events: List<app.paperdiary.data.calendar.CalEvent>, x0: Float, x1: Float, top: Float, rowH: Float, ppm: Float) {
    if (events.isEmpty()) return
    val chipH = 3.8f
    val w = ((x1 - x0) * 0.5f).coerceIn(20f, x1 - x0 - 2.4f)
    val fit = ((rowH * 0.5f - 1.2f) / chipH).toInt().coerceAtLeast(1)
    val shown = if (events.size > fit) events.take(fit - 1) else events
    shown.forEachIndexed { j, ev -> eventChip(ev, x0 + 1.2f, top + 1.2f + j * chipH, w, ppm) }
    if (events.size > shown.size) text("+${events.size - shown.size}개 더", x0 + 1.6f, top + 1.2f + shown.size * chipH + 2.6f, ppm, 2.2f, SOFT)
}

/**
 * §6-3 · §3-4 지출 칸: 오른쪽 회색 작은 숫자 (확인 필요는 합에서 빼요).
 * 미확정(RECOGNIZED)이 있으면 주황 점, 확인 필요(NEEDS_CHECK)가 있으면 빨간 "확인 필요".
 */
private fun DrawScope.spendCell(data: WeekData, d: LocalDate, x0: Float, x1: Float, top: Float, ppm: Float) {
    val rows = data.expensesOn(d)
    if (rows.isEmpty()) return
    rows.forEach { row ->
        val line = row.inkGroupId.substringAfterLast(':').toIntOrNull() ?: 0
        val y = top + line * WeeklyGeom.ROW_MM
        if (row.state == ExpenseState.NEEDS_CHECK) {
            val label = if (row.memo == null) "인식 준비 중" else "확인 필요"
            textRight(label, x1 - PAD_MM, y + 2.5f, ppm, 1.9f, PaperColors.Sunday)
        } else {
            textRight(won(row.amount ?: 0L), x1 - PAD_MM, y + 2.5f, ppm, 2.0f, SOFT)
            if (row.state == ExpenseState.RECOGNIZED) drawCircle(PaperColors.Pending, 0.6f * ppm, Offset((x0 + 1.2f) * ppm, (y + 1.9f) * ppm))
        }
    }
}

/** 머리줄 글씨 밑줄 위치: 테두리 안쪽(EDGE_MM)부터 HEAD_MM까지의 가운데에 글씨 몸통이 오게 */
private fun headBaseline(sizeMm: Float) = (EDGE_MM + WeeklyGeom.HEAD_MM) / 2 + sizeMm * 0.36f

private fun DrawScope.blockTitle(title: String, ppm: Float, bw: Float, note: String? = null) {
    text(title, PAD_MM, headBaseline(2.6f), ppm, 2.6f, PaperColors.Ink, bold = true)
    note?.let { textRight(it, bw - PAD_MM, headBaseline(2.0f), ppm, 2.0f, SOFT) }
    hLine(WeeklyGeom.HEAD_MM, 0f, bw, ppm, 0.3f)
}

/** §3 체크리스트: 줄마다 왼쪽 네모 (톡 = 체크), 글씨는 펜으로 */
private fun DrawScope.checklist(w: WidgetEntity, bw: Float, ppm: Float, data: WeekData?) {
    blockTitle("체크리스트", ppm, bw)
    val done = data?.checklist?.filter { it.done }?.mapTo(HashSet()) { it.sort }.orEmpty()
    repeat(WeeklyGeom.listRows(w)) { r ->
        val y = WeeklyGeom.HEAD_MM + r * WeeklyGeom.ROW_MM
        drawRect(SOFT, Offset(PAD_MM * ppm, (y + 2.2f) * ppm), androidx.compose.ui.geometry.Size(3.6f * ppm, 3.6f * ppm), style = Stroke(0.3f * ppm))
        if (r in done) drawLine(PaperColors.Accent, Offset((PAD_MM + 0.5f) * ppm, (y + 4f) * ppm), Offset((PAD_MM + 3.1f) * ppm, (y + 2.5f) * ppm), 0.6f * ppm)
        hLine(y + WeeklyGeom.ROW_MM, WeeklyGeom.MARK_MM, bw - 1f, ppm)
    }
}

/** §3 위시리스트: ○ 산 것 / ✕ 안 산 것 / △ 고민 중 (톡할 때마다 △ → ○ → ✕ → 없음) */
private fun DrawScope.wishlist(w: WidgetEntity, bw: Float, ppm: Float, data: WeekData?) {
    blockTitle("위시리스트", ppm, bw, note = "○ 산 것 ✕ 안 산 것 △ 고민")
    val byRow = data?.wishes?.associateBy { it.sort }.orEmpty()
    repeat(WeeklyGeom.listRows(w)) { r ->
        val y = WeeklyGeom.HEAD_MM + r * WeeklyGeom.ROW_MM
        val mark = when (byRow[r]?.state) { WishState.BOUGHT -> "○"; WishState.SKIPPED -> "✕"; WishState.THINKING -> "△"; null -> null }
        if (mark != null) text(mark, PAD_MM, y + 5.6f, ppm, 3.4f, PaperColors.Accent, bold = true)
        else drawCircle(LINE, 0.5f * ppm, Offset((PAD_MM + 1.6f) * ppm, (y + 4f) * ppm))
        hLine(y + WeeklyGeom.ROW_MM, WeeklyGeom.MARK_MM, bw - 1f, ppm)
    }
}

/** §6-2 해빗 (M, 최대 5줄). 머리줄 요일은 주 시작 요일부터. 이름 칸 톡 = 해빗 고치기 */
private fun DrawScope.habits(w: WidgetEntity, bw: Float, ppm: Float, start: LocalDate?, data: WeekData?) {
    val g = WeeklyGeom.habitGrid(w)
    text("해빗", PAD_MM, headBaseline(2.6f), ppm, 2.6f, PaperColors.Ink, bold = true)
    if (start != null) repeat(7) { c ->
        val d = start.plusDays(c.toLong())
        text(dow(d), g.nameW + g.cell * c + g.cell * 0.3f, headBaseline(2.2f), ppm, 2.2f, if (d.dayOfWeek == DayOfWeek.SUNDAY) PaperColors.Sunday else SOFT)
    }
    hLine(WeeklyGeom.HEAD_MM, 0f, bw, ppm, 0.3f)
    val habits = data?.habits.orEmpty()
    repeat(WeeklyRules.MAX_HABITS) { r ->
        val y = WeeklyGeom.HEAD_MM + r * g.rowH
        if (r > 0) hLine(y, 1f, bw - 1f, ppm)
        val h = habits.getOrNull(r)
        if (h == null) {
            if (r == habits.size) text("＋ 해빗", PAD_MM, y + g.rowH * 0.72f, ppm, 2.4f, SOFT)
            return@repeat
        }
        text(h.name, PAD_MM, y + g.rowH * 0.72f, ppm, 2.4f, PaperColors.Body, maxWidthMm = g.nameW - PAD_MM - 0.8f)
        repeat(7) { c ->
            val on = start != null && (start.plusDays(c.toLong()).toEpochDay() to h.id) in data!!.done
            val cx = g.nameW + g.cell * (c + 0.5f); val cy = y + g.rowH / 2
            drawCircle(if (on) PaperColors.Accent else SOFT, minOf(g.cell, g.rowH) * 0.3f * ppm, Offset(cx * ppm, cy * ppm),
                style = if (on) Fill else Stroke(0.3f * ppm))
        }
    }
}

/** §6-2 무드 (S): 요일마다 동그라미, 톡하면 1~5만 고르는 판 (§6-4 범위는 화면이 막아요) */
private fun DrawScope.moods(w: WidgetEntity, bw: Float, bh: Float, ppm: Float, start: LocalDate?, data: WeekData?) {
    blockTitle("무드", ppm, bw)
    val cw = WeeklyGeom.moodCell(w)
    if (start == null) return
    val r = minOf(cw, bh - WeeklyGeom.HEAD_MM - 5f) * 0.32f
    repeat(7) { c ->
        val d = start.plusDays(c.toLong())
        val cx = cw * (c + 0.5f)
        text(dow(d), cx - 1.2f, WeeklyGeom.HEAD_MM + 3.6f, ppm, 2.4f, if (d.dayOfWeek == DayOfWeek.SUNDAY) PaperColors.Sunday else SOFT)
        val cy = WeeklyGeom.HEAD_MM + 5f + (bh - WeeklyGeom.HEAD_MM - 5f) / 2
        val level = data?.moods?.get(d.toEpochDay())
        if (level != null) {
            drawCircle(PaperColors.AccentSoft, r * ppm, Offset(cx * ppm, cy * ppm))
            text("$level", cx - 0.9f, cy + 1.1f, ppm, 3f, PaperColors.Accent, bold = true)
        } else drawCircle(SOFT, r * ppm, Offset(cx * ppm, cy * ppm), style = Stroke(0.3f * ppm))
    }
}

/**
 * §6-2 주간 회고 (S, 손글씨). KPT면 K/P/T 가로 3줄 안내선을 배경에만 그려요 (필기와 따로).
 * 맨 밑 두 줄은 §6-3 주간 지출 합계 (§3-5 TBD-2: 회고 블록 밑 한 줄)
 */
private fun DrawScope.retro(bw: Float, bh: Float, ppm: Float, style: RetroStyle, data: WeekData?) {
    blockTitle("주간 회고", ppm, bw, note = if (style == RetroStyle.KPT) "KPT · 설정" else "모양 · 도움말")
    val top = WeeklyGeom.HEAD_MM; val bottom = bh - WeeklyGeom.SUM_MM
    if (style == RetroStyle.KPT) {
        val h = (bottom - top) / 3
        RetroStyle.KPT_ROWS.forEachIndexed { i, (k, _) ->
            val y = top + i * h
            if (i > 0) hLine(y, 1f, bw - 1f, ppm)
            text(k, PAD_MM, y + 3.6f, ppm, 2.8f, SOFT, bold = true)
        }
    }
    hLine(bottom, 0f, bw, ppm, 0.3f)
    val s = data?.summary ?: return
    text(if (s.isEstimate) "예상 주간 합계 ${won(s.total)}원" else "주간 합계 ${won(s.total)}원", PAD_MM, bottom + 3.8f, ppm, 2.6f, PaperColors.Ink, bold = true)
    var x = PAD_MM
    if (s.unconfirmed > 0) {
        drawCircle(PaperColors.Pending, 0.6f * ppm, Offset((x + 0.6f) * ppm, (bottom + 6.9f) * ppm))
        val t = "미확정 ${s.unconfirmed}건 포함" + if (s.needsCheck > 0) " ·" else ""
        text(t, x + 1.8f, bottom + 7.6f, ppm, 2.2f, SOFT); x += 1.8f + textWidthMm("$t ", 2.2f)
    }
    if (s.needsCheck > 0) text("확인 필요 ${s.needsCheck}건 제외", x, bottom + 7.6f, ppm, 2.2f, PaperColors.Sunday)
}
