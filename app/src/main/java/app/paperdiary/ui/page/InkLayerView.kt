package app.paperdiary.ui.page

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.Stroke
import app.paperdiary.core.geom.Pt
import app.paperdiary.core.pen.PenKind
import app.paperdiary.ink.InkCompat
import kotlin.math.hypot

/**
 * 속지 맨 위 투명 층. 모든 터치를 여기서 받아 나눠요.
 * - S펜(또는 '손가락으로 쓰기'): 펜 · 지우개 · 올가미
 * - 손가락: 톡 · 길게 누르기 · 끌기(넘기기/옮기기) · 두 손가락 확대
 * 쓰는 중인 획은 InProgressStrokesView(낮은 지연)가 그리고, 끝나면 DB에 저장된 뒤 지워요.
 */
@SuppressLint("ViewConstructor")
class InkLayerView(ctx: Context, var cb: Callbacks) : FrameLayout(ctx) {

    interface Callbacks {
        val tool: Tool
        val fingerDraw: Boolean
        val penKind: PenKind
        val penColor: Int            // 형광펜이면 투명도 포함
        val penSizeMm: Float
        fun screenToMm(x: Float, y: Float): Pt
        fun screenToWorld(): Matrix
        fun mmPerPx(): Float

        fun onInkFinished(stroke: Stroke, kind: PenKind, color: Int, sizeMm: Float, startedAt: Long, done: () -> Unit)
        fun eraseMove(p: Pt)
        fun eraseEnd()

        fun lassoLoop(points: List<Pt>, finished: Boolean)
        /** 0 = 선택 밖, 1 = 선택 안(옮기기), 2 = 크기 손잡이 */
        fun lassoHit(p: Pt): Int
        fun lassoPreview(dx: Float, dy: Float, k: Float)
        fun lassoMoveEnd(dx: Float, dy: Float)
        fun lassoScaleEnd(k: Float)

        fun tap(p: Pt)
        fun longPress(p: Pt, screenX: Float, screenY: Float)
        fun pan(dxPx: Float, dyPx: Float)
        fun zoom(factor: Float, focusX: Float, focusY: Float)
        fun gestureEnd()
        /** 고른 위젯·스티커 위에서 시작한 손가락 끌기면 true */
        fun selectDragStart(p: Pt): Boolean
        /** [wx], [wy] = 손가락의 창 좌표 px (다른 속지에 놓기, #259) */
        fun selectDrag(d: Pt, wx: Float, wy: Float)
        fun selectDragEnd(d: Pt, wx: Float, wy: Float)
    }

    private enum class Mode { NONE, DRAW, ERASE, LOOP, MOVE_SEL, SCALE_SEL, FINGER }

    val strokes = InProgressStrokesView(ctx)
    private val started = mutableMapOf<InProgressStrokeId, Long>()
    private val meta = HashMap<InProgressStrokeId, Triple<PenKind, Int, Float>>()

    private var mode = Mode.NONE
    private var strokeId: InProgressStrokeId? = null
    private var pointerId = -1
    private val loop = ArrayList<Pt>()
    private var start = Pt(0f, 0f)
    private var anchor = Pt(0f, 0f)
    private var selDragging = false
    private var selDelta = Pt(0f, 0f)

    init {
        addView(strokes, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        InkCompat.onFinished(strokes) { done ->
            done.forEach { (id, stroke) ->
                val (k, c, s) = meta.remove(id) ?: return@forEach
                cb.onInkFinished(stroke, k, c, s, started.remove(id) ?: System.currentTimeMillis()) { postOnAnimation { InkCompat.remove(strokes, setOf(id)); traces.remove(id); invalidate() } }
            }
        }
    }

    private val scale = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { cb.zoom(d.scaleFactor, d.focusX, d.focusY); return true }
    })

    // The page origin moves during a drag. Measure motion in display pixels.
    private var lastX = 0f
    private var lastY = 0f
    private var multiTouch = false
    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            lastX = e.rawX; lastY = e.rawY; multiTouch = false
            selDelta = Pt(0f, 0f)
            selDragging = cb.selectDragStart(cb.screenToMm(e.x, e.y))
            return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean { cb.tap(cb.screenToMm(e.x, e.y)); return true }
        override fun onLongPress(e: MotionEvent) { cb.longPress(cb.screenToMm(e.x, e.y), e.x, e.y) }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scale.isInProgress) return true
            if (selDragging) {
                val k = cb.mmPerPx(); selDelta = Pt(selDelta.x - dx * k, selDelta.y - dy * k)
                val (wx, wy) = inWindow(e2); cb.selectDrag(selDelta, wx, wy)
            } else if (!multiTouch) {
                val x = e2.rawX
                val y = e2.rawY
                if (kotlin.math.hypot(x - lastX, y - lastY) >= 1.5f) {
                    cb.pan(x - lastX, y - lastY)
                    lastX = x; lastY = y
                }
            }
            return true
        }
    })

    override fun onInterceptTouchEvent(ev: MotionEvent) = true

    private val loc = IntArray(2)
    private fun inWindow(e: MotionEvent): Pair<Float, Float> { getLocationInWindow(loc); return (e.x + loc[0]) to (e.y + loc[1]) }

    private fun isPen(e: MotionEvent, i: Int = e.actionIndex): Boolean {
        val t = e.getToolType(i)
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER || cb.fingerDraw
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            mode = when {
                !isPen(e) || cb.tool == Tool.SELECT -> Mode.FINGER
                // ⑩ S펜 옆 버튼은 한 동작만: 올가미 모드면 무시, 아니면 임시 지우개 (#228)
                cb.tool == Tool.LASSO -> when (cb.lassoHit(cb.screenToMm(e.x, e.y))) { 2 -> Mode.SCALE_SEL; 1 -> Mode.MOVE_SEL; else -> Mode.LOOP }
                cb.tool == Tool.ERASER -> Mode.ERASE
                e.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY) || e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER -> Mode.ERASE
                else -> Mode.DRAW
            }
            pointerId = e.getPointerId(0)
        }
        return when (mode) {
            Mode.FINGER -> finger(e)
            Mode.DRAW -> draw(e)
            Mode.ERASE -> { if (e.actionMasked == MotionEvent.ACTION_MOVE || e.actionMasked == MotionEvent.ACTION_DOWN) cb.eraseMove(cb.screenToMm(e.x, e.y)); endIfUp(e) { cb.eraseEnd() }; true }
            Mode.LOOP -> lassoLoop(e)
            Mode.MOVE_SEL, Mode.SCALE_SEL -> lassoDrag(e)
            Mode.NONE -> false
        }
    }

    private fun finger(e: MotionEvent): Boolean {
        if (e.pointerCount > 1) multiTouch = true
        scale.onTouchEvent(e); gestures.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (selDragging) {
                val (wx, wy) = inWindow(e)
                if (e.actionMasked == MotionEvent.ACTION_CANCEL) cb.selectDragEnd(Pt(0f, 0f), -1f, -1f) else cb.selectDragEnd(selDelta, wx, wy)
            }
            selDragging = false
            cb.gestureEnd(); mode = Mode.NONE
        }
        return true
    }

    // Keep a page-space trace through surface resizes and the asynchronous DB handoff.
    private class Trace(val path: android.graphics.Path, val color: Int, val mm: Float)
    private val traces = linkedMapOf<InProgressStrokeId, Trace>()

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        if (traces.isEmpty()) return
        val worldToView = Matrix()
        if (!cb.screenToWorld().invert(worldToView)) return
        val save = canvas.save()
        canvas.concat(worldToView)
        for (trace in traces.values) canvas.drawPath(trace.path, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = trace.color
            strokeWidth = trace.mm
            style = android.graphics.Paint.Style.STROKE
            strokeJoin = android.graphics.Paint.Join.ROUND
            strokeCap = android.graphics.Paint.Cap.ROUND
        })
        canvas.restoreToCount(save)
    }

    private fun draw(e: MotionEvent): Boolean {
        val i = e.findPointerIndex(pointerId)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val (k, c, s) = Triple(cb.penKind, cb.penColor, cb.penSizeMm)
                strokeId = InkCompat.start(strokes, e, pointerId, InkCompat.brush(k, c, s), cb.screenToWorld()).also { meta[it] = Triple(k, c, s); started[it] = System.currentTimeMillis() - (android.os.SystemClock.uptimeMillis() - e.eventTime) }
                val p = cb.screenToMm(e.x, e.y)
                traces[requireNotNull(strokeId)] = Trace(android.graphics.Path().apply {
                    moveTo(p.x, p.y); lineTo(p.x + .001f, p.y)
                }, c, s)
                invalidate()
                requestUnbufferedDispatch(e)
            }
            MotionEvent.ACTION_MOVE -> strokeId?.let { if (i >= 0) {
                InkCompat.add(strokes, e, pointerId, it)
                val p = cb.screenToMm(e.getX(i), e.getY(i))
                traces[it]?.path?.lineTo(p.x, p.y)
                invalidate()
            } }
            MotionEvent.ACTION_POINTER_DOWN -> cancelStroke(e)              // 두 번째 손가락 = 쓰기 취소 (손바닥·확대)
            MotionEvent.ACTION_UP -> { strokeId?.let { InkCompat.finish(strokes, e, pointerId, it) }; strokeId = null; mode = Mode.NONE }
            MotionEvent.ACTION_CANCEL -> cancelStroke(e)
        }
        return true
    }

    private fun cancelStroke(e: MotionEvent) {
        strokeId?.let { InkCompat.cancel(strokes, it, e); meta.remove(it); started.remove(it); traces.remove(it); invalidate() }
        strokeId = null; mode = Mode.NONE
    }

    private val hold = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onLongPress(e: MotionEvent) {
            if (mode != Mode.LOOP || !isAttachedToWindow) return
            mode = Mode.NONE
            loop.clear()
            cb.lassoLoop(emptyList(), false)
            cb.longPress(cb.screenToMm(e.x, e.y), e.x, e.y)
        }
    })

    private fun lassoLoop(e: MotionEvent): Boolean {
        hold.onTouchEvent(e)
        val p = cb.screenToMm(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { loop.clear(); loop += p; cb.lassoLoop(loop.toList(), false) }
            MotionEvent.ACTION_MOVE -> { loop += p; cb.lassoLoop(loop.toList(), false) }
            MotionEvent.ACTION_UP -> { cb.lassoLoop(loop.toList(), true); loop.clear(); mode = Mode.NONE }
            MotionEvent.ACTION_CANCEL -> { loop.clear(); cb.lassoLoop(emptyList(), true); mode = Mode.NONE }
        }
        return true
    }

    /** 끄는 동안 미리 보기만, 손을 뗄 때 한 번 저장 (⑩-3) */
    private fun lassoDrag(e: MotionEvent): Boolean {
        val p = cb.screenToMm(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { start = p; anchor = selectionAnchor ?: p }
            MotionEvent.ACTION_MOVE -> if (mode == Mode.MOVE_SEL) cb.lassoPreview(p.x - start.x, p.y - start.y, 1f) else cb.lassoPreview(0f, 0f, ratio(p))
            MotionEvent.ACTION_UP -> { if (mode == Mode.MOVE_SEL) cb.lassoMoveEnd(p.x - start.x, p.y - start.y) else cb.lassoScaleEnd(ratio(p)); mode = Mode.NONE }
            MotionEvent.ACTION_CANCEL -> { cb.lassoPreview(0f, 0f, 1f); mode = Mode.NONE }
        }
        return true
    }

    /** 크기 바꿀 때 고정점 = 선택 상자 왼쪽 위 (PageScreen이 넣어 줘요) */
    var selectionAnchor: Pt? = null

    private fun ratio(p: Pt): Float {
        val d0 = hypot(start.x - anchor.x, start.y - anchor.y); val d1 = hypot(p.x - anchor.x, p.y - anchor.y)
        return if (d0 < 0.5f) 1f else d1 / d0
    }

    private inline fun endIfUp(e: MotionEvent, f: () -> Unit) {
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) { f(); mode = Mode.NONE }
    }
}
