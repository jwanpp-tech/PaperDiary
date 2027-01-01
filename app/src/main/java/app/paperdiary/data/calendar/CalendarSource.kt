package app.paperdiary.data.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

data class CalEvent(val title: String, val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean, val color: Int)

/** 기기에 있는 캘린더 하나 (설정에서 보일지 고르는 단위) */
data class CalInfo(val id: Long, val name: String, val account: String, val color: Int)

/** ② 기기에 동기화된 구글 일정 읽기 (CalendarContract). 쓰기는 E단계 */
class CalendarSource(private val ctx: Context) {
    fun hasPermission() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    // 설정에서 끈 캘린더 id. 앱 설정(SharedPreferences)에만 두고 DB는 안 건드려요
    private val prefs = ctx.getSharedPreferences("calendar", Context.MODE_PRIVATE)
    private val _hidden = MutableStateFlow(prefs.getStringSet("hidden", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet())
    val hidden: StateFlow<Set<Long>> = _hidden.asStateFlow()
    fun setShown(id: Long, shown: Boolean) {
        val next = if (shown) _hidden.value - id else _hidden.value + id
        prefs.edit().putStringSet("hidden", next.map { it.toString() }.toSet()).apply()
        _hidden.value = next
    }

    /** 기기에 있는 캘린더 목록 (계정 · 이름 순) */
    suspend fun calendars(): List<CalInfo> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        val proj = arrayOf(
            CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.CALENDAR_COLOR,
        )
        runCatching {
            ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, proj, "${CalendarContract.Calendars.VISIBLE} = 1", null, null)?.use { c ->
                buildList { while (c.moveToNext()) add(CalInfo(c.getLong(0), c.getString(1) ?: "(이름 없음)", c.getString(2) ?: "", c.getInt(3))) }
            }.orEmpty().sortedWith(compareBy({ it.account }, { it.name }))
        }.getOrDefault(emptyList())
    }

    suspend fun events(from: LocalDate, toExclusive: LocalDate): List<CalEvent> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        val zone = ZoneId.systemDefault()
        val begin = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = toExclusive.atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin); ContentUris.appendId(it, end)
        }.build()
        val proj = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.DISPLAY_COLOR, CalendarContract.Instances.CALENDAR_ID,
        )
        val off = _hidden.value
        runCatching {
            ctx.contentResolver.query(uri, proj, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        if (c.getLong(5) in off) continue
                        val allDay = c.getInt(3) == 1
                        val z = if (allDay) ZoneOffset.UTC else zone        // 종일 일정은 UTC 자정 기준이에요
                        add(
                            CalEvent(
                                title = c.getString(0) ?: "(제목 없음)",
                                start = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(1)), z),
                                end = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(2)), z),
                                allDay = allDay, color = c.getInt(4),
                            )
                        )
                    }
                }.distinctBy { Triple(it.title.trim(), it.start, it.end) }   // 여러 캘린더에 같은 일정(예: 공휴일)이 있으면 한 번만
            }.orEmpty()
        }.getOrDefault(emptyList())
    }
}
