package app.paperdiary.data

import app.paperdiary.core.MonthBars
import androidx.room.withTransaction
import app.paperdiary.core.binder.weekStartFromMeta
import app.paperdiary.core.db.Schema
import app.paperdiary.core.weekly.RetroStyle
import app.paperdiary.data.db.AppDatabase
import app.paperdiary.data.db.MetaEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek

/**
 * DB MetaEntity에 두는 설정 (DESIGN.md §6-2 · §6-4). 내 색(MyColorStore)처럼 같은 DB라 백업에 같이 들어가고,
 * 바꾸면 changeSeq를 올려 자동 백업이 알아채요.
 * - week_start: 1~7 (ISO 요일, 1=월), 행이 없으면 월요일. 1차에는 설정 화면이 없어요
 * - retro_style: 0 자유형 / 1 KPT, 행이 없으면 자유형
 */
class MetaPrefs(private val db: () -> AppDatabase) {
    private val _weekStart = MutableStateFlow(DayOfWeek.MONDAY)
    val weekStart: StateFlow<DayOfWeek> = _weekStart.asStateFlow()

    private val _retroStyle = MutableStateFlow(RetroStyle.FREE)
    val retroStyle: StateFlow<RetroStyle> = _retroStyle.asStateFlow()

    private val _monthBars = MutableStateFlow(false)
    val monthBars = _monthBars.asStateFlow()
    suspend fun setMonthBars(enabled: Boolean) {
        if (_monthBars.value == enabled) return
        put(MonthBars.KEY, MonthBars.encode(enabled))
        _monthBars.value = enabled
    }

    private val _openToday = MutableStateFlow(true)
    val openToday = _openToday.asStateFlow()
    suspend fun setOpenToday(enabled: Boolean) {
        put("open_today", if (enabled) 1L else 0L)
        _openToday.value = enabled
    }

    /** 앱이 시작할 때 한 번 */
    suspend fun load() {
        val dao = db().dao()
        _monthBars.value = MonthBars.enabled(dao.metaValue(MonthBars.KEY))
        _openToday.value = dao.metaValue("open_today") != 0L
        _weekStart.value = weekStartFromMeta(dao.metaValue(Schema.META_WEEK_START))
        _retroStyle.value = RetroStyle.fromMeta(dao.metaValue(Schema.META_RETRO_STYLE))
    }

    suspend fun setWeekStart(d: DayOfWeek) { put(Schema.META_WEEK_START, d.value.toLong()); _weekStart.value = d }
    val showKptHelp = MutableStateFlow(false)
    suspend fun setRetroStyle(s: RetroStyle) {
        put(Schema.META_RETRO_STYLE, s.meta)
        _retroStyle.value = s
        if (s == RetroStyle.KPT && db().dao().metaValue("kpt_help_seen") != 1L) {
            put("kpt_help_seen", 1L)
            showKptHelp.value = true
        }
    }

    private suspend fun put(key: String, value: Long) {
        val x = db()
        Locks.edit.withLock {
            x.withTransaction {
                x.dao().putMeta(listOf(MetaEntity(key, value)))
                x.dao().bumpChangeSeq()                                       // MetaEntity에는 트리거가 없어요
            }
        }
    }
}
