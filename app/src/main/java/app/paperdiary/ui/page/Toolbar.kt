package app.paperdiary.ui.page

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.paperdiary.core.pen.PenKind
import app.paperdiary.core.pen.PenSpec
import app.paperdiary.data.db.WidgetType
import app.paperdiary.ui.theme.PaperColors
import app.paperdiary.ui.theme.PaperShapes

internal val WIDGET_MENU = listOf(
    WidgetType.TODO to "할 일", WidgetType.HABIT to "습관", WidgetType.POMODORO to "뽀모도로",
    WidgetType.MINI_CAL to "미니 달력", WidgetType.MEMO to "메모", WidgetType.PHOTO to "사진", WidgetType.POLAROID to "폴라로이드",
    WidgetType.MONTH_CAL to "월간 일정", WidgetType.WEEK_LEFT to "주간 일정 (왼쪽)", WidgetType.WEEK_RIGHT to "주간 일정 (오른쪽)", WidgetType.DAY_TIMELINE to "하루 일정",
    // v10 위클리 올인원 블록 (한 번에 넣으려면 템플릿 '위클리 올인원')
    WidgetType.WEEK_ROWS_L to "날짜 줄 (좌 3일)", WidgetType.WEEK_ROWS_R to "날짜 줄 (우 4일)",
    WidgetType.CHECKLIST to "체크리스트", WidgetType.WISHLIST to "위시리스트", WidgetType.HABIT_WEEK to "해빗 (주간)",
    WidgetType.MOOD_WEEK to "무드", WidgetType.RETRO to "주간 회고",
)

/**
 * 펜 도구 모음. 바인더 가장자리에 붙어서 속지를 가리지 않아요.
 * vertical = 왼쪽·오른쪽에 붙을 때 세로로. a = 지금 다루는 속지 (없으면 되돌리기·위젯·스티커가 꺼져요)
 * 맨 앞 핀: 누르면 고정 켜고 끄기, 길게 누르면 자리 고르기. 고정을 끄면 손잡이를 끌어 옮겨요.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Toolbar(
    a: PageActions?, vertical: Boolean, pinned: Boolean,
    onPin: () -> Unit, onChooseDock: () -> Unit,
    modifier: Modifier = Modifier, gripModifier: Modifier = Modifier,
) {
    val tool by PenTools.tool.collectAsState()
    val kind by PenTools.penKind.collectAsState()
    val pens by PenTools.pens.collectAsState()
    val finger by PenTools.fingerDraw.collectAsState()
    val myColors by PenTools.myColors.collectAsState()
    var widgetMenu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val pen = pens.getValue(kind)
    if (picker) ColorPickerDialog(pen.color, onPick = { c -> picker = false; PenTools.useNewColor(c) }, onDismiss = { picker = false })

    Surface(modifier, shape = PaperShapes.Toolbar, color = PaperColors.Paper, border = androidx.compose.foundation.BorderStroke(1.dp, PaperColors.Line)) {
        Strip(vertical) {
            // 핀 (고정) + 손잡이
            Box(
                Modifier.size(44.dp).clip(PaperShapes.Round)
                    .combinedClickable(onClick = onPin, onLongClick = onChooseDock)
                    .semantics { contentDescription = if (pinned) "도구 고정됨 · 길게 눌러 자리 고르기" else "도구 고정하기 · 길게 눌러 자리 고르기" },
                contentAlignment = Alignment.Center,
            ) { Icon(if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, tint = PaperColors.Accent, modifier = Modifier.size(20.dp)) }
            if (!pinned) Box(gripModifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.DragIndicator, "끌어서 옮기기", tint = PaperColors.Muted)
            }
            Sep(vertical)

            PenKind.entries.forEach { k ->
                ToolKey(tool == Tool.PEN && kind == k, { PenTools.tool.value = Tool.PEN; PenTools.penKind.value = k }) {
                    Icon(when (k) { PenKind.FOUNTAIN -> Icons.Default.Create; PenKind.BALL -> Icons.Default.Gesture; PenKind.HIGHLIGHTER -> Icons.Default.Brush },
                        when (k) { PenKind.FOUNTAIN -> "만년필"; PenKind.BALL -> "볼펜"; PenKind.HIGHLIGHTER -> "형광펜" })
                }
            }
            ToolKey(tool == Tool.ERASER, { PenTools.tool.value = Tool.ERASER }) { Icon(Icons.Default.AutoFixNormal, "지우개") }
            ToolKey(tool == Tool.LASSO, { PenTools.tool.value = Tool.LASSO }) {
                Canvas(Modifier.size(22.dp).semantics { contentDescription = "올가미" }) {
                    drawOval(PaperColors.Ink, Offset(2f, size.height * 0.15f), androidx.compose.ui.geometry.Size(size.width - 4f, size.height * 0.6f),
                        style = Stroke(4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))))
                }
            }
            ToolKey(tool == Tool.SELECT, { PenTools.tool.value = Tool.SELECT; a?.vm?.clearLasso() }) { Icon(Icons.Default.PanTool, "옮기기") }
            Sep(vertical)

            // DESIGN.md §5: 기본 팔레트 8색 (형광펜은 형광 4색) → 내 색 → [+] 네모판 → 스포이드
            (if (kind == PenKind.HIGHLIGHTER) PenSpec.HL_COLORS else PenSpec.PEN_COLORS).forEach { c ->
                Swatch(c, c == pen.color, Modifier.padding(3.dp).clip(PaperShapes.Round)
                    .clickable { PenTools.pickColor(c) }.semantics { contentDescription = "색 #${hexName(c)}" })
            }
            if (myColors.isNotEmpty()) Sep(vertical)
            myColors.forEach { c ->
                Swatch(c, c == pen.color, Modifier.padding(3.dp).clip(PaperShapes.Round)
                    .combinedClickable(onClick = { PenTools.pickColor(c) }, onLongClick = { PenTools.removeMyColor(c) })
                    .semantics { contentDescription = "내 색 #${hexName(c)} · 길게 눌러 지우기" })
            }
            Box(
                Modifier.padding(3.dp).size(30.dp).clip(PaperShapes.Round).border(1.dp, PaperColors.Line, PaperShapes.Round)
                    .clickable { picker = true }.semantics { contentDescription = "내 색 더하기" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Add, null, tint = PaperColors.Muted, modifier = Modifier.size(18.dp)) }
            ToolKey(tool == Tool.EYEDROPPER, { PenTools.tool.value = if (tool == Tool.EYEDROPPER) Tool.PEN else Tool.EYEDROPPER }) {
                Icon(Icons.Default.Colorize, "스포이드")
            }
            (0..2).forEach { step ->
                IconToggleButton(pen.sizeStep == step, { PenTools.pickSize(step) }) {
                    Canvas(Modifier.size(24.dp).semantics { contentDescription = "굵기 ${step + 1}" }) {
                        drawCircle(if (pen.sizeStep == step) PaperColors.Accent else PaperColors.Ink, radius = 3f + step * 4f)
                    }
                }
            }
            Sep(vertical)

            key(a) {
                val canUndo = a?.vm?.history?.canUndo?.collectAsState()?.value ?: false
                val canRedo = a?.vm?.history?.canRedo?.collectAsState()?.value ?: false
                IconButton({ a?.vm?.undo() }, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "되돌리기") }
                IconButton({ a?.vm?.redo() }, enabled = canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "다시 실행") }
            }
            Box {
                ToolKey(false, { widgetMenu = true }, enabled = a != null) { Icon(Icons.Default.Widgets, "위젯 넣기") }
                DropdownMenu(widgetMenu, { widgetMenu = false }) {
                    DropdownMenuItem({ Text("주간 일정 (양쪽)") }, { widgetMenu = false; a?.vm?.addWeek() })
                    WIDGET_MENU.forEach { (t, label) ->
                        DropdownMenuItem({ Text(label) }, {
                            widgetMenu = false
                            a?.addWidget?.invoke(t)
                        })
                    }
                }
            }
            ToolKey(false, { a?.openStickers?.invoke() }, enabled = a != null) { Icon(Icons.Default.Star, "스티커") }
            ToolKey(finger, { PenTools.fingerDraw.value = !finger }) { Icon(Icons.Default.TouchApp, "손가락으로 쓰기") }
        }
    }
}

/** 도구 단추: 고르면 강조 옅은 바탕 + 강조색 아이콘 (DESIGN.md §5 강조색 하나) */
@Composable
private fun ToolKey(on: Boolean, onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(
        Modifier.padding(2.dp).size(46.dp).clip(PaperShapes.ToolKey)
            .background(if (on) PaperColors.AccentSoft else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides when { !enabled -> PaperColors.Line; on -> PaperColors.Accent; else -> PaperColors.Ink },
        ) { content() }
    }
}

private fun hexName(c: Int) = "%06X".format(c and 0xFFFFFF)

@Composable
private fun Strip(vertical: Boolean, content: @Composable () -> Unit) {
    if (vertical) Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
    else Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun Sep(vertical: Boolean) {
    if (vertical) HorizontalDivider(Modifier.padding(vertical = 6.dp).width(28.dp), color = PaperColors.Line, thickness = 2.dp)
    else VerticalDivider(Modifier.padding(horizontal = 6.dp).height(28.dp), color = PaperColors.Line, thickness = 2.dp)
}
