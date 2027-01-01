package app.paperdiary.ui.widgets

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import app.paperdiary.core.DayBlocks
import app.paperdiary.data.db.WidgetEntity
import app.paperdiary.data.db.WidgetType
import app.paperdiary.data.db.calendarDate
import app.paperdiary.ui.theme.PaperColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun DrawScope.drawPageWidget(w: WidgetEntity, ppm: Float, look: WidgetLook) {
    if (w.type != WidgetType.DAY_TIMELINE || w.spanW != 4) return drawWidget(w, ppm, look)
    val date = w.calendarDate(look.pageDate) ?: return
    val now = Instant.ofEpochMilli(look.now).atZone(ZoneId.systemDefault())
    val day = DayBlocks.layout(date, look.events.map {
        DayBlocks.Event(it.title.ifBlank { "제목 없음" }, it.start, it.end, it.allDay, it.color)
    }, look.calendarAllowed)
    val width = w.box().width
    val height = w.box().height
    frame(width, height, ppm)
    val accent = PaperColors.Accent
    val muted = PaperColors.Muted
    text(date.format(DateTimeFormatter.ofPattern("M월 d일 E요일", Locale.KOREAN)), 5f, 8f, ppm, 3.6f, PaperColors.Ink, true)
    val status = when {
        !look.calendarAllowed -> "손가락으로 눌러 일정 연결"
        day.bands.isEmpty() && day.headers.isEmpty() -> "일정 없음"
        date == now.toLocalDate() -> "오늘"
        else -> "데일리 타임블록"
    }
    text(status, width - 42f, 8f, ppm, 2.6f, accent)
    text("종일", 5f, 15f, ppm, 2.4f, muted)
    day.headers.forEachIndexed { i, title ->
        val x = 15f + i * 34f
        drawRect(accent.copy(alpha = .1f), Offset(x * ppm, 11f * ppm), Size(33f * ppm, 5.5f * ppm))
        text(title, x + 1, 15f, ppm, 2.4f, PaperColors.Ink, maxWidthMm = 31f)
    }
    if (day.extra > 0) text("+" + day.extra, 118f, 15f, ppm, 2.4f, accent)
    fun y(minute: Int) = 19f + (height - 23f) * minute / 1440f
    for (hour in 0..24) {
        val top = y(hour * 60)
        drawLine(PaperColors.Line, Offset(11f * ppm, top * ppm), Offset((width - 4) * ppm, top * ppm), .18f * ppm)
        if (hour < 24) text(hour.toString().padStart(2, '0'), 5f, top + 3.5f, ppm, 2.4f, muted)
    }
    val laneWidth = 73f / ((day.bands.maxOfOrNull { it.lane } ?: 0) + 1)
    for (band in day.bands) {
        val x = 12f + laneWidth * band.lane
        val top = y(band.from)
        val h = (y(band.until) - top).coerceAtLeast(.5f)
        val color = Color(band.event.color)
        val left = Offset(x * ppm, top * ppm)
        drawRect(color.copy(alpha = .17f), left, Size(laneWidth * .98f * ppm, h * ppm))
        drawRect(color.copy(alpha = .8f), left, Size(.6f * ppm, h * ppm))
        if (laneWidth > 5f) clipRect(left.x, left.y, (x + laneWidth) * ppm, (height - 2) * ppm) {
            text(band.event.title, x + 1.5f, top + 2.6f, ppm, 2.2f, PaperColors.Ink, maxWidthMm = laneWidth - 2f)
        }
    }
    if (date == now.toLocalDate()) {
        val line = y(now.hour * 60 + now.minute) * ppm
        drawCircle(accent, .75f * ppm, Offset(11f * ppm, line))
        drawLine(accent, Offset(11f * ppm, line), Offset((width - 4) * ppm, line), .28f * ppm)
    }
}
