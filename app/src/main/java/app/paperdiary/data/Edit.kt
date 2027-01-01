package app.paperdiary.data

import app.paperdiary.core.media.MediaRef
import app.paperdiary.data.db.FreeItemEntity
import app.paperdiary.data.db.StrokeEntity
import app.paperdiary.data.db.WidgetEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import java.util.Collections
import java.util.UUID

fun uuid(): String = UUID.randomUUID().toString()
fun now(): Long = System.currentTimeMillis()

/**
 * 되돌리기 1건 = 한 트랜잭션.
 * 앞으로: before 행을 지우고 after 행을 넣어요. 뒤로: 그 반대.
 * 획(removed/added) · 위젯(wBefore/wAfter) · 자유 요소(fBefore/fAfter)를 한 번에 담아요.
 */
data class Edit(
    val removed: List<StrokeEntity> = emptyList(),
    val added: List<StrokeEntity> = emptyList(),
    val wBefore: List<WidgetEntity> = emptyList(),
    val wAfter: List<WidgetEntity> = emptyList(),
    val fBefore: List<FreeItemEntity> = emptyList(),
    val fAfter: List<FreeItemEntity> = emptyList(),
) {
    // The same move sits in both page histories. Never replay it over newer edits.
    var moveHistories: Pair<EditHistory, EditHistory>? = null
    val isEmpty get() = removed.isEmpty() && added.isEmpty() && wBefore.isEmpty() && wAfter.isEmpty() && fBefore.isEmpty() && fAfter.isEmpty()

    /** ⑨-5 닿은 속지 → 버전 올리기 */
    val pages: List<String>
        get() = (removed.map { it.pageId } + added.map { it.pageId } + wBefore.map { it.pageId } +
            wAfter.map { it.pageId } + fBefore.map { it.pageId } + fAfter.map { it.pageId }).filter { it.isNotEmpty() }.distinct()

    /** ⑬-5′ 되돌리기 목록이 붙잡고 있는 그림 (정리에서 빼요) */
    val media: Set<String>
        get() = buildSet {
            (wBefore + wAfter).mapNotNullTo(this) { it.photo }
            (fBefore + fAfter).mapNotNullTo(this) { MediaRef.hashOf(it.sticker) }
        }
}

/** 속지 하나의 되돌리기/다시 실행 목록 (메모리만) */
class EditHistory(private val limit: Int = 200) {
    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()
    val canUndo = MutableStateFlow(false)
    val canRedo = MutableStateFlow(false)

    init { LiveHistories.all += this }

    fun push(e: Edit) {
        undo.addLast(e); if (undo.size > limit) undo.removeFirst()
        discardRedo()
        sync()
    }

    // A new edit invalidates the old branch on both sides of a move.
    private fun discardRedo() {
        if (redo.isEmpty()) return
        val abandoned = redo.toList()
        redo.clear()
        sync()
        for (edit in abandoned) {
            val pair = edit.moveHistories ?: continue
            val other = if (pair.first === this) pair.second else pair.first
            if (other.redo.any { it === edit }) other.discardRedo()
        }
    }
    private fun transfer(e: Edit, backwards: Boolean): Edit? {
        val pair = e.moveHistories
        val histories = if (pair == null) listOf(this) else listOf(pair.first, pair.second)
        if (histories.any { (if (backwards) it.undo else it.redo).lastOrNull() !== e }) return null
        for (h in histories) {
            if (backwards) h.redo.addLast(h.undo.removeLast()) else h.undo.addLast(h.redo.removeLast())
            h.sync()
        }
        return e
    }
    fun popUndo() = undo.lastOrNull()?.let { transfer(it, true) }
    fun popRedo() = redo.lastOrNull()?.let { transfer(it, false) }
    fun restoreUndo(e: Edit) = transfer(e, false)
    fun restoreRedo(e: Edit) = transfer(e, true)

    fun referencedMedia(): Set<String> = (undo + redo).flatMapTo(HashSet()) { it.media }
    fun dispose() { LiveHistories.all -= this }
    private fun sync() { canUndo.value = undo.isNotEmpty(); canRedo.value = redo.isNotEmpty() }
}

object LiveHistories {
    val all: MutableSet<EditHistory> = Collections.synchronizedSet(mutableSetOf())
    fun referencedMedia(): Set<String> = synchronized(all) { all.flatMapTo(HashSet()) { it.referencedMedia() } }
}

/**
 * 잠금 두 개 (⑪-2″ · ⑫-6′).
 * - edit: **모든 DB 쓰기**가 지나가요 (필기·위젯·설정·속지 열기). 구형 SQLite 백업은 이걸 잡아 쓰기를 멈춰요
 * - backup: 내보내기 전체 · 사진 정리(sweep) · 복원이 서로 겹치지 않게
 * 순서는 늘 edit → backup 이에요 (반대로 잡지 않기 = 교착 없음)
 */
object Locks {
    val edit = Mutex()
    val backup = Mutex()
}
