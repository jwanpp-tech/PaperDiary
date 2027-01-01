package app.paperdiary.core.template

import app.paperdiary.core.db.PaperBg
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** ⑭-0 템플릿 배치: 위젯·자유 요소 (ID 없음, mm·칸 좌표). 필기는 들어가지 않아요. */
@Serializable
data class Layout(val widgets: List<WidgetSlot> = emptyList(), val items: List<ItemSlot> = emptyList()) {
    fun toJson(): String = json.encodeToString(this)
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(s: String): Layout = runCatching { json.decodeFromString<Layout>(s) }.getOrDefault(Layout())
    }
}

@Serializable
data class WidgetSlot(
    val type: String, val col: Int, val row: Int, val spanW: Int, val spanH: Int,
    val angle: Float = 0f, val payload: String = "",
)

@Serializable
data class ItemSlot(
    val kind: String, val x: Float, val y: Float, val w: Float, val h: Float,
    val text: String? = null, val sticker: String? = null, val angle: Float = 0f, val flip: Boolean = false,
)

/** second가 있으면 두 쪽짜리예요: 고르면 왼쪽(layout)·오른쪽(second) 두 장이 나란히 들어가요 */
data class BuiltinTemplate(
    val id: String, val name: String, val group: String, val background: PaperBg, val art: String?, val layout: Layout,
    val second: Layout? = null,
) {
    val ref get() = "b:$id"
}

/** DESIGN.md §3 한눈에 보는 위클리 (좌 3일 · 우 4일). 칸은 4 × 6 위젯 칸 기준 */
object WeeklyAllInOne {
    val LEFT = Layout(widgets = listOf(
        WidgetSlot("WEEK_ROWS_L", 0, 0, 4, 4),
        WidgetSlot("CHECKLIST", 0, 4, 2, 2),
        WidgetSlot("WISHLIST", 2, 4, 2, 2),
    ))
    val RIGHT = Layout(widgets = listOf(
        WidgetSlot("WEEK_ROWS_R", 0, 0, 4, 4),
        WidgetSlot("HABIT_WEEK", 0, 4, 4, 1),        // M = 전체 폭
        WidgetSlot("MOOD_WEEK", 0, 5, 2, 1),         // S = 폭 1/2
        WidgetSlot("RETRO", 2, 5, 2, 1),             // S, 맨 밑 한 줄은 주간 지출 합계
    ))
}

/** ⑭-1 기본 템플릿 8종. 이름은 지우지 않고 더하기만 해요 (이미 넣은 속지가 이 이름을 가리켜요). */
object BuiltinTemplates {
    val all: List<BuiltinTemplate> = listOf(
        BuiltinTemplate("day-blocks", "데일리 타임블록", "일정", PaperBg.PLAIN, null,
            Layout(widgets = listOf(WidgetSlot("DAY_TIMELINE", 0, 0, 4, 6)))),
        BuiltinTemplate("monthly", "먼슬리", "일정", PaperBg.PLAIN, null,
            Layout(widgets = listOf(WidgetSlot("MONTH_CAL", 0, 0, 4, 6)))),
        BuiltinTemplate("reading", "독서 기록", "기록", PaperBg.LINED, "b:reading", Layout()),
        BuiltinTemplate("budget", "가계부", "기록", PaperBg.PLAIN, "b:budget", Layout()),
        BuiltinTemplate(
            "workout", "운동 기록", "기록", PaperBg.PLAIN, "b:workout",
            Layout(widgets = listOf(WidgetSlot("HABIT", 0, 4, 4, 2))),
        ),
        BuiltinTemplate("cornell", "코넬 노트", "노트", PaperBg.LINED, "b:cornell", Layout()),
        BuiltinTemplate(
            "checklist", "체크리스트", "노트", PaperBg.PLAIN, null,
            Layout(widgets = listOf(WidgetSlot("TODO", 0, 0, 4, 6))),
        ),
        BuiltinTemplate("blank", "무지", "노트", PaperBg.PLAIN, null, Layout()),
        BuiltinTemplate("lined", "줄 노트", "노트", PaperBg.LINED, null, Layout()),
        BuiltinTemplate("grid", "모눈 노트", "노트", PaperBg.GRID, null, Layout()),
        BuiltinTemplate(
            "photo_diary", "사진 일기", "꾸밈", PaperBg.LINED, null,
            Layout(widgets = listOf(WidgetSlot("POLAROID", 0, 0, 2, 2, angle = -4f), WidgetSlot("POLAROID", 2, 0, 2, 2, angle = 5f))),
        ),
        BuiltinTemplate(
            "weekly_all", "위클리 올인원", "위클리", PaperBg.PLAIN, null,
            WeeklyAllInOne.LEFT, second = WeeklyAllInOne.RIGHT,
        ),
    )
    fun byId(id: String) = all.firstOrNull { it.id == id }
}

/** ⑬-2 기본 스티커 20종 (4묶음 × 5). res/drawable/stk_<이름>.xml 과 이름이 같아요. 더하기만 해요. */
object BuiltinStickers {
    val groups: Map<String, List<String>> = linkedMapOf(
        "표시" to listOf("star", "heart", "check", "exclaim", "question"),
        "날씨" to listOf("sun", "cloud", "rain", "snow", "rainbow"),
        "기분" to listOf("smile", "cry", "angry", "sleepy", "flutter"),
        "꾸밈" to listOf("tape", "flower", "ribbon", "clip", "arrow"),
    )
    val all get() = groups.values.flatten()
}
