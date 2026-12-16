package app.paperdiary.ui.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.paperdiary.data.db.WidgetEntity
import app.paperdiary.data.db.WidgetType
import app.paperdiary.ui.page.rememberMedia
import kotlin.math.roundToInt

/** ⑫-5 사진 맞추기: 두 손가락으로 옮기기·확대(1~4배). 손을 떼고 [완료] → 되돌리기 1건 */
@Composable
fun PhotoCropDialog(w: WidgetEntity, onDone: (Float, Float, Float) -> Unit, onDismiss: () -> Unit) {
    val bmp = rememberMedia(w.photo, 1600)
    var cx by remember { mutableFloatStateOf(w.cropX) }
    var cy by remember { mutableFloatStateOf(w.cropY) }
    var zoom by remember { mutableFloatStateOf(w.cropZoom) }
    val b = w.box()
    val holeAspect = if (w.type == WidgetType.POLAROID)
        (b.width * (1 - 2 * PolaroidSpec.SIDE)) / (b.height - b.height * PolaroidSpec.BOTTOM - b.width * PolaroidSpec.SIDE)
    else b.width / b.height
    AlertDialog(onDismiss, title = { Text("사진 맞추기") }, text = {
        Box(Modifier.fillMaxWidth().aspectRatio(holeAspect)) {
            Canvas(Modifier.matchParentSize().pointerInput(bmp) {
                detectTransformGestures { _, pan, z, _ ->
                    val img = bmp ?: return@detectTransformGestures
                    zoom = (zoom * z).coerceIn(1f, 4f)
                    val src = cropSrc(img.width, img.height, size.width.toFloat(), size.height.toFloat(), cx, cy, zoom)
                    cx = (cx - pan.x * src.width / size.width / img.width).coerceIn(0f, 1f)
                    cy = (cy - pan.y * src.height / size.height / img.height).coerceIn(0f, 1f)
                }
            }) {
                val img = bmp ?: return@Canvas
                val src = cropSrc(img.width, img.height, size.width, size.height, cx, cy, zoom)
                drawImage(img, IntOffset(src.left.roundToInt(), src.top.roundToInt()), IntSize(src.width.roundToInt(), src.height.roundToInt()),
                    IntOffset.Zero, IntSize(size.width.roundToInt(), size.height.roundToInt()))
            }
        }
    }, confirmButton = { TextButton({ onDone(cx, cy, zoom) }) { Text("완료") } }, dismissButton = { TextButton(onDismiss) { Text("취소") } })
}
