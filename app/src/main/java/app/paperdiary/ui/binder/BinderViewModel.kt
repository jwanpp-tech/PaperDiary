package app.paperdiary.ui.binder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.paperdiary.AppGraph
import app.paperdiary.core.binder.Leaf
import app.paperdiary.core.binder.Ordering
import app.paperdiary.core.binder.PageKind
import app.paperdiary.core.binder.Placement
import app.paperdiary.core.binder.todayTarget
import app.paperdiary.data.TemplateChoice
import app.paperdiary.data.db.DiaryEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** 넣을 자리 고르기 (⑭-3′) */
enum class Where { AFTER_CURRENT, MONTH_END, FROM_TOC, HEAD, TAIL }

class BinderViewModel(private val g: AppGraph, val diaryId: String) : ViewModel() {
    val state: StateFlow<Pair<DiaryEntity, List<Leaf>>?> =
        g.binder.spine(diaryId).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 지금 보는 속지 열쇠 (끼우기로 순서가 밀려도 같은 속지에 남기 ④-6′) */
    val currentKey = MutableStateFlow<String?>(null)
    val note = MutableStateFlow<String?>(null)

    fun pageId(d: DiaryEntity, leaf: Leaf) = g.binder.pageIdOf(d, leaf)

    /** ④-6 다이어리 열기 = 마지막 본 속지, 없으면 이번 주 */
    fun startIndex(d: DiaryEntity, s: List<Leaf>, openToday: Boolean): Int =
        (if (openToday) todayTarget(PageKind.DAILY, LocalDate.now(), s, g.binder.currentWeekStart).first else null)
            ?: s.indexOfFirst { it.key == d.lastPageKey }.takeIf { it >= 0 }
            ?: todayTarget(PageKind.WEEKLY, LocalDate.now(), s, g.binder.currentWeekStart).first ?: 0

    /** 넘김이 멈춘 속지를 '연다' → 처음이면 행·기본 위젯이 생겨요 (④-4) */
    fun settled(d: DiaryEntity, leaf: Leaf) {
        currentKey.value = leaf.key
        viewModelScope.launch { g.binder.open(d, leaf) }
    }

    /** 두 면 보기에서 펜이 다루지 않는 쪽도 열어 둬요 (행·기본 위젯만, 보던 자리는 안 바꿔요) */
    fun open(d: DiaryEntity, leaf: Leaf) { viewModelScope.launch { g.binder.open(d, leaf) } }

    /** ④-5 오늘 탭 */
    fun today(current: Leaf?, s: List<Leaf>): Int? {
        val (i, msg) = todayTarget(current?.kind ?: PageKind.WEEKLY, LocalDate.now(), s, g.binder.currentWeekStart)
        note.value = msg
        return i
    }

    fun insertDaily(d: DiaryEntity, day: LocalDate) = viewModelScope.launch { g.binder.insertDaily(d, day) }

    fun placement(where: Where, s: List<Leaf>, currentIndex: Int): Placement = when (where) {
        Where.AFTER_CURRENT -> Ordering.after(s, currentIndex)
        Where.MONTH_END -> Ordering.monthEnd(s, currentIndex)
        Where.HEAD -> Ordering.head(s)
        Where.TAIL -> Ordering.tail(s)
        Where.FROM_TOC -> error("목차에서는 placementAt를 써요")
    }

    fun placementAt(s: List<Leaf>, index: Int, before: Boolean) = if (before) Ordering.before(s, index) else Ordering.after(s, index)

    fun insertFree(d: DiaryEntity, tpl: TemplateChoice, at: Placement, then: (String) -> Unit) = viewModelScope.launch {
        val leaf = g.binder.insertFree(d, tpl, at)
        currentKey.value = leaf.key
        then(leaf.key)
    }

    fun moveFree(d: DiaryEntity, leaf: Leaf, at: Placement) = viewModelScope.launch { g.binder.moveFree(d, leaf, at) }
    fun duplicate(d: DiaryEntity, leaf: Leaf, s: List<Leaf>) = viewModelScope.launch {
        g.binder.duplicateFree(d, leaf, Ordering.after(s, s.indexOfFirst { it.key == leaf.key }))
    }
    fun rename(d: DiaryEntity, leaf: Leaf, title: String) = viewModelScope.launch { g.binder.rename(pageId(d, leaf), title) }
    fun trash(d: DiaryEntity, leaf: Leaf) = viewModelScope.launch { g.binder.trash(pageId(d, leaf)) }
    fun saveAsTemplate(d: DiaryEntity, leaf: Leaf, name: String) = viewModelScope.launch {
        g.templates.saveFromPage(pageId(d, leaf), name); note.value = "내 템플릿에 넣었어요"
    }
}
