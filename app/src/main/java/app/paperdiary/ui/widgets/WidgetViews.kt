package app.paperdiary.ui.widgets

import android.graphics.Paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import app.paperdiary.core.geom.Grid
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.paperdiary.core.binder.weekDays
import app.paperdiary.core.binder.weekStartOf
import app.paperdiary.core.weekly.RetroStyle
import app.paperdiary.data.WeekData
import app.paperdiary.data.calendar.CalEvent
import app.paperdiary.data.db.WidgetEntity
import app.paperdiary.data.db.WidgetType
import app.paperdiary.data.db.calendarDate
import app.paperdiary.data.db.calendarStart
import app.paperdiary.ui.page.HabitPayload
import app.paperdiary.ui.page.PomodoroPayload
import app.paperdiary.ui.page.TodoPayload
import app.paperdiary.ui.page.WidgetGeom
import app.paperdiary.ui.theme.PaperColors
import app.paperdiary.ui.theme.PaperTypeface
import kotlinx.serialization.json.Json
import app.paperdiary.core.MonthBars
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

private val json = Json { ignoreUnknownKeys = true }
private val LINE = PaperColors.Line
private val SOFT = PaperColors.Muted
private val DOW = listOf("월", "화", "수", "목", "금", "토", "일")

/** 위젯 한 장의 화면 상태 */
class WidgetLook(
    val pageDate: LocalDate?,
    val events: List<CalEvent>,
    val calendarAllowed: Boolean,
    val photo: ImageBitmap?,
    val pomodoroEndAt: Long?,
    val now: Long,
    val weekStart: DayOfWeek = DayOfWeek.MONDAY,               // DESIGN.md §6-4 week_start
    val weeks: Map<LocalDate, WeekData> = emptyMap(),          // v10 위클리 블록 내용 (주 첫날 → 한 주 치)
    val retroStyle: RetroStyle = RetroStyle.FREE,              // §6-2 retro_style
    val monthBars: Boolean = false,
)

/** 위젯 로컬 좌표(mm)로 그려요. (0,0) = 회전 전 상자 왼쪽 위. 회전은 바깥 graphicsLayer가 해요 */
fun DrawScope.drawWidget(w: WidgetEntity, ppm: Float, look: WidgetLook) {
    val b = w.box()
    val pad = EDGE_MM * ppm
    clipRect(pad, pad, b.width * ppm - pad, b.height * ppm - pad) {
        drawContents(w, ppm, look)
    }
    if (w.type.isPhoto || w.type.isCalendar && look.calendarAllowed) frame(b.width, b.height, ppm)
}

private fun DrawScope.drawContents(w: WidgetEntity, ppm: Float, look: WidgetLook) {
    val bw = w.box().width; val bh = w.box().height
    fun px(mm: Float) = mm * ppm
    when {
        w.type.isPhoto -> { drawPhoto(w, ppm, look.photo); return }
        w.type.isWeekly -> { drawWeekly(w, ppm, look); return }       // v10 위클리 올인원 블록 (WeeklyViews.kt)
        w.type.isCalendar && !look.calendarAllowed -> {                    // ⑩-5 권한 거절: 종이 쪽지 + 단추
            frame(bw, bh, ppm, fill = PaperColors.Paper)
            text("구글 일정을 이 칸에 보여 드릴게요", PAD_MM, 7f, ppm, 3f, SOFT)
            drawRoundRect(PaperColors.AccentSoft, Offset(px(PAD_MM), px(10f)), Size(px(28f), px(7f)), CornerRadius(px(2f)))
            text("일정 연결하기", PAD_MM + 2f, 15f, ppm, 3f, PaperColors.Accent, bold = true)
            return
        }
    }
    when (w.type) {
        WidgetType.WEEK_LEFT, WidgetType.WEEK_RIGHT -> {
            val mon = w.calendarDate(look.pageDate)?.let { w.type.calendarStart(it, look.weekStart) } ?: return frame(bw, bh, ppm)
            val days = if (w.type == WidgetType.WEEK_LEFT) (0L..2L) else (3L..6L)
            val h = bh / days.count()
            days.forEachIndexed { i, k ->
                val d = mon.plusDays(k); val top = i * h
                drawLine(LINE, Offset(0f, px(top)), Offset(px(bw), px(top)), px(0.3f))
                text("${d.dayOfMonth} ${DOW[d.dayOfWeek.value - 1]}", PAD_MM, top + 5.5f, ppm, 3.6f,
                    if (d.dayOfWeek == DayOfWeek.SUNDAY) PaperColors.Sunday else PaperColors.Ink, bold = true)
                eventsOn(look.events, d).take(((h - 7f) / 4f).toInt().coerceAtLeast(0)).forEachIndexed { j, ev ->
                    eventChip(ev, PAD_MM, top + 7.5f + j * 4f, bw - 2 * PAD_MM, ppm)
                }
            }
        }
        WidgetType.MONTH_CAL -> { val d = w.calendarDate(look.pageDate) ?: return; translate(EDGE_MM * ppm, EDGE_MM * ppm) { monthGrid(d, bw - 2 * EDGE_MM, bh - 2 * EDGE_MM, ppm, look.events, big = true, look.weekStart, look.monthBars) } }
        WidgetType.MINI_CAL -> { frame(bw, bh, ppm); translate(EDGE_MM * ppm, EDGE_MM * ppm) { monthGrid(look.pageDate ?: LocalDate.now(), bw - 2 * EDGE_MM, bh - 2 * EDGE_MM, ppm, emptyList(), big = false, look.weekStart) } }
        WidgetType.DAY_TIMELINE -> {
            val d = w.calendarDate(look.pageDate) ?: return
            val hours = 6..23; val rowH = bh / (hours.count() + 1)
            text("${d.monthValue}/${d.dayOfMonth} ${DOW[d.dayOfWeek.value - 1]}", PAD_MM, rowH * 0.8f, ppm, 3.6f, PaperColors.Ink, bold = true)
            hours.forEachIndexed { i, hr ->
                val y = rowH * (i + 1)
                drawLine(LINE, Offset(px(7f), px(y)), Offset(px(bw), px(y)), px(0.2f))
                text("$hr", EDGE_MM + 0.6f, y + 2.5f, ppm, 2.4f, SOFT)
            }
            eventsOn(look.events, d).forEach { ev ->
                if (ev.allDay) return@forEach
                val s = ev.start.hour + ev.start.minute / 60f; val e = ev.end.hour + ev.end.minute / 60f
                val top = rowH * (s - 6f + 1f); val bottom = rowH * (e - 6f + 1f)
                if (bottom <= rowH || top >= bh) return@forEach
                drawRoundRect(Color(ev.color).copy(alpha = 0.25f), Offset(px(8f), px(top.coerceAtLeast(rowH))),
                    Size(px(bw - 9f), px((bottom - top).coerceAtLeast(3f))), CornerRadius(px(1f)))
                text(ev.title, 9f, top.coerceAtLeast(rowH) + 3f, ppm, 2.6f, PaperColors.Body)
            }
        }
        WidgetType.TODO -> {
            frame(bw, bh, ppm)
            val done = runCatching { json.decodeFromString<TodoPayload>(w.payload).done }.getOrDefault(emptyList())
            repeat(WidgetGeom.todoRows(w)) { r ->
                val y = r * WidgetGeom.ROW_MM
                drawRect(SOFT, Offset(px(PAD_MM), px(y + 2f)), Size(px(3.6f), px(3.6f)), style = Stroke(px(0.3f)))
                if (done.getOrNull(r) == true) drawLine(PaperColors.Accent, Offset(px(PAD_MM + 0.5f), px(y + 3.8f)), Offset(px(PAD_MM + 3.1f), px(y + 2.3f)), px(0.6f))
                drawLine(LINE, Offset(px(WidgetGeom.CHECK_COL_MM), px(y + WidgetGeom.ROW_MM)), Offset(px(bw - 1f), px(y + WidgetGeom.ROW_MM)), px(0.2f))
            }
        }
        WidgetType.HABIT -> {
            frame(bw, bh, ppm)
            val g = WidgetGeom.habitGrid(w)
            val checks = runCatching { json.decodeFromString<HabitPayload>(w.payload).checks }.getOrDefault(emptyList())
            // 머리줄 요일은 주 시작 요일부터 (§6-4). 체크는 칸 순서로 저장돼요 (payload, 날짜 없음)
            weekDays(look.weekStart).forEachIndexed { i, d ->
                text(DOW[d.value - 1], g.left + g.cell * i + g.cell * 0.3f, 5.5f, ppm, 2.8f, if (d == DayOfWeek.SUNDAY) PaperColors.Sunday else SOFT)
            }
            repeat(g.rows) { r ->
                val y = g.top + r * WidgetGeom.ROW_MM
                drawLine(LINE, Offset(px(1f), px(y + WidgetGeom.ROW_MM)), Offset(px(bw - 1f), px(y + WidgetGeom.ROW_MM)), px(0.2f))
                repeat(7) { c ->
                    val cx = g.left + g.cell * (c + 0.5f); val cy = y + WidgetGeom.ROW_MM / 2
                    val on = checks.getOrNull(r)?.getOrNull(c) == true
                    drawCircle(if (on) PaperColors.Accent else SOFT, px(minOf(g.cell, WidgetGeom.ROW_MM) * 0.3f), Offset(px(cx), px(cy)),
                        style = if (on) androidx.compose.ui.graphics.drawscope.Fill else Stroke(px(0.3f)))
                }
            }
        }
        WidgetType.POMODORO -> {
            frame(bw, bh, ppm, fill = PaperColors.Paper)
            val n = runCatching { json.decodeFromString<PomodoroPayload>(w.payload).done }.getOrDefault(0)
            val left = look.pomodoroEndAt?.let { ((it - look.now) / 1000).coerceAtLeast(0) }
            text(if (left != null) "%02d:%02d".format(left / 60, left % 60) else "톡 = 25분 시작", PAD_MM, 7.5f, ppm, 4f, PaperColors.Ink, bold = left != null)
            repeat(n.coerceAtMost(12)) { i -> drawCircle(PaperColors.Sunday, px(1.8f), Offset(px(PAD_MM + 1.8f + i * 4.5f), px(bh - PAD_MM - 1.8f))) }
        }
        WidgetType.MEMO -> {
            frame(bw, bh, ppm)
            var y = 7f; while (y < bh - 1f) { drawLine(LINE, Offset(px(PAD_MM), px(y)), Offset(px(bw - PAD_MM), px(y)), px(0.2f)); y += 7f }
        }
        else -> frame(bw, bh, ppm)
    }
    if (w.locked) text("🔒", bw - PAD_MM - 3f, PAD_MM + 2.5f, ppm, 3f, SOFT)
}

/** 위젯 테두리가 칸 가장자리에서 들어간 거리. 이웃 위젯 사이 틈 = 2배 (약 3mm) */
internal const val EDGE_MM = 1.5f
/** 테두리 안쪽 글씨 여백 (테두리에서 약 1.2mm 떨어뜨려요) */
internal const val PAD_MM = EDGE_MM + 1.2f

internal fun DrawScope.frame(bw: Float, bh: Float, ppm: Float, fill: Color? = null) {
    val inset = (EDGE_MM + .15f) * ppm
    fill?.let { drawRoundRect(it, Offset(inset, inset), Size(bw * ppm - 2 * inset, bh * ppm - 2 * inset), CornerRadius(1.5f * ppm)) }
    drawRoundRect(LINE, Offset(inset, inset), Size(bw * ppm - 2 * inset, bh * ppm - 2 * inset), CornerRadius(1.5f * ppm), style = Stroke(0.3f * ppm))
}

internal fun eventsOn(events: List<CalEvent>, d: LocalDate) = events.filter { !it.start.toLocalDate().isAfter(d) && it.end.toLocalDate().let { e -> e.isAfter(d) || (e == d && !it.allDay) } }

internal fun DrawScope.eventChip(ev: CalEvent, x: Float, y: Float, w: Float, ppm: Float) {
    drawRoundRect(Color(ev.color).copy(alpha = 0.22f), Offset(x * ppm, y * ppm), Size(w * ppm, 3.4f * ppm), CornerRadius(0.8f * ppm))
    val time = "%d:%02d".format(ev.start.hour, ev.start.minute)
    // 제목에 이미 시각이 들어 있으면(예: '20:50 가요대제전') 다시 붙이지 않아요
    val t = if (ev.allDay || ev.title.trimStart().startsWith(time) || ev.title.trimStart().startsWith("0$time")) ev.title else "$time ${ev.title}"
    text(t, x + 0.8f, y + 2.6f, ppm, 2.5f, PaperColors.Body, maxWidthMm = w - 1.6f)
}

private fun DrawScope.monthGrid(any: LocalDate, bw: Float, bh: Float, ppm: Float, events: List<CalEvent>, big: Boolean, weekStart: DayOfWeek, bars: Boolean = false) {
    val ym = YearMonth.from(any)
    val first = weekStartOf(ym.atDay(1), weekStart)
    val head = if (big) 7f else 5f
    val cw = bw / 7f; val ch = (bh - head) / 6f
    val rows = ((ch - 4f) / 3.6f).toInt().coerceAtLeast(0)
    text("${ym.monthValue}월", 1.2f, head - 1.5f, ppm, if (big) 4.2f else 3f, PaperColors.Ink, bold = true)
    for (r in 0 until 6) for (c in 0 until 7) {
        val d = first.plusDays((r * 7 + c).toLong())
        val x = c * cw; val y = head + r * ch
        if (big) drawRect(LINE, Offset(x * ppm, y * ppm), Size(cw * ppm, ch * ppm), style = Stroke(0.2f * ppm))
        val col = when { d.month != ym.month -> LINE; d.dayOfWeek == DayOfWeek.SUNDAY -> PaperColors.Sunday; else -> PaperColors.Body }
        text("${d.dayOfMonth}", x + 1.2f, y + (if (big) 3.2f else ch * 0.75f), ppm, if (big) 2.8f else (ch * 0.55f).coerceAtMost(2.6f), col)
        if (big && !bars && d.month == ym.month) eventsOn(events, d).take(rows).forEachIndexed { j, ev ->
            eventChip(ev, x + 0.4f, y + 4f + j * 3.6f, cw - 0.8f, ppm)
        }
    }
    if (big && bars) {
        val segments = MonthBars.layout(ym, first, rows, events.map { it.start to it.end })
        for (bar in segments) {
            eventChip(events[bar.index], bar.column * cw + 0.4f,
                head + bar.week * ch + 4f + bar.lane * 3.6f, bar.span * cw - 0.8f, ppm)
        }
    }
}

/** ⑫-4 종이 → 사진 → (손글씨는 바깥에서 맨 위). 폴라로이드는 흰 테두리 + 아래 캡션 띠 */
private fun DrawScope.drawPhoto(w: WidgetEntity, ppm: Float, bmp: ImageBitmap?) {
    val bw = w.box().width * ppm; val bh = w.box().height * ppm
    val hole = if (w.type == WidgetType.POLAROID) {
        drawRect(PaperColors.Paper, Offset.Zero, Size(bw, bh)); drawRect(LINE, Offset.Zero, Size(bw, bh), style = Stroke(0.3f * ppm))
        Rect(bw * PolaroidSpec.SIDE, bw * PolaroidSpec.SIDE, bw - bw * PolaroidSpec.SIDE, bh - bh * PolaroidSpec.BOTTOM)
    } else Rect(0f, 0f, bw, bh)
    if (bmp == null) {
        drawRect(PaperColors.Desk, hole.topLeft, hole.size)
        drawRect(LINE, hole.topLeft, hole.size, style = Stroke(0.3f * ppm, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2f * ppm, 1.5f * ppm))))
        text(if (w.photo != null) "사진 다시 넣기" else "＋ 사진", hole.left / ppm + 2f, hole.center.y / ppm, ppm, 3f, SOFT)
        return
    }
    val src = cropSrc(bmp.width, bmp.height, hole.width, hole.height, w.cropX, w.cropY, w.cropZoom)
    drawImage(bmp, IntOffset(src.left.roundToInt(), src.top.roundToInt()), IntSize(src.width.roundToInt(), src.height.roundToInt()),
        IntOffset(hole.left.roundToInt(), hole.top.roundToInt()), IntSize(hole.width.roundToInt(), hole.height.roundToInt()))
}

object PolaroidSpec { const val SIDE = 0.06f; const val BOTTOM = 0.24f }

/** 꽉 채우기 + 가운데(cx,cy 0~1)·배율. 사진이 액자보다 작아지지 않게 가장자리에 묶어요 (⑫-5) */
fun cropSrc(iw: Int, ih: Int, hw: Float, hh: Float, cx: Float, cy: Float, zoom: Float): Rect {
    val fill = maxOf(hw / iw, hh / ih) * zoom.coerceIn(1f, 4f)
    val sw = hw / fill; val sh = hh / fill
    val l = (cx * iw - sw / 2).coerceIn(0f, (iw - sw).coerceAtLeast(0f))
    val t = (cy * ih - sh / 2).coerceIn(0f, (ih - sh).coerceAtLeast(0f))
    return Rect(l, t, l + sw, t + sh)
}

fun DrawScope.text(s: String, xMm: Float, yMm: Float, ppm: Float, sizeMm: Float, color: Color, bold: Boolean = false, maxWidthMm: Float? = null) =
    drawIntoCanvas { c ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb(); textSize = sizeMm * ppm
            PaperTypeface.applyTo(this, if (bold) 700 else 400)
        }
        val str = maxWidthMm?.let { m -> val n = p.breakText(s, true, m * ppm, null); if (n < s.length) s.take((n - 1).coerceAtLeast(0)) + "…" else s } ?: s
        c.nativeCanvas.drawText(str, xMm * ppm, yMm * ppm, p)
    }
