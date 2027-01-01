package app.paperdiary.core.geom

data class Cells(val col: Int, val row: Int, val width: Int, val height: Int) {
    fun intersects(b: Cells) = col < b.col + b.width && b.col < col + width &&
        row < b.row + b.height && b.row < row + height

    fun vacant(occupied: List<Cells>): Cells? {
        val positions = (0..Grid.ROWS - height).flatMap { y ->
            (0..Grid.COLS - width).map { x -> copy(col = x, row = y) }
        }
        return positions.filter { p -> occupied.none(p::intersects) }
            .minByOrNull { kotlin.math.abs(it.col - col) + kotlin.math.abs(it.row - row) }
    }
}
