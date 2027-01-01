package app.paperdiary.ui.page

import app.paperdiary.core.CalendarInk
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.ink.strokes.Stroke
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.paperdiary.AppGraph
import app.paperdiary.core.binder.PageKind
import app.paperdiary.core.geom.Box
import app.paperdiary.core.geom.Cells
import app.paperdiary.core.geom.Grid
import app.paperdiary.core.geom.Pt
import app.paperdiary.core.geom.lassoPick
import app.paperdiary.core.ink.InputCodec
import app.paperdiary.core.media.MediaRef
import app.paperdiary.core.pen.PenKind
import app.paperdiary.core.pen.PenSpec
import app.paperdiary.core.pen.PenState
import app.paperdiary.core.pen.recolor
import app.paperdiary.data.Edit
import app.paperdiary.data.EditHistory
import app.paperdiary.data.calendar.CalEvent
import app.paperdiary.data.db.FreeItemEntity
import app.paperdiary.data.db.FreeKind
import app.paperdiary.data.db.PageEntity
import app.paperdiary.data.db.StrokeEntity
import app.paperdiary.data.db.WidgetEntity
import app.paperdiary.data.db.WidgetType
import app.paperdiary.data.db.calendarDate
import app.paperdiary.data.db.calendarRange
import app.paperdiary.data.db.calendarStart
import app.paperdiary.data.db.calendarStep
import app.paperdiary.data.uuid
import app.paperdiary.core.weekly.RetroStyle
import app.paperdiary.core.weekly.WeeklyRules
import app.paperdiary.data.WeekData
import app.paperdiary.data.db.HabitEntity
import app.paperdiary.ink.InkCompat
import app.paperdiary.ui.widgets.WeeklyGeom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap

enum class Tool { PEN, LASSO, ERASER, SELECT, EYEDROPPER }

/** 화면에 그릴 획 한 개. pagePts는 고르기·지우기용 속지 좌표 */
class InkItem(val row: StrokeEntity, val stroke: Stroke, val pagePts: List<Pt>)

/** ⑩-4 잘라내기는 화면에서만 숨김. 메모리만 → 앱이 꺼지면 원본 그대로 (#203) */
object StrokeClipboard {
    enum class Mode { CUT, COPY }
    data class Clip(val mode: Mode, val srcPage: String, val ids: List<String>, val snapshot: List<StrokeEntity>? = null)
    val clip = MutableStateFlow<Clip?>(null)
    fun cancel() { clip.value = null }
}

/**
 * 펜 도구 상태. 두 면 보기에서 양쪽 속지가 같은 펜·색·굵기를 쓰고,
 * 페이지를 넘겨도 고른 펜이 그대로예요. (앱이 꺼지면 기본값으로)
 */
object PenTools {
    val tool = MutableStateFlow(Tool.PEN)
    val penKind = MutableStateFlow(PenKind.FOUNTAIN)
    val pens = MutableStateFlow(PenState.defaults())          // 펜 종류마다 마지막 색·굵기 (⑨-1)
    val fingerDraw = MutableStateFlow(false)                  // S펜이 없을 때 손가락으로 쓰기
    val pen get() = pens.value.getValue(penKind.value)

    fun pickColor(c: Int) { pens.value = pens.value + (penKind.value to pen.pick(c)) }
    fun pickSize(step: Int) { pens.value = pens.value + (penKind.value to pen.copy(sizeStep = step)) }

    /** DESIGN.md §5 내 색 (최대 8개, 새 색이 맨 앞). 앱이 시작할 때 DB에서 읽어 와요 */
    val myColors = MutableStateFlow<List<Int>>(emptyList())
    @Volatile var saveMyColors: (List<Int>) -> Unit = {}
    fun addMyColor(c: Int) { myColors.value = app.paperdiary.core.pen.addMyColor(myColors.value, c); saveMyColors(myColors.value) }
    fun removeMyColor(c: Int) { myColors.value = myColors.value - c; saveMyColors(myColors.value) }
    /** 스포이드·네모판에서 고른 색: 펜 색으로 쓰고 내 색에도 넣어요 */
    fun useNewColor(c: Int) { val o = c or (0xFF shl 24); addMyColor(o); pickColor(o); if (tool.value == Tool.EYEDROPPER) tool.value = Tool.PEN }
}

/** 펜 도구가 지금 다루는 속지 (두 면 보기에서는 마지막으로 만진 쪽). 도구 모음은 바인더 가장자리에 있어요 */
class PageActions(val vm: PageViewModel, val openStickers: () -> Unit, val addWidget: (WidgetType) -> Unit)

object ActivePage {
    val current = MutableStateFlow<PageActions?>(null)
}

sealed interface Sel {
    data class Widget(val id: String) : Sel
    data class Item(val id: String) : Sel
}

/** 올가미로 끄는 동안 화면에서만 보여 주는 변환 (손을 떼면 한 번 저장 → 되돌리기 1건) */
data class LassoXf(val dx: Float = 0f, val dy: Float = 0f, val k: Float = 1f, val anchor: Pt = Pt(0f, 0f)) {
    fun apply(p: Pt) = Pt(anchor.x + (p.x - anchor.x) * k + dx, anchor.y + (p.y - anchor.y) * k + dy)
}

sealed interface TapResult {
    data object None : TapResult
    data class PickPhoto(val widgetId: String) : TapResult
    data object NeedCalendar : TapResult
    /** v10 무드 칸: 1~5만 고르는 판을 열어요 */
    data class PickMood(val date: LocalDate, val current: Int?) : TapResult
    /** v10 해빗 이름 칸: 해빗 더하기·이름 바꾸기·숨기기 */
    data class Expense(val row: app.paperdiary.data.db.ExpenseEntity) : TapResult
    data object EditHabits : TapResult
}

sealed interface Target {
    data class OnWidget(val w: WidgetEntity) : Target
    data class OnItem(val f: FreeItemEntity) : Target
    data class Empty(val at: Pt) : Target
}

@Serializable data class TodoPayload(val done: List<Boolean> = emptyList())
@Serializable data class HabitPayload(val checks: List<List<Boolean>> = emptyList())
@Serializable data class PomodoroPayload(val done: Int = 0)

private val json = Json { ignoreUnknownKeys = true }

class PageViewModel(private val g: AppGraph, val pageId: String) : ViewModel() {
    private val repo = g.repo
    val history = EditHistory()

    val page: StateFlow<PageEntity?> = repo.dao.pageFlow(pageId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val widgets: StateFlow<List<WidgetEntity>> = repo.widgets(pageId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val items: StateFlow<List<FreeItemEntity>> = repo.items(pageId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val weekStart: StateFlow<DayOfWeek> = g.meta.weekStart               // DESIGN.md §6-4
    val monthBars = g.meta.monthBars
    fun setMonthBars(enabled: Boolean) = viewModelScope.launch { g.meta.setMonthBars(enabled) }
    fun showRetroHelp() { g.meta.showKptHelp.value = true }
    val retroStyle: StateFlow<RetroStyle> = g.meta.retroStyle            // DESIGN.md §6-2
    fun setRetroStyle(s: RetroStyle) = viewModelScope.launch { g.meta.setRetroStyle(s) }

    private fun pageDateNow() = page.value?.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** v10 위클리 블록이 보여 주는 주들 → 한 주 치 내용 (보통 한 주) */
    @OptIn(ExperimentalCoroutinesApi::class)
    val weeks: StateFlow<Map<LocalDate, WeekData>> = combine(page, widgets, weekStart) { p, ws, start ->
        val pd = p?.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ws.filter { it.type.isWeekly }.mapNotNullTo(sortedSetOf()) { WeeklyGeom.weekOf(it, pd, start) }.toList()
    }.distinctUntilChanged().flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptyMap()) else combine(list.map(g.weekly::week)) { arr -> arr.associateBy { it.start } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val allHabits: StateFlow<List<HabitEntity>> = g.weekly.allHabits().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    fun addHabit(name: String) = viewModelScope.launch { if (name.isNotBlank() && g.weekly.addHabit(name) == null) toast.tryEmit("해빗은 ${WeeklyRules.MAX_HABITS}개까지예요") }
    fun renameHabit(id: String, name: String) = viewModelScope.launch { if (name.isNotBlank()) g.weekly.renameHabit(id, name) }
    fun archiveHabit(id: String) = viewModelScope.launch { g.weekly.archiveHabit(id) }
    fun unarchiveHabit(id: String) = viewModelScope.launch { if (!g.weekly.unarchiveHabit(id)) toast.tryEmit("해빗은 ${WeeklyRules.MAX_HABITS}개까지예요") }
    /** 무드는 판에서 1~5만 골라요. 범위 밖이면 저장하지 않아요 */
    fun setMood(date: LocalDate, level: Int) = viewModelScope.launch { if (WeeklyRules.isValidMood(level)) g.weekly.setMood(date, level) }
    fun clearMood(date: LocalDate) = viewModelScope.launch { g.weekly.clearMood(date) }

    private val strokeCache = ConcurrentHashMap<String, Stroke>()
    private fun keyOf(r: StrokeEntity) = "${r.id}|${r.colorArgb}|${r.sizeMm}|${r.inputs.contentHashCode()}"

    /** ⑨-4 그리는 순서: 형광펜(0) → 펜(1), 같은 층은 쓴 순서 */
    // Dated pages have a fixed date. Only widgets with a movable anchor need a suffix.
    private fun WidgetEntity.anchor() = if (type.isCalendar) calendarDate(null) else null

    val ink: StateFlow<List<InkItem>> = combine(repo.strokes(pageId), widgets) { rows, ws ->
        val byId = ws.associateBy { it.id }
        val keep = HashSet<String>()
        rows.filter { row -> row.ownerId?.let { CalendarInk.visible(it, byId[CalendarInk.base(it)]?.anchor()) } ?: true }.sortedWith(compareBy({ it.layer }, { it.createdAt })).map { r ->
            val k = keyOf(r).also(keep::add)
            val s = strokeCache.getOrPut(k) { InkCompat.stroke(PenKind.ofFamily(r.brushFamily), r.colorArgb, r.sizeMm, r.inputs) }
            val f = r.ownerId?.let(CalendarInk::base)?.let(byId::get)?.frame()
            InkItem(r, s, InputCodec.points(r.inputs).map { p -> f?.localToPage(p) ?: p })
        }.also { strokeCache.keys.retainAll(keep) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ── 도구 (모든 속지가 같은 펜을 써요 → PenTools) ──
    val tool get() = PenTools.tool
    val penKind get() = PenTools.penKind
    val pens get() = PenTools.pens
    val fingerDraw get() = PenTools.fingerDraw
    val pen get() = PenTools.pen

    fun pickColor(c: Int) = PenTools.pickColor(c)
    fun pickSize(step: Int) = PenTools.pickSize(step)

    val lassoSel = MutableStateFlow<Set<String>>(emptySet())
    val lassoPreview = MutableStateFlow<LassoXf?>(null)
    val erasing = MutableStateFlow<Set<String>>(emptySet())
    val selection = MutableStateFlow<Sel?>(null)
    val itemPreview = MutableStateFlow<Pt?>(null)             // 위젯·스티커 끄는 동안 이동량
    val toast = MutableSharedFlow<String>(extraBufferCapacity = 4)

    val hidden: StateFlow<Set<String>> = combine(StrokeClipboard.clip, erasing) { c, e ->
        (if (c?.mode == StrokeClipboard.Mode.CUT && c.srcPage == pageId) c.ids.toSet() else emptySet()) + e
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    // ── 좌표 (⑩-6) ──
    private fun widget(id: String?) = id?.let { i -> widgets.value.firstOrNull { it.id == CalendarInk.base(i) } }
    private fun toPage(owner: String?): (Pt) -> Pt = widget(owner)?.frame()?.let { f -> { p: Pt -> f.localToPage(p) } } ?: { it }
    private fun toLocal(owner: String?): (Pt) -> Pt = widget(owner)?.frame()?.let { f -> { p: Pt -> f.pageToLocal(p) } } ?: { it }

    /** 묶음 가운데가 들어간 위젯(위에 있는 것부터)이 새 주인, 없으면 속지 (#198) */
    private fun WidgetEntity.contentHit(p: Pt) = Grid.insideWidget(frame().pageToLocal(p), box().width, box().height)

    private fun ownerAt(c: Pt): String? =
        widgets.value.filter { !it.locked || it.anchor() != null }.sortedByDescending { it.z }
            .firstOrNull { it.contentHit(c) }?.let { CalendarInk.owner(it.id, it.anchor()) }

    private fun StrokeEntity.mapped(f: (Pt) -> Pt, sizeScale: Float = 1f, page: String = pageId, owner: String? = ownerId, newId: Boolean = false) =
        copy(
            id = if (newId) uuid() else id, pageId = page, ownerId = owner,
            inkGroupId = if (newId || page != pageId || owner != ownerId) null else inkGroupId,
            sizeMm = (sizeMm * sizeScale).coerceIn(PenSpec.MIN_SIZE_MM, PenSpec.MAX_SIZE_MM),
            inputs = InputCodec.transform(inputs, f),
        )

    /** 한 획을 속지 좌표에서 f로 바꾼 뒤 새 주인 로컬로 저장 */
    private fun StrokeEntity.remapVia(f: (Pt) -> Pt, to: String?, sizeScale: Float = 1f) =
        mapped({ p -> toLocal(to)(f(toPage(ownerId)(p))) }, sizeScale, pageId, to).let { moved ->
            val center = pageBounds(listOf(moved))?.center
            moved.copy(inkGroupId = center?.let { c ->
                hitWidget(c)?.let { expenseGroup(it, it.frame().pageToLocal(c)) }
            })
        }

    // ── 저장 ──
    private suspend fun commitLocked(e: Edit) {
        if (e.isEmpty) return
        repo.applyEdit(e, forward = true)
        history.push(e)                                         // DB 성공 뒤에 이력 (#166)
    }
    private fun commit(e: Edit) = viewModelScope.launch { repo.locked { commitLocked(e) } }

    fun undo() = viewModelScope.launch {
        clearLasso()
        repo.locked {
            val e = history.popUndo() ?: run { toast.tryEmit("다른 속지의 최근 편집을 먼저 되돌려 주세요"); return@locked }
            runCatching { repo.applyEdit(e, forward = false) }.onFailure { history.restoreUndo(e); toast.tryEmit("편집 이력을 적용하지 못했어요") }
        }
    }
    fun redo() = viewModelScope.launch {
        clearLasso()
        repo.locked {
            val e = history.popRedo() ?: run { toast.tryEmit("다른 속지의 편집 이력을 확인해 주세요"); return@locked }
            runCatching { repo.applyEdit(e, forward = true) }.onFailure { history.restoreRedo(e); toast.tryEmit("편집 이력을 적용하지 못했어요") }
        }
    }

    /** ⑨-3 방금 끝난 획 (좌표 = 속지 mm) → 주인 로컬로 저장 */
    private fun expenseGroup(w: WidgetEntity, p: Pt): String? {
        if (w.type != WidgetType.WEEK_ROWS_L && w.type != WidgetType.WEEK_ROWS_R) return null
        val b = w.box()
        val layout = app.paperdiary.core.weekly.WeeklyLayout
        if (p.x !in layout.edges(b.width)[layout.SPEND]..b.width || p.y !in WeeklyGeom.HEAD_MM..b.height) return null
        val days = WeeklyGeom.days(w.type)
        val height = (b.height - WeeklyGeom.HEAD_MM) / days.count()
        val y = p.y - WeeklyGeom.HEAD_MM
        val index = (y / height).toInt().coerceAtMost(days.count() - 1)
        val date = WeeklyGeom.weekOf(w, pageDateNow(), weekStart.value)?.plusDays((days.first + index).toLong()) ?: return null
        val line = ((y - index * height) / WeeklyGeom.ROW_MM).toInt()
            .coerceAtMost(((height - 4f) / WeeklyGeom.ROW_MM).toInt().coerceAtLeast(0))
        return "${date.toEpochDay()}:${w.id}:$line"
    }

    fun confirmExpense(group: String, amount: Long) = viewModelScope.launch { g.weekly.confirmExpense(group, amount) }

    fun onInkFinished(stroke: Stroke, kind: PenKind, color: Int, sizeMm: Float, startedAt: Long, done: () -> Unit) = viewModelScope.launch {
        try {
            val c = Box.of(InkCompat.inputsOf(stroke).points.map { it.pt })?.center ?: return@launch
            val owner = ownerAt(c)
            val inputs = withContext(Dispatchers.Default) { InkCompat.inputsOf(stroke) { x, y -> toLocal(owner)(Pt(x, y)).let { it.x to it.y } } }
            val group = hitWidget(c)?.let { expenseGroup(it, it.frame().pageToLocal(c)) }
            val row = repo.newStroke(pageId, owner, inputs, kind, color, sizeMm).copy(inkGroupId = group, createdAt = startedAt)
            repo.locked { commitLocked(Edit(added = listOf(row))) }
            kotlinx.coroutines.withTimeoutOrNull(1500L) { ink.first { items -> items.any { it.row.id == row.id } } }
        } finally { done() }
    }

    // ── 지우개: 한 번 긋는 동안 모아서 한 번에 (되돌리기 1건) ──
    val eraserRadius = 1.5f
    fun eraseMove(p: Pt, rMm: Float = eraserRadius) {
        val r2 = rMm * rMm
        val hit = ink.value.filter { it.row.id !in erasing.value && it.pagePts.any { q -> (q.x - p.x).let { it * it } + (q.y - p.y).let { it * it } <= r2 } }
        if (hit.isNotEmpty()) erasing.value = erasing.value + hit.map { it.row.id }
    }
    fun eraseEnd() = viewModelScope.launch {
        val ids = erasing.value.toList(); if (ids.isEmpty()) return@launch
        repo.locked { commitLocked(Edit(removed = repo.rows(ids))) }
        erasing.value = emptySet()
    }

    // ── 올가미 (⑩) ──
    fun lassoPickLoop(loop: List<Pt>) {
        val visible = ink.value.filter { it.row.id !in hidden.value }
        lassoSel.value = lassoPick(visible.associate { it.row.id to it.pagePts }, loop)
    }
    fun lassoBounds(): Box? = Box.of(ink.value.filter { it.row.id in lassoSel.value }.flatMap { it.pagePts })
    fun clearLasso() { lassoSel.value = emptySet(); lassoPreview.value = null }

    private suspend fun rowsSel() = repo.rows(lassoSel.value.toList())        // 늘 DB 최신 획으로 (#164)
    private fun pageBounds(rows: List<StrokeEntity>) = Box.of(rows.flatMap { r -> InputCodec.points(r.inputs).map(toPage(r.ownerId)) })

    fun lassoMove(dx: Float, dy: Float) = viewModelScope.launch {
        lassoPreview.value = null
        repo.locked {
            val old = rowsSel(); if (old.isEmpty()) return@locked
            val c = pageBounds(old)!!.center.let { Pt(it.x + dx, it.y + dy) }
            val to = ownerAt(c)
            commitLocked(Edit(removed = old, added = old.map { it.remapVia({ p -> Pt(p.x + dx, p.y + dy) }, to) }))
        }
    }

    fun lassoScale(anchor: Pt, k: Float) = viewModelScope.launch {
        lassoPreview.value = null
        val kk = k.coerceIn(0.2f, 5f)
        repo.locked {
            val old = rowsSel(); if (old.isEmpty()) return@locked
            commitLocked(Edit(removed = old, added = old.map { it.remapVia({ p -> anchor + (p - anchor) * kk }, it.ownerId, sizeScale = kk) }))
        }
    }

    fun lassoColor(c: Int) = viewModelScope.launch {
        repo.locked {
            val old = rowsSel()
            commitLocked(Edit(removed = old, added = old.map { it.copy(colorArgb = recolor(it.layer, c)) }))   // 형광펜은 투명도·층 그대로
        }
    }

    fun lassoDelete() = viewModelScope.launch { repo.locked { commitLocked(Edit(removed = rowsSel())) }; clearLasso() }

    fun lassoCut() { StrokeClipboard.clip.value = StrokeClipboard.Clip(StrokeClipboard.Mode.CUT, pageId, lassoSel.value.toList()); clearLasso() }
    fun lassoCopy() {
        val selected = ink.value.filter { it.row.id in lassoSel.value }
        if (selected.isEmpty()) return
        val rows = selected.map { it.row.mapped(toPage(it.row.ownerId), owner = null) }
        StrokeClipboard.clip.value = StrokeClipboard.Clip(StrokeClipboard.Mode.COPY, pageId, rows.map { it.id }, rows)
        clearLasso()
        toast.tryEmit("복사했어요. 붙여넣을 곳을 길게 누르세요.")
    }

    /** ⑩-7 원본 속지의 위젯 변환을 DB에서 따로 읽어요 (지금 속지 widgets.value에 기대지 않음) */
    private suspend fun srcToPage(srcPage: String, rows: List<StrokeEntity>): Map<String?, (Pt) -> Pt>? {
        val ws = if (srcPage == pageId) widgets.value else repo.widgetsOf(srcPage)
        val byId = ws.associateBy { it.id }
        val owners = rows.map { it.ownerId }.toSet()
        if (owners.any { it != null && CalendarInk.base(it) !in byId }) return null                      // 원본 위젯이 사라졌으면 중단
        return owners.associateWith { o -> o?.let { byId.getValue(CalendarInk.base(it)).frame() }?.let { f -> { p: Pt -> f.localToPage(p) } } ?: { p: Pt -> p } }
    }

    /** ⑩-4 (#231·#233 고친 판) 빈 곳 길게 누르기 → 붙이기. 누른 곳이 묶음 가운데 */
    fun paste(at: Pt) = viewModelScope.launch {
        repo.locked {
            val c = StrokeClipboard.clip.value ?: return@locked
            val old = c.snapshot ?: repo.rows(c.ids)
            if (old.map { it.id }.toSet() != c.ids.toSet()) { toast.tryEmit(MSG_SRC_MISSING); return@locked }   // 하나라도 빠졌으면 전부 멈춤, 클립 유지
            val conv = srcToPage(c.srcPage, old) ?: run { toast.tryEmit(MSG_SRC_MISSING); return@locked }
            val pagePts = old.flatMap { r -> InputCodec.points(r.inputs).map(conv.getValue(r.ownerId)) }
            val center = Box.of(pagePts)!!.center
            val d = Pt(at.x - center.x, at.y - center.y)
            val owner = ownerAt(at)
            val group = hitWidget(at)?.let { expenseGroup(it, it.frame().pageToLocal(at)) }
            val copy = c.mode == StrokeClipboard.Mode.COPY
            val new = old.map { r -> r.mapped({ p -> toLocal(owner)(conv.getValue(r.ownerId)(p) + d) }, page = pageId, owner = owner, newId = copy).copy(inkGroupId = group) }
            commitLocked(if (copy) Edit(added = new) else Edit(removed = old, added = new))
            if (!copy) StrokeClipboard.cancel()                                          // 복사는 여러 번 붙일 수 있게
            lassoSel.value = new.map { it.id }.toSet()
        }
    }

    // ── 위젯 ──
    fun addWidget(type: WidgetType, onAdded: (String) -> Unit = {}) = addWidgets(listOf(type)) { onAdded(it.first()) }

    /** 주간 일정 = 왼쪽(월~수) + 오른쪽(목~일) 두 장을 한 번에 (되돌리기 1건) */
    fun addWeek() = addWidgets(listOf(WidgetType.WEEK_LEFT, WidgetType.WEEK_RIGHT))

    /**
     * 빈 칸을 찾아 위젯을 넣어요. 날짜 없는 페이지에 넣는 일정 위젯은 오늘(이번 달·이번 주)을 payload에 적어 둬요.
     */
    fun addWidgets(types: List<WidgetType>, at: Pt? = null, size: Pair<Int, Int>? = null, onAdded: (List<String>) -> Unit = {}) = viewModelScope.launch {
        repo.locked {
            val dateless = page.value?.date == null
            val today = LocalDate.now()
            val taken = repo.widgetsOf(pageId).map { it.cells() }.toMutableList()
            var z = repo.nextZ(pageId)
            val added = types.map { type ->
                val (sw, sh) = size ?: type.sizes.first()
                val spot = (if (at == null) Cells(0, 0, sw, sh).vacant(taken) else Cells(0, 0, sw, sh).covering(at, taken)) ?: run {
                    toast.tryEmit("빈칸이 부족해요. 위젯 크기를 줄이거나 다른 속지를 선택해 주세요.")
                    return@locked
                }
                taken += spot
                WidgetEntity(uuid(), pageId, type, spot.col, spot.row, sw, sh, z = z++,
                    angle = if (type == WidgetType.POLAROID) -4f else 0f,
                    payload = if (type.needsAnchor && dateless) type.calendarStart(today, weekStart.value).toString() else "")
            }
            commitLocked(Edit(wAfter = added))
            onAdded(added.map { it.id })
        }
    }

    /** 날짜 없는 페이지의 일정 위젯만: 한 단위 앞뒤로. 주간은 같은 주를 보던 왼쪽·오른쪽을 같이 옮겨요 */
    fun shiftCalendar(id: String, n: Long) = viewModelScope.launch {
        repo.locked {
            if (page.value?.date != null) return@locked
            val all = repo.widgetsOf(pageId)
            val w = all.firstOrNull { it.id == id } ?: return@locked
            val d = w.calendarDate(null) ?: return@locked
            // 주간 일정 왼쪽·오른쪽은 같이, 위클리 블록끼리도 같이 (같은 주를 보던 것만)
            fun family(t: WidgetType) = when {
                t == WidgetType.WEEK_LEFT || t == WidgetType.WEEK_RIGHT -> 1
                t.isWeekly -> 2
                else -> 0
            }
            val fam = family(w.type)
            val before = all.filter { it.id == id || (fam != 0 && it.payload == w.payload && family(it.type) == fam) }
            val after = before.map { it.copy(payload = w.type.calendarStep(d, n).toString()) }
            val anchors = before.filter { it.anchor() != null }.associateBy { it.id }
            val legacy = if (anchors.isEmpty()) emptyList() else repo.dao.strokesOfNow(pageId)
                .filter { it.ownerId in anchors }
            val dated = legacy.map { row ->
                val source = anchors.getValue(requireNotNull(row.ownerId))
                row.copy(ownerId = CalendarInk.owner(source.id, source.anchor()))
            }
            clearLasso()
            commitLocked(Edit(removed = legacy, added = dated, wBefore = before, wAfter = after))
        }
    }

    private fun WidgetEntity.cells() = Cells(col, row, spanW, spanH)

    private fun updateWidget(id: String, f: (WidgetEntity) -> WidgetEntity) = viewModelScope.launch {
        repo.locked {
            val all = repo.widgetsOf(pageId)
            val w = all.find { it.id == id } ?: return@locked
            val after = f(w)
            if (after == w) return@locked
            val others = all.filter { it.id != id }
            if (after.cells() != w.cells() && others.any { it.cells().intersects(after.cells()) }) {
                toast.tryEmit("다른 위젯과 겹쳐요. 빈칸으로 옮겨 주세요.")
                return@locked
            }
            commitLocked(Edit(wBefore = listOf(w), wAfter = listOf(after)))
        }
    }

    /** 끌어 놓으면 가장 가까운 칸으로. 위젯 글씨는 로컬 좌표라 저절로 따라와요 */
    fun moveWidgetTo(id: String, diary: app.paperdiary.data.db.DiaryEntity,
                     leaf: app.paperdiary.core.binder.Leaf, destination: PageViewModel, at: Pt? = null) = viewModelScope.launch {
        val target = g.binder.open(diary, leaf, rememberPage = false)
        if (target == pageId || target != destination.pageId) return@launch
        repo.locked {
            val src = repo.dao.page(pageId) ?: return@locked
            val dst = repo.dao.page(target) ?: return@locked
            if (src.diaryId != dst.diaryId || src.trashedAt != null || dst.trashedAt != null) return@locked
            val w = repo.widgetsOf(pageId).firstOrNull { it.id == id && !it.locked } ?: return@locked
            val occupied = repo.widgetsOf(target).map { it.cells() }
            val spot = at?.let { w.cells().covering(it, occupied) } ?: w.cells().onOtherPage(occupied)   // 끌어 놓았으면 놓은 자리 먼저
            if (spot == null) {
                toast.tryEmit("빈 칸이 없어요")
                return@locked
            }
            val date = (dst.date ?: src.date)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val payload = if (w.type.needsAnchor && date != null)
                w.type.calendarStart(date, weekStart.value).toString() else w.payload
            val moved = w.copy(pageId = target, col = spot.col, row = spot.row, payload = payload)
            val rows = repo.dao.strokesOwnedBy(pageId, id)
            val change = Edit(removed = rows, added = rows.map { it.copy(pageId = target) },
                wBefore = listOf(w), wAfter = listOf(moved))
            change.moveHistories = history to destination.history
            commitLocked(change)
            destination.history.push(change)
            clearLasso()
            selection.value = null
            toast.tryEmit(leaf.label + " 속지로 옮겼어요")
        }
    }

    fun moveWidgetBy(id: String, d: Pt) = viewModelScope.launch {
        itemPreview.value = null
        if (d.x == 0f && d.y == 0f) return@launch
        repo.locked {
            val all = repo.widgetsOf(pageId)
            val w = all.find { it.id == id && !it.locked } ?: return@locked
            val b = w.box()
            val (c, r) = Grid.snap(Pt(b.left + d.x, b.top + d.y), w.spanW, w.spanH)
            if (c == w.col && r == w.row) {
                toast.tryEmit("한 칸 이상 옮겨 주세요. 자리가 좁으면 크기를 줄여 주세요.")
                return@locked
            }
            val moved = w.copy(col = c, row = r)
            val others = all.filter { it.id != id }
            val (blocked, fixed) = others.partition { it.cells().intersects(moved.cells()) }
            val occupied = fixed.map { it.cells() }.toMutableList()
            occupied += moved.cells()
            val before = mutableListOf(w)
            val after = mutableListOf(moved)
            // A full-width block can trade places with the smaller blocks it displaces.
            for (other in blocked.sortedByDescending { it.spanW * it.spanH }) {
                val free = other.cells().vacant(occupied)
                if (other.locked || free == null || other.spanW * other.spanH > w.spanW * w.spanH) {
                    toast.tryEmit("겹치지 않게 옮길 공간이 없거나 위젯이 잠겨 있어요.")
                    return@locked
                }
                occupied += free
                before += other
                after += other.copy(col = free.col, row = free.row)
            }
            commitLocked(Edit(wBefore = before, wAfter = after))
        }
    }

    private fun WidgetEntity.resized(sw: Int, sh: Int) = copy(
        spanW = sw, spanH = sh, col = col.coerceAtMost(Grid.COLS - sw), row = row.coerceAtMost(Grid.ROWS - sh)
    )

    fun fits(w: WidgetEntity, sw: Int, sh: Int, all: List<WidgetEntity>): Boolean {
        val target = w.resized(sw, sh).cells()
        return all.none { it.id != w.id && target.intersects(it.cells()) }
    }

    fun resize(id: String, sw: Int, sh: Int) = updateWidget(id) { w ->
        if ((sw to sh) in w.type.sizes) w.resized(sw, sh) else w
    }

    fun tilt(id: String, delta: Float) = updateWidget(id) { it.copy(angle = (it.angle + delta).coerceIn(-15f, 15f)) }   // clampPolaroid ±15°
    fun toFront(id: String) = viewModelScope.launch { val z = repo.nextZ(pageId); updateWidget(id) { it.copy(z = z) } }
    fun toBack(id: String) = updateWidget(id) { w -> w.copy(z = (widgets.value.minOfOrNull { it.z } ?: 0) - 1) }
    fun toggleLock(id: String) = updateWidget(id) { it.copy(locked = !it.locked) }

    /** 위젯을 지우면 그 위 글씨도 같이 (되돌리면 함께 돌아와요 #55) */
    fun deleteWidget(id: String) = viewModelScope.launch {
        repo.locked {
            val w = widgets.value.firstOrNull { it.id == id } ?: return@locked
            commitLocked(Edit(removed = repo.dao.strokesOwnedBy(pageId, id), wBefore = listOf(w)))
        }
        selection.value = null
    }

    // ── 사진 (⑫-3) : 파일은 잠금 밖에서, DB 반영만 잠금 안에서 ──
    fun setPhoto(id: String, uri: Uri) = viewModelScope.launch {
        val hash = runCatching { g.media.importPhoto(uri) }.getOrElse { toast.tryEmit("사진을 넣지 못했어요"); return@launch }
        try { updateWidget(id) { it.copy(photo = hash, cropX = .5f, cropY = .5f, cropZoom = 1f) }.join() } finally { g.media.release(hash) }
    }
    fun clearPhoto(id: String) = updateWidget(id) { it.copy(photo = null) }
    fun setCrop(id: String, x: Float, y: Float, zoom: Float) = updateWidget(id) {
        it.copy(cropX = x.coerceIn(0f, 1f), cropY = y.coerceIn(0f, 1f), cropZoom = zoom.coerceIn(1f, 4f))
    }

    // ── 자유 요소: 스티커·글상자 (⑬) ──
    fun placeSticker(ref: String, at: Pt) = viewModelScope.launch {
        val aspect = aspectOf(ref)
        val id = uuid()
        repo.locked {
            val item = FreeItemEntity(id, pageId, FreeKind.STICKER, sticker = ref, x = at.x - 12.5f, y = at.y - 12.5f * aspect,
                w = 25f, h = 25f * aspect, z = repo.nextZ(pageId))
            commitLocked(Edit(fAfter = listOf(item)))
            g.stickers.touch(ref)                                                          // 최근 탭 순서
        }
        tool.value = Tool.SELECT; selection.value = Sel.Item(id)
    }

    fun addText(text: String, at: Pt) = viewModelScope.launch {
        repo.locked { commitLocked(Edit(fAfter = listOf(FreeItemEntity(uuid(), pageId, FreeKind.TEXT, text = text, x = at.x, y = at.y, w = 60f, h = 12f, z = repo.nextZ(pageId))))) }
    }

    private suspend fun aspectOf(ref: String): Float = MediaRef.hashOf(ref)?.let { h ->
        withContext(Dispatchers.IO) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(g.media.file(h).path, o)
            if (o.outWidth > 0) o.outHeight / o.outWidth.toFloat() else 1f
        }
    } ?: 1f

    private fun updateItem(id: String, f: (FreeItemEntity) -> FreeItemEntity?) = viewModelScope.launch {
        repo.locked {
            val it0 = items.value.firstOrNull { it.id == id } ?: return@locked
            val after = f(it0)
            commitLocked(if (after == null) Edit(fBefore = listOf(it0)) else Edit(fBefore = listOf(it0), fAfter = listOf(after)))
        }
    }

    fun moveItemBy(id: String, d: Pt) = updateItem(id) { it.copy(x = it.x + d.x, y = it.y + d.y) }.also { itemPreview.value = null }
    fun scaleItem(id: String, k: Float) = updateItem(id) {
        val w = (it.w * k).coerceIn(8f, 120f); val kk = w / it.w
        it.copy(x = it.x + (it.w - w) / 2, y = it.y + (it.h - it.h * kk) / 2, w = w, h = it.h * kk)
    }
    fun rotateItem(id: String, deg: Float) = updateItem(id) { it.copy(angle = (it.angle + deg) % 360f) }
    fun flipItem(id: String) = updateItem(id) { it.copy(flip = !it.flip) }
    fun itemToFront(id: String) = viewModelScope.launch { val z = repo.nextZ(pageId); updateItem(id) { it.copy(z = z) } }
    fun itemToBack(id: String) = updateItem(id) { f -> f.copy(z = (items.value.minOfOrNull { it.z } ?: 0) - 1) }
    fun deleteItem(id: String) = updateItem(id) { null }.also { selection.value = null }
    fun duplicateItem(id: String) = viewModelScope.launch {
        repo.locked {
            val f = items.value.firstOrNull { it.id == id } ?: return@locked
            commitLocked(Edit(fAfter = listOf(f.copy(id = uuid(), x = f.x + 5f, y = f.y + 5f, z = repo.nextZ(pageId)))))
        }
    }

    // ── 손가락 톡·길게 누르기 ──
    fun hitItem(p: Pt) = items.value.sortedByDescending { it.z }.firstOrNull { it.frame().hit(p) }
    fun hitWidget(p: Pt) = widgets.value.sortedByDescending { it.z }.firstOrNull { it.contentHit(p) }

    fun tap(p: Pt, calendarAllowed: Boolean): TapResult {
        if (tool.value == Tool.SELECT) {
            selection.value = hitItem(p)?.let { Sel.Item(it.id) } ?: hitWidget(p)?.let { Sel.Widget(it.id) }
            return TapResult.None
        }
        val w = hitWidget(p) ?: return TapResult.None
        val local = w.frame().pageToLocal(p)
        return when {
            w.type.isPhoto && w.photo == null -> TapResult.PickPhoto(w.id)
            w.type.isCalendar && !calendarAllowed -> TapResult.NeedCalendar
            // 위클리 날짜 줄 머리줄 톡 = 구글 일정 권한 묻기 (권한 없을 때만)
            (w.type == WidgetType.WEEK_ROWS_L || w.type == WidgetType.WEEK_ROWS_R) && !calendarAllowed && local.y < WeeklyGeom.HEAD_MM -> TapResult.NeedCalendar
            w.type == WidgetType.TODO -> { toggleTodo(w, local); TapResult.None }
            w.type == WidgetType.HABIT -> { toggleHabit(w, local); TapResult.None }
            w.type == WidgetType.POMODORO -> { pomodoroTap(w); TapResult.None }
            w.type.isWeekly -> weeklyTap(w, local)
            else -> TapResult.None
        }
    }

    /** v10 위클리 블록 톡. 글씨는 펜으로 쓰고, 톡은 표시 칸만 바꿔요 */
    private fun weeklyTap(w: WidgetEntity, local: Pt): TapResult {
        val start = WeeklyGeom.weekOf(w, pageDateNow(), weekStart.value) ?: return TapResult.None
        val y = local.y - WeeklyGeom.HEAD_MM
        if (y < 0) return TapResult.None
        when (w.type) {
            WidgetType.WEEK_ROWS_L, WidgetType.WEEK_ROWS_R -> {
                val group = expenseGroup(w, local) ?: return TapResult.None
                val rows = weeks.value[start]?.expenses ?: return TapResult.None
                val row = rows.find { it.inkGroupId == group } ?: return TapResult.None
                return TapResult.Expense(row)
            }
            WidgetType.CHECKLIST, WidgetType.WISHLIST -> {
                if (local.x > WeeklyGeom.MARK_MM) return TapResult.None
                val row = (y / WeeklyGeom.ROW_MM).toInt().takeIf { it < WeeklyGeom.listRows(w) } ?: return TapResult.None
                viewModelScope.launch {
                    if (w.type == WidgetType.CHECKLIST) g.weekly.toggleChecklistRow(start, row) else g.weekly.cycleWishRow(start, row)
                }
            }
            WidgetType.HABIT_WEEK -> {
                val gr = WeeklyGeom.habitGrid(w)
                val row = (y / gr.rowH).toInt()
                val habit = weeks.value[start]?.habits?.getOrNull(row)
                if (local.x < gr.nameW || habit == null) return TapResult.EditHabits
                val col = ((local.x - gr.nameW) / gr.cell).toInt().takeIf { it in 0..6 } ?: return TapResult.None
                val day = start.plusDays(col.toLong())
                val done = (day.toEpochDay() to habit.id) in weeks.value[start]?.done.orEmpty()
                viewModelScope.launch { g.weekly.setHabitDone(day, habit.id, !done) }
            }
            WidgetType.MOOD_WEEK -> {
                val col = (local.x / WeeklyGeom.moodCell(w)).toInt().coerceIn(0, 6)
                val day = start.plusDays(col.toLong())
                return TapResult.PickMood(day, weeks.value[start]?.moods?.get(day.toEpochDay()))
            }
            else -> Unit
        }
        return TapResult.None
    }

    fun longPress(p: Pt): Target = hitItem(p)?.let { Target.OnItem(it) } ?: hitWidget(p)?.let { Target.OnWidget(it) } ?: Target.Empty(p)

    private fun toggleTodo(w: WidgetEntity, local: Pt) {
        if (local.x > WidgetGeom.CHECK_COL_MM) return                       // 체크 칸만 (글씨는 펜으로)
        val row = (local.y / WidgetGeom.ROW_MM).toInt()
        val rows = WidgetGeom.todoRows(w)
        if (row !in 0 until rows) return
        val p = runCatching { json.decodeFromString<TodoPayload>(w.payload) }.getOrDefault(TodoPayload())
        val done = (p.done + List(rows) { false }).take(rows).toMutableList().also { it[row] = !it[row] }
        updateWidget(w.id) { it.copy(payload = json.encodeToString(TodoPayload(done))) }
    }

    private fun toggleHabit(w: WidgetEntity, local: Pt) {
        val g0 = WidgetGeom.habitGrid(w)
        val col = ((local.x - g0.left) / g0.cell).toInt(); val row = ((local.y - g0.top) / WidgetGeom.ROW_MM).toInt()
        if (col !in 0..6 || row !in 0 until g0.rows || local.x < g0.left) return
        val p = runCatching { json.decodeFromString<HabitPayload>(w.payload) }.getOrDefault(HabitPayload())
        val checks = List(g0.rows) { r -> (p.checks.getOrNull(r).orEmpty() + List(7) { false }).take(7) }.map { it.toMutableList() }
        checks[row][col] = !checks[row][col]
        updateWidget(w.id) { it.copy(payload = json.encodeToString(HabitPayload(checks))) }
    }

    /** 뽀모도로: 톡 = 25분 시작/멈춤, 다 끝나면 토마토 하나 */
    val pomodoroEnd = MutableStateFlow<Map<String, Long>>(emptyMap())
    private fun pomodoroTap(w: WidgetEntity) {
        val running = pomodoroEnd.value[w.id]
        if (running != null) { pomodoroEnd.value = pomodoroEnd.value - w.id; return }
        val end = System.currentTimeMillis() + 25 * 60_000L
        pomodoroEnd.value = pomodoroEnd.value + (w.id to end)
        viewModelScope.launch {
            kotlinx.coroutines.delay(25 * 60_000L)
            if (pomodoroEnd.value[w.id] == end) {
                pomodoroEnd.value = pomodoroEnd.value - w.id
                updateWidget(w.id) { cur ->
                    val p = runCatching { json.decodeFromString<PomodoroPayload>(cur.payload) }.getOrDefault(PomodoroPayload())
                    cur.copy(payload = json.encodeToString(PomodoroPayload(p.done + 1)))
                }
            }
        }
    }

    // ── 일정 (②) ──
    val events = MutableStateFlow<List<CalEvent>>(emptyList())
    fun refreshCalendar() = viewModelScope.launch {
        val p = page.value ?: return@launch
        val date = p.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val ranges = if (date != null) listOf(
            when (p.kind) {
                PageKind.MONTHLY -> YearMonth.from(date).atDay(1).let { it to it.plusMonths(1) }
                PageKind.WEEKLY -> date to date.plusDays(7)
                else -> date to date.plusDays(1)
            }
        ) else widgets.value.mapNotNull { w ->                     // 날짜 없는 페이지: 일정 위젯마다 자기 기간
            w.calendarDate(null)?.let { w.type.calendarRange(w.type.calendarStart(it, weekStart.value)) }
        }
        // 위클리 올인원 날짜 줄도 그 주 일정을 '일정 · 할 일' 칸에 보여 줘요
        val weekRows = widgets.value.filter { it.type == WidgetType.WEEK_ROWS_L || it.type == WidgetType.WEEK_ROWS_R }
            .mapNotNull { w -> WeeklyGeom.weekOf(w, date, weekStart.value)?.let { it to it.plusDays(7) } }
        val all = ranges + weekRows
        if (all.isEmpty()) { events.value = emptyList(); return@launch }
        events.value = g.calendar.events(all.minOf { it.first }, all.maxOf { it.second })
    }
    init {
        viewModelScope.launch {
            // 속지가 바뀌거나, 일정 위젯이 생기거나 날짜를 옮기면 다시 읽어요
            // 설정에서 보일 캘린더를 바꿔도 다시 읽어요
            combine(page, widgets.map { ws -> ws.filter { it.type.isCalendar || it.type == WidgetType.WEEK_ROWS_L || it.type == WidgetType.WEEK_ROWS_R }.map { it.payload } }, weekStart, g.calendar.hidden) { p, k, ws, h -> listOf(p, k, ws, h) }
                .distinctUntilChanged()
                .collect { (p) -> if (p != null) refreshCalendar() }
        }
    }

    fun saveViewport(s: Float, x: Float, y: Float) = viewModelScope.launch { repo.saveViewport(pageId, s, x, y) }

    override fun onCleared() { history.dispose() }

    companion object { const val MSG_SRC_MISSING = "원래 자리를 찾지 못했어요" }
}

/** 위젯 안 칸 크기 (그리기와 톡 판정이 같은 값을 써요) */
object WidgetGeom {
    const val ROW_MM = 8f
    const val CHECK_COL_MM = 7f
    fun todoRows(w: WidgetEntity) = (w.box().height / ROW_MM).toInt().coerceAtLeast(1)
    data class HabitGrid(val left: Float, val top: Float, val cell: Float, val rows: Int)
    fun habitGrid(w: WidgetEntity): HabitGrid {
        val b = w.box(); val left = b.width * 0.4f; val cell = (b.width - left - 2f) / 7f
        return HabitGrid(left, ROW_MM, cell, ((b.height - ROW_MM) / ROW_MM).toInt().coerceAtLeast(1))
    }
}

