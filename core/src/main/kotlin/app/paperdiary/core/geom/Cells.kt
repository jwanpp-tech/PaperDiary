package app.paperdiary.core.geom

data class Cells(val col: Int, val row: Int, val width: Int, val height: Int) {
    fun intersects(b: Cells) = col < b.col + b.width && b.col < col + width &&
        row < b.row + b.height && b.row < row + height

    fun covering(at: Pt, occupied: List<Cells>): Cells? {
        val colAt = ((at.x - Grid.MARGIN) / Grid.cellW).toInt().coerceIn(0, Grid.COLS - 1)
        val rowAt = ((at.y - Grid.MARGIN) / Grid.cellH).toInt().coerceIn(0, Grid.ROWS - 1)
        val center = Pt(at.x - width * Grid.cellW / 2, at.y - height * Grid.cellH / 2)
        val (x, y) = Grid.snap(center, width, height)
        return (0..Grid.ROWS - height).flatMap { r ->
            (0..Grid.COLS - width).map { c -> copy(col = c, row = r) }
        }.filter { p -> p.intersects(Cells(colAt, rowAt, 1, 1)) && occupied.none(p::intersects) }
            .minByOrNull { kotlin.math.abs(it.col - x) + kotlin.math.abs(it.row - y) }
    }

    fun onOtherPage(occupied: List<Cells>): Cells? {
        if (occupied.none(::intersects)) return this
        for (r in 0..Grid.ROWS - height) for (c in 0..Grid.COLS - width) {
            val spot = copy(col = c, row = r)
            if (occupied.none(spot::intersects)) return spot
        }
        return null
    }

    fun vacant(occupied: List<Cells>): Cells? {
        val positions = (0..Grid.ROWS - height).flatMap { y ->
            (0..Grid.COLS - width).map { x -> copy(col = x, row = y) }
        }
        return positions.filter { p -> occupied.none(p::intersects) }
            .minByOrNull { kotlin.math.abs(it.col - col) + kotlin.math.abs(it.row - row) }
    }
}
