package app.paperdiary.data

import androidx.room.withTransaction
import app.paperdiary.data.db.AppDatabase
import app.paperdiary.data.db.MetaEntity

/**
 * DESIGN.md §5 내 색 (최대 8개). MetaEntity에 'pen.my.N' = ARGB로 둬요.
 * 같은 DB라 백업(.pdiary)에 그대로 들어가고, 바꾸면 changeSeq를 올려 자동 백업이 알아채요.
 */
class MyColorStore(private val db: () -> AppDatabase) {
    suspend fun load(): List<Int> = db().dao().myColorRows()
        .sortedBy { it.key.removePrefix("pen.my.").toIntOrNull() ?: 0 }
        .map { it.value.toInt() }

    suspend fun save(colors: List<Int>) {
        val d = db()
        d.withTransaction {
            d.dao().clearMyColors()
            d.dao().putMeta(colors.mapIndexed { i, c -> MetaEntity("pen.my.$i", c.toLong() and 0xFFFFFFFFL) })
            d.dao().bumpChangeSeq()
        }
    }
}
