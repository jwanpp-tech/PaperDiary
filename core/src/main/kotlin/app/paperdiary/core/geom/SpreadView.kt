package app.paperdiary.core.geom

/** Pan in screen pixels relative to the centre of the binder. */
data class SpreadView(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    fun change(factor: Float, fx: Float, fy: Float, dx: Float, dy: Float, w: Float, h: Float): SpreadView {
        val z = (zoom * factor).coerceIn(1f, 6f)
        fun axis(p: Float, focus: Float, delta: Float, size: Float): Float {
            val limit = size * (z - 1f) / 2
            return (focus + (p - focus) * z / zoom + delta).coerceIn(-limit, limit)
        }
        return SpreadView(z, axis(x, fx, dx, w), axis(y, fy, dy, h))
    }
}

// Compose inverts the spread transform before dispatching local pointer coordinates.
data class PageUnits(val ppm: Float, val left: Float, val top: Float) {
    fun mm(x: Float, y: Float) = Pt((x - left) / ppm, (y - top) / ppm)
}
