package app.paperdiary.ui.drawer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.paperdiary.data.sticker.StickerRepo

/** ⑬-4 자동 분리가 안 될 때: S펜(또는 손가락)으로 테두리를 그려 오리기 */
@Composable
fun HandCutDialog(src: Bitmap, onDone: (Bitmap) -> Unit, onDismiss: () -> Unit) {
    var pts by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val img = remember(src) { src.asImageBitmap() }
    AlertDialog(onDismiss, title = { Text("손으로 오리기") }, text = {
        Column {
            Text("자동으로 오리지 못했어요. 남길 부분의 테두리를 한 번에 그려 주세요")
            Box(Modifier.fillMaxWidth().aspectRatio(src.width / src.height.toFloat()).padding(top = 8.dp)) {
                Canvas(Modifier.matchParentSize().pointerInput(Unit) {
                    detectDragGestures(onDragStart = { pts = listOf(it) }) { ch, _ -> pts = pts + ch.position }
                }) {
                    size = IntSize(this.size.width.toInt(), this.size.height.toInt())
                    drawImage(img, dstSize = size)
                    if (pts.size > 1) drawPath(Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() },
                        app.paperdiary.ui.theme.PaperColors.Accent, style = Stroke(4f))
                }
            }
        }
    }, confirmButton = {
        Row {
            TextButton({ pts = emptyList() }) { Text("다시") }
            TextButton({ if (pts.size > 2 && size.width > 0) cut(src, pts, size)?.let(onDone) }) { Text("서랍에 넣기") }
        }
    }, dismissButton = { TextButton(onDismiss) { Text("취소") } })
}

private fun cut(src: Bitmap, pts: List<Offset>, view: IntSize): Bitmap? {
    val sx = src.width / view.width.toFloat(); val sy = src.height / view.height.toFloat()
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    val path = android.graphics.Path().apply { moveTo(pts[0].x * sx, pts[0].y * sy); pts.drop(1).forEach { lineTo(it.x * sx, it.y * sy) }; close() }
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    c.drawPath(path, p)
    p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    c.drawBitmap(src, 0f, 0f, p)
    return StickerRepo.trimTransparent(out, pad = 8)
}
