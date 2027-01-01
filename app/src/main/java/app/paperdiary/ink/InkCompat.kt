package app.paperdiary.ink

import android.graphics.Canvas
import android.graphics.Matrix
import android.view.MotionEvent
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import app.paperdiary.core.ink.InputBatch
import app.paperdiary.core.ink.InputCodec
import app.paperdiary.core.ink.InputPoint
import app.paperdiary.core.pen.PenKind

/**
 * AndroidX Ink 1.0 브러시와 획 입출력 변환을 담당해요.
 *
 * 저장은 ink 내부 형식이 아니라 core InputCodec 형식이라, ink 버전이 바뀌어도 이미 쓴 필기는 그대로예요.
 */
object InkCompat {
    private val renderer by lazy { CanvasStrokeRenderer.create() }

    fun family(kind: PenKind): BrushFamily = when (kind) {
        PenKind.FOUNTAIN -> StockBrushes.pressurePen()
        PenKind.BALL -> StockBrushes.marker()
        PenKind.HIGHLIGHTER -> StockBrushes.highlighter()
    }

    /** 크기 단위 = 획 좌표 단위 = mm */
    fun brush(kind: PenKind, colorArgb: Int, sizeMm: Float): Brush =
        Brush.createWithColorIntArgb(family(kind), colorArgb, sizeMm, 0.02f)   // (family, color, size, epsilon)

    private fun toolOf(code: Int): InputToolType = when (code) {
        1 -> InputToolType.MOUSE
        2 -> InputToolType.TOUCH
        3 -> InputToolType.STYLUS
        else -> InputToolType.UNKNOWN
    }

    private fun codeOf(t: InputToolType): Int = when (t) {
        InputToolType.MOUSE -> 1
        InputToolType.TOUCH -> 2
        InputToolType.STYLUS -> 3
        else -> 0
    }

    /** 저장된 획 → 그릴 수 있는 Stroke */
    fun stroke(kind: PenKind, colorArgb: Int, sizeMm: Float, inputs: ByteArray): Stroke {
        val b = InputCodec.decode(inputs)
        val batch = MutableStrokeInputBatch()
        for (p in b.points) {
            // (type, x, y, elapsedTimeMillis, strokeUnitLengthCm, pressure, tiltRadians, orientationRadians)
            batch.add(toolOf(p.toolType), p.x, p.y, p.elapsedTimeMillis, b.strokeUnitLengthCm, p.pressure, p.tiltRadians, p.orientationRadians)
        }
        return Stroke(brush(kind, colorArgb, sizeMm), batch)
    }

    /** 방금 끝난 Stroke → 저장 형식 (좌표 변환 f를 거쳐요: 속지 mm → 주인 로컬 mm) */
    fun inputsOf(stroke: Stroke, f: (Float, Float) -> Pair<Float, Float> = { x, y -> x to y }): InputBatch {
        val src = stroke.inputs
        var unit = 0f
        val pts = (0 until src.size).map { i ->
            val s = src.get(i)
            unit = s.strokeUnitLengthCm
            val (x, y) = f(s.x, s.y)
            InputPoint(x, y, s.elapsedTimeMillis, codeOf(s.toolType), s.pressure, s.tiltRadians, s.orientationRadians)
        }
        return InputBatch(unit, pts)
    }

    fun draw(canvas: Canvas, stroke: Stroke, strokeToScreen: Matrix) {
        // The renderer needs the transform for tessellation. Canvas applies it to the path.
        val save = canvas.save()
        try {
            canvas.concat(strokeToScreen)
            renderer.draw(canvas, stroke, strokeToScreen)
        } finally { canvas.restoreToCount(save) }
    }

    // ── 쓰는 중인 획 (낮은 지연 레이어) ──

    fun start(v: InProgressStrokesView, e: MotionEvent, pointerId: Int, brush: Brush, screenToWorld: Matrix): InProgressStrokeId =
        v.startStroke(e, pointerId, brush, screenToWorld, Matrix())

    fun add(v: InProgressStrokesView, e: MotionEvent, pointerId: Int, id: InProgressStrokeId) = v.addToStroke(e, pointerId, id, null)
    fun finish(v: InProgressStrokesView, e: MotionEvent, pointerId: Int, id: InProgressStrokeId) = v.finishStroke(e, pointerId, id)
    fun cancel(v: InProgressStrokesView, id: InProgressStrokeId, e: MotionEvent) = v.cancelStroke(id, e)

    fun onFinished(v: InProgressStrokesView, cb: (Map<InProgressStrokeId, Stroke>) -> Unit) =
        v.addFinishedStrokesListener(object : InProgressStrokesFinishedListener {
            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) = cb(strokes)
        })

    fun remove(v: InProgressStrokesView, ids: Set<InProgressStrokeId>) = v.removeFinishedStrokes(ids)
}
