package app.paperdiary.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.paperdiary.core.binder.PageKind
import app.paperdiary.core.binder.weekStartOf
import app.paperdiary.core.db.ExpenseState
import app.paperdiary.core.db.PaperBg
import app.paperdiary.core.db.WishState
import app.paperdiary.core.geom.Box
import app.paperdiary.core.geom.Frame
import app.paperdiary.core.geom.Grid
import java.time.DayOfWeek
import java.time.LocalDate

/*
 * DB v10. 이 파일을 바꾸면 core/.../db/Schema.kt 의 FRESH_V10 과 이전 단계(steps)도 같이 바꿔요.
 * 기본값(@ColumnInfo defaultValue)은 마이그레이션 SQL의 DEFAULT 와 글자까지 같아야 Room 검사를 통과해요.
 */

/** ① 손글씨 한 획. ownerId가 있으면 그 위젯의 로컬 mm 좌표, 없으면 속지 mm 좌표 */
@Entity(indices = [Index("pageId")])
data class StrokeEntity(
    @PrimaryKey val id: String,
    val pageId: String,
    val ownerId: String?,
    val brushFamily: String,
    val colorArgb: Int,
    val sizeMm: Float,
    @ColumnInfo(defaultValue = "1") val layer: Int = 1,          // ⑨ 0 = 형광펜, 1 = 펜
    val inputs: ByteArray,                                       // core InputCodec 형식
    val createdAt: Long,
    val inkGroupId: String? = null,                              // v10 지출 한 줄 묶음 = expense.ink_group_id (1:N)
) {
    override fun equals(other: Any?) = other is StrokeEntity && other.id == id && other.pageId == pageId &&
        other.ownerId == ownerId && other.colorArgb == colorArgb && other.sizeMm == sizeMm &&
        other.layer == layer && other.inkGroupId == inkGroupId && other.inputs.contentEquals(inputs)
    override fun hashCode() = id.hashCode()
}

/** ①·④·⑭ 속지. id = "다이어리id:열쇠" (계산으로 나와요) */
@Entity(indices = [Index(value = ["diaryId", "key"], unique = true)])
data class PageEntity(
    @PrimaryKey val id: String,
    val date: String?,
    val background: PaperBg,
    val lastScale: Float = 1f,
    val lastOffsetX: Float = 0f,
    val lastOffsetY: Float = 0f,
    @ColumnInfo(defaultValue = "0") val widgetsSeeded: Boolean = false,
    @ColumnInfo(defaultValue = "0") val version: Long = 0,
    @ColumnInfo(defaultValue = "''") val diaryId: String = "",
    @ColumnInfo(defaultValue = "'DAILY'") val kind: PageKind = PageKind.DAILY,
    @ColumnInfo(defaultValue = "''") val key: String = "",
    val art: String? = null,                                     // ⑭ 배경 그림 b:이름 / m:해시
    val title: String? = null,
    val anchorKey: String? = null,
    @ColumnInfo(defaultValue = "0") val sortKey: Double = 0.0,
    val trashedAt: Long? = null,
)

enum class WidgetType {
    WEEK_LEFT, WEEK_RIGHT, TODO, HABIT, POMODORO, MINI_CAL, MEMO, PHOTO, POLAROID,
    MONTH_CAL, DAY_TIMELINE,                                    // ④-4 먼슬리·데일리 기본 일정 위젯
    // v10 위클리 올인원 블록 (DESIGN.md §3). 내용은 위젯 payload가 아니라 v10 표에 날짜로 저장돼요
    WEEK_ROWS_L, WEEK_ROWS_R, CHECKLIST, WISHLIST, HABIT_WEEK, MOOD_WEEK, RETRO;

    val isCalendar get() = this in setOf(WEEK_LEFT, WEEK_RIGHT, MONTH_CAL, DAY_TIMELINE)
    val isWeekly get() = this in setOf(WEEK_ROWS_L, WEEK_ROWS_R, CHECKLIST, WISHLIST, HABIT_WEEK, MOOD_WEEK, RETRO)
    /** 날짜 없는 페이지에서는 payload에 기준 날짜(ISO)를 들고 있어요 */
    val needsAnchor get() = isCalendar || isWeekly
    val isPhoto get() = this == PHOTO || this == POLAROID

    /** 고를 수 있는 크기 (칸 수) */
    val sizes: List<Pair<Int, Int>> get() = when (this) {
        WEEK_LEFT, WEEK_RIGHT -> listOf(2 to 6)
        MONTH_CAL -> listOf(4 to 4, 4 to 5, 4 to 6)
        DAY_TIMELINE -> listOf(2 to 6, 1 to 6, 4 to 6)
        TODO -> listOf(2 to 2, 2 to 3, 4 to 3, 4 to 6)
        HABIT -> listOf(4 to 2, 4 to 3)
        POMODORO -> listOf(2 to 1, 2 to 2)
        MINI_CAL -> listOf(2 to 2, 1 to 1)
        MEMO -> listOf(2 to 2, 4 to 2, 4 to 4)
        PHOTO -> listOf(1 to 1, 2 to 1, 2 to 2, 4 to 2, 4 to 3)
        POLAROID -> listOf(1 to 1, 2 to 2)
        WEEK_ROWS_L, WEEK_ROWS_R -> listOf(4 to 4, 4 to 5)
        CHECKLIST, WISHLIST -> listOf(2 to 2, 2 to 3, 4 to 2)
        HABIT_WEEK -> listOf(4 to 1, 4 to 2)                      // §3-1 M = 전체 폭
        MOOD_WEEK -> listOf(2 to 1)                               // S = 폭 1/2
        RETRO -> listOf(2 to 1, 2 to 2)
    }
}

/** 일정 위젯이 보여 주는 단위의 첫날로 맞춰요 (월간 → 1일, 주간·위클리 블록 → 주 시작 요일, 하루 → 그날) */
fun WidgetType.calendarStart(d: LocalDate, weekStart: DayOfWeek): LocalDate = when {
    this == WidgetType.MONTH_CAL -> d.withDayOfMonth(1)
    this == WidgetType.WEEK_LEFT || this == WidgetType.WEEK_RIGHT || isWeekly -> weekStartOf(d, weekStart)
    else -> d
}

/** 일정 위젯의 단위만큼 앞뒤로 (월간 한 달 · 주간 한 주 · 하루 하루) */
fun WidgetType.calendarStep(d: LocalDate, n: Long): LocalDate = when {
    this == WidgetType.MONTH_CAL -> d.plusMonths(n)
    this == WidgetType.WEEK_LEFT || this == WidgetType.WEEK_RIGHT || isWeekly -> d.plusWeeks(n)
    else -> d.plusDays(n)
}

/** 일정 위젯이 가리키는 기간 [from, to) */
fun WidgetType.calendarRange(start: LocalDate): Pair<LocalDate, LocalDate> = start to calendarStep(start, 1)

/**
 * 일정 위젯이 그릴 날짜. 날짜 속지면 속지 날짜, 날짜 없는 페이지(자유 속지)면 위젯이 payload에 들고 있는 날짜(ISO)예요.
 */
fun WidgetEntity.calendarDate(pageDate: LocalDate?): LocalDate? =
    pageDate ?: if (type.needsAnchor) runCatching { LocalDate.parse(payload) }.getOrNull() else null

/** ②③⑤⑫ 칸에 붙는 위젯 */
@Entity(indices = [Index("pageId")])
data class WidgetEntity(
    @PrimaryKey val id: String,
    val pageId: String,
    val type: WidgetType,
    val col: Int,
    val row: Int,
    val spanW: Int,
    val spanH: Int,
    @ColumnInfo(defaultValue = "0") val angle: Float = 0f,
    @ColumnInfo(defaultValue = "0") val z: Int = 0,
    @ColumnInfo(defaultValue = "0") val locked: Boolean = false,
    @ColumnInfo(defaultValue = "''") val payload: String = "",
    val photo: String? = null,                                   // ⑫ 미디어 해시. null = 빈 액자
    @ColumnInfo(defaultValue = "0.5") val cropX: Float = 0.5f,
    @ColumnInfo(defaultValue = "0.5") val cropY: Float = 0.5f,
    @ColumnInfo(defaultValue = "1") val cropZoom: Float = 1f,
) {
    fun box(): Box = Grid.box(col, row, spanW, spanH)
    fun frame() = Frame(box(), angle)
}

enum class FreeKind { TEXT, STICKER }

/** ③⑬ 칸에 붙지 않는 자유 요소 (글상자 · 스티커). 늘 속지 소속 */
@Entity(indices = [Index("pageId")])
data class FreeItemEntity(
    @PrimaryKey val id: String,
    val pageId: String,
    val kind: FreeKind,
    val text: String? = null,
    val sticker: String? = null,                                 // "b:heart" / "m:<해시>"
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    @ColumnInfo(defaultValue = "0") val z: Int = 0,
    @ColumnInfo(defaultValue = "0") val angle: Float = 0f,
    @ColumnInfo(defaultValue = "0") val flip: Boolean = false,
) {
    fun frame() = Frame(Box(x, y, x + w, y + h), angle)
}

/** ④ 다이어리 한 권 */
@Entity
data class DiaryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val cover: Int,
    val startMonth: String,
    val months: Int,
    @ColumnInfo(defaultValue = "'MW'") val kinds: String = "MW",
    @ColumnInfo(defaultValue = "0") val shelfOrder: Int = 0,
    val lastPageKey: String? = null,
    val createdAt: Long,
)

/** ⑪-3′ 변경 번호 (트리거가 올려요) */
@Entity
data class MetaEntity(@PrimaryKey val key: String, val value: Long)

/** ⑬ 스티커 서랍 */
@Entity
data class StickerEntity(
    @PrimaryKey val ref: String,
    val addedAt: Long,
    @ColumnInfo(defaultValue = "0") val lastUsed: Long = 0,
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
)

/** ⑭ 내 템플릿 (기본 템플릿은 코드 목록) */
@Entity
data class TemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val background: PaperBg,
    val art: String?,
    val layoutJson: String,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val lastUsed: Long = 0,
)

// ── v10 위클리 블록 (DESIGN.md §3 · §6-2 · §6-4). date = LocalDate.toEpochDay() ──

/** §3 위시리스트 한 줄. date = 그 주 첫날 */
@Entity(tableName = "wish_item", indices = [Index("date")])
data class WishItemEntity(
    @PrimaryKey val id: String,
    val date: Long,
    val text: String? = null,
    @ColumnInfo(defaultValue = "'THINKING'") val state: WishState = WishState.THINKING,
    @ColumnInfo(defaultValue = "0") val sort: Int = 0,
)

/** §3 체크리스트 한 줄. date = 그 주 첫날 */
@Entity(tableName = "checklist_item", indices = [Index("date")])
data class ChecklistItemEntity(
    @PrimaryKey val id: String,
    val date: Long,
    val text: String? = null,
    @ColumnInfo(defaultValue = "0") val done: Boolean = false,
    @ColumnInfo(defaultValue = "0") val sort: Int = 0,
)

/** §6-4 해빗 이름 (최대 5줄은 화면 규칙) */
@Entity(tableName = "habit")
data class HabitEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(defaultValue = "0") val sort: Int = 0,
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
)

/** §6-4 해빗 하루 체크. (date, habit_id) 유일 */
@Entity(tableName = "habit_check", primaryKeys = ["date", "habit_id"], indices = [Index("date")])
data class HabitCheckEntity(
    val date: Long,
    @ColumnInfo(name = "habit_id") val habitId: String,
    @ColumnInfo(defaultValue = "0") val done: Boolean = false,
)

/** §6-4 무드 (하루 하나, level 1~5) */
@Entity(tableName = "mood")
data class MoodEntity(
    @PrimaryKey val date: Long,
    val level: Int,
    val note: String? = null,
)

/**
 * §6-3 지출 한 줄. (date, ink_group_id) 유일, 획은 StrokeEntity.inkGroupId로 이 줄을 가리켜요.
 * amount는 원 단위, 숫자를 못 읽으면 null (state = NEEDS_CHECK)
 */
@Entity(tableName = "expense", primaryKeys = ["date", "ink_group_id"], indices = [Index("ink_group_id")])
data class ExpenseEntity(
    val date: Long,
    @ColumnInfo(name = "ink_group_id") val inkGroupId: String,
    val amount: Long? = null,
    val memo: String? = null,
    val state: ExpenseState,
)

val COVERS = listOf(0xFFF6D6D6, 0xFFFBE7C6, 0xFFCFE3D4, 0xFFD5E3F0, 0xFFE3D9F0)   // 분홍·버터·세이지·하늘·라벤더
