package app.paperdiary.ui.page

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.paperdiary.core.pen.isPaperColor
import app.paperdiary.ui.theme.PaperColors
import app.paperdiary.ui.theme.PaperShapes
import kotlin.math.roundToInt

/**
 * DESIGN.md §5 스포이드. 속지 위를 누르면 화면을 한 번 떠서(PixelCopy: 손글씨·사진·스티커 모두) 그 자리 색을 읽어요.
 * 누르는 동안 손가락 위에 확대 동그라미, 손을 떼면 확정. 바탕·모눈이면 onPaper로 알려요.
 */
@Composable
fun EyedropperLayer(onPick: (Int) -> Unit, onPaper: () -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var at by remember { mutableStateOf<Offset?>(null) }

    fun sample(b: Bitmap, p: Offset): Int =
        b.getPixel(p.x.roundToInt().coerceIn(0, b.width - 1), p.y.roundToInt().coerceIn(0, b.height - 1))

    Canvas(
        modifier.fillMaxSize()
            .onGloballyPositioned { origin = it.positionInWindow(); area = it.size }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(); down.consume()
                    var last = down.position
                    // 떠 놓은 화면에 확대 동그라미가 찍히지 않게, 다 뜬 뒤에 동그라미를 보여 줘요
                    capture(view, origin, area) { b -> shot = b; at = last }
                    while (true) {
                        val e = awaitPointerEvent()
                        e.changes.forEach { it.consume() }
                        val c = e.changes.firstOrNull() ?: break
                        last = c.position
                        if (shot != null) at = last
                        if (!c.pressed) break
                    }
                    shot?.let { b ->
                        val c = sample(b, last)
                        if (isPaperColor(c)) onPaper() else onPick(c)
                    }
                    shot = null; at = null
                }
            }
    ) {
        val b = shot ?: return@Canvas
        val p = at ?: return@Canvas
        val r = 44.dp.toPx()
        val center = Offset(p.x, (p.y - 72.dp.toPx()).coerceAtLeast(r + 4.dp.toPx()))
        val c = Color(sample(b, p))
        val zoom = 3f
        val src = r * 2 / zoom
        val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, r)) }
        clipPath(circle) {
            drawRect(PaperColors.Paper, center - Offset(r, r), Size(r * 2, r * 2))
            drawImage(
                b.asImageBitmap(),
                srcOffset = IntOffset((p.x - src / 2).roundToInt(), (p.y - src / 2).roundToInt()),
                srcSize = IntSize(src.roundToInt(), src.roundToInt()),
                dstOffset = IntOffset((center.x - r).roundToInt(), (center.y - r).roundToInt()),
                dstSize = IntSize((r * 2).roundToInt(), (r * 2).roundToInt()),
            )
            val h = 4.dp.toPx()
            drawRect(PaperColors.Ink, center - Offset(h / 2, h / 2), Size(h, h), style = Stroke(1.dp.toPx()))
        }
        drawCircle(c, r + 3.dp.toPx(), center, style = Stroke(6.dp.toPx()))
        drawCircle(PaperColors.Line, r + 6.dp.toPx(), center, style = Stroke(1.dp.toPx()))
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private fun capture(view: android.view.View, origin: Offset, size: IntSize, done: (Bitmap) -> Unit) {
    val w = view.context.activity()?.window ?: return
    if (size.width <= 0 || size.height <= 0) return
    val bmp = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    val x = origin.x.roundToInt(); val y = origin.y.roundToInt()
    val rect = android.graphics.Rect(x, y, x + size.width, y + size.height)
    runCatching {
        PixelCopy.request(w, rect, bmp, { r -> if (r == PixelCopy.SUCCESS) done(bmp) }, Handler(Looper.getMainLooper()))
    }
}

/**
 * DESIGN.md §5 내 색 고르기: 밝기·채도 네모판 + 색상 막대 + HEX 입력.
 */
@Composable
fun ColorPickerDialog(initial: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val hsv0 = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(hsv0[0]) }
    var sat by remember { mutableFloatStateOf(hsv0[1]) }
    var value by remember { mutableFloatStateOf(hsv0[2]) }
    val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
    var hex by remember { mutableStateOf(hexOf(initial)) }
    fun syncHex() { hex = hexOf(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("내 색 더하기") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // 밝기·채도 네모판: 가로 = 채도, 세로 = 밝기
                Canvas(
                    Modifier.fillMaxWidth().height(180.dp).clip(PaperShapes.Card)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                fun set(p: Offset) {
                                    sat = (p.x / size.width).coerceIn(0f, 1f); value = 1f - (p.y / size.height).coerceIn(0f, 1f); syncHex()
                                }
                                val d = awaitFirstDown(); set(d.position)
                                while (true) { val e = awaitPointerEvent(); val c = e.changes.first(); set(c.position); c.consume(); if (!c.pressed) break }
                            }
                        }
                ) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f))))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val p = Offset(sat * size.width, (1f - value) * size.height)
                    drawCircle(Color.White, 9.dp.toPx(), p, style = Stroke(3.dp.toPx()))
                    drawCircle(Color.Black.copy(alpha = 0.4f), 10.5.dp.toPx(), p, style = Stroke(1.dp.toPx()))
                }
                // 색상 막대
                Canvas(
                    Modifier.fillMaxWidth().height(28.dp).clip(PaperShapes.Button)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                fun set(p: Offset) { hue = (p.x / size.width).coerceIn(0f, 1f) * 360f; syncHex() }
                                val d = awaitFirstDown(); set(d.position)
                                while (true) { val e = awaitPointerEvent(); val c = e.changes.first(); set(c.position); c.consume(); if (!c.pressed) break }
                            }
                        }
                ) {
                    drawRect(Brush.horizontalGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }))
                    val x = hue / 360f * size.width
                    drawRoundRect(Color.White, Offset(x - 3.dp.toPx(), 0f), Size(6.dp.toPx(), size.height), CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx()))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(PaperShapes.Round).background(Color(argb)).border(1.dp, PaperColors.Line, PaperShapes.Round))
                    OutlinedTextField(
                        hex,
                        { t ->
                            val s = t.removePrefix("#").filter { it.isLetterOrDigit() }.take(6).uppercase()
                            hex = s
                            if (s.length == 6) s.toIntOrNull(16)?.let { rgb ->
                                val f = FloatArray(3); android.graphics.Color.colorToHSV(rgb or (0xFF shl 24), f)
                                hue = f[0]; sat = f[1]; value = f[2]
                            }
                        },
                        Modifier.width(150.dp), singleLine = true, prefix = { Text("#") }, label = { Text("HEX") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    )
                }
            }
        },
        confirmButton = { TextButton({ onPick(argb) }) { Text("넣기") } },
        dismissButton = { TextButton(onDismiss) { Text("취소") } },
    )
}

private fun hexOf(c: Int) = "%06X".format(c and 0xFFFFFF)

/** 펜 색 동그라미 (고른 색은 강조색 테두리) */
@Composable
fun Swatch(c: Int, selected: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.size(30.dp)) {
        val r = size.minDimension / 2
        drawCircle(Color(c), r - if (selected) 5.dp.toPx() else 1.dp.toPx())
        if (selected) drawCircle(PaperColors.Accent, r - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
        else drawCircle(PaperColors.Line, r - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
    }
}
