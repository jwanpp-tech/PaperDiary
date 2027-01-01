package app.paperdiary.core.binder

fun spreadsOf(leaves: List<Leaf>, two: Boolean): List<List<Int>> = buildList {
    fun paired(i: Int): Boolean {
        val left = leaves.getOrNull(i) ?: return false
        val right = leaves.getOrNull(i + 1) ?: return false
        return left.isFree && right.isFree &&
            (right.key == left.key + "_R" || right.label == left.label + " (오른쪽)")
    }
    var i = 0
    while (i < leaves.size) {
        val count = if (two && i + 1 < leaves.size && (paired(i) || !paired(i + 1))) 2 else 1
        add((i until i + count).toList())
        i += count
    }
}
