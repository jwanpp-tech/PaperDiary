package app.paperdiary.core.geom

import kotlin.math.cos
import kotlin.math.sin

/** 속지 위 한 점. 단위는 늘 mm예요 (A5 = 148 × 210). */
data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(k: Float) = Pt(x * k, y * k)
}

data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val center get() = Pt((left + right) / 2f, (top + bottom) / 2f)
    operator fun contains(p: Pt) = p.x in left..right && p.y in top..bottom

    companion object {
        fun of(points: Iterable<Pt>): Box? {
            val it = points.iterator()
            if (!it.hasNext()) return null
            var p = it.next()
            var l = p.x; var t = p.y; var r = p.x; var b = p.y
            while (it.hasNext()) {
                p = it.next()
                if (p.x < l) l = p.x; if (p.x > r) r = p.x
                if (p.y < t) t = p.y; if (p.y > b) b = p.y
            }
            return Box(l, t, r, b)
        }
    }
}

object Paper {
    const val WIDTH_MM = 148f
    const val HEIGHT_MM = 210f
}

/** ⑩-1 고리 안 판정 (짝홀 규칙) */
fun pointInPolygon(p: Pt, poly: List<Pt>): Boolean {
    var inside = false
    var j = poly.lastIndex
    for (i in poly.indices) {
        val a = poly[i]; val b = poly[j]
        if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
        j = i
    }
    return inside
}

/** ⑩-1 획 점이 절반 넘게 고리 안이면 골라요. points는 이미 속지 좌표(⑩-6)여야 해요. */
fun <K> lassoPick(items: Map<K, List<Pt>>, loop: List<Pt>): Set<K> {
    if (loop.size < 3) return emptySet()
    return items.filter { (_, pts) -> pts.isNotEmpty() && pts.count { pointInPolygon(it, loop) } * 2 > pts.size }.keys
}

/**
 * 위젯 한 장의 자리: 회전하지 않은 상자 + 가운데 기준 회전(도).
 * 위젯 로컬 좌표 = 회전 전 상자의 왼쪽 위를 (0,0)으로 한 mm 좌표예요.
 */
data class Frame(val box: Box, val angleDeg: Float = 0f) {
    private val rad get() = Math.toRadians(angleDeg.toDouble())

    fun localToPage(p: Pt): Pt {
        val c = box.center
        val dx = box.left + p.x - c.x; val dy = box.top + p.y - c.y
        val cs = cos(rad).toFloat(); val sn = sin(rad).toFloat()
        return Pt(c.x + dx * cs - dy * sn, c.y + dx * sn + dy * cs)
    }

    fun pageToLocal(p: Pt): Pt {
        val c = box.center
        val dx = p.x - c.x; val dy = p.y - c.y
        val cs = cos(-rad).toFloat(); val sn = sin(-rad).toFloat()
        return Pt(c.x + dx * cs - dy * sn - box.left, c.y + dx * sn + dy * cs - box.top)
    }

    /** 회전까지 고려해 속지 좌표 p가 이 위젯 위에 있는지 */
    fun hit(p: Pt): Boolean = pageToLocal(p).let { it.x in 0f..box.width && it.y in 0f..box.height }
}

/** 위젯 칸 (A5에 4 × 6칸, 바깥 여백 8mm) */
object Grid {
    const val INSET_MM = 0.7f
    fun insideWidget(p: Pt, width: Float, height: Float) =
        p.x in INSET_MM..(width - INSET_MM) && p.y in INSET_MM..(height - INSET_MM)

    const val COLS = 4
    const val ROWS = 6
    const val MARGIN = 8f
    val cellW get() = (Paper.WIDTH_MM - MARGIN * 2) / COLS
    val cellH get() = (Paper.HEIGHT_MM - MARGIN * 2) / ROWS

    fun box(col: Int, row: Int, spanW: Int, spanH: Int) = Box(
        MARGIN + col * cellW, MARGIN + row * cellH,
        MARGIN + (col + spanW) * cellW, MARGIN + (row + spanH) * cellH,
    )

    /** 끌어 놓은 자리에서 가장 가까운 칸 (밖으로 안 나가게 묶어요) */
    fun snap(topLeft: Pt, spanW: Int, spanH: Int): Pair<Int, Int> {
        val c = Math.round((topLeft.x - MARGIN) / cellW).coerceIn(0, COLS - spanW)
        val r = Math.round((topLeft.y - MARGIN) / cellH).coerceIn(0, ROWS - spanH)
        return c to r
    }
}
