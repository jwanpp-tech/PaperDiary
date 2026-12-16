package app.paperdiary.data

import androidx.room.withTransaction
import app.paperdiary.core.binder.weekStartFromMeta
import app.paperdiary.core.db.Schema
import app.paperdiary.data.db.AppDatabase
import app.paperdiary.data.db.MetaEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.DayOfWeek

/**
 * DESIGN.md §6-4 주 시작 요일. MetaEntity 'week_start' = 1~7 (ISO 요일, 1=월), 행이 없으면 월요일.
 * 내 색(MyColorStore)처럼 같은 DB라 백업에 같이 들어가고, 바꾸면 changeSeq를 올려요.
 * 1차에는 설정 화면이 없어서 save를 부르는 곳은 아직 없어요.
 */
class WeekStartStore(private val db: () -> AppDatabase) {
    private val _day = MutableStateFlow(DayOfWeek.MONDAY)
    val day: StateFlow<DayOfWeek> = _day.asStateFlow()

    suspend fun load(): DayOfWeek =
        weekStartFromMeta(db().dao().metaValue(Schema.META_WEEK_START)).also { _day.value = it }

    suspend fun save(d: DayOfWeek) {
        val x = db()
        x.withTransaction {
            x.dao().putMeta(listOf(MetaEntity(Schema.META_WEEK_START, d.value.toLong())))
            x.dao().bumpChangeSeq()
        }
        _day.value = d
    }
}
