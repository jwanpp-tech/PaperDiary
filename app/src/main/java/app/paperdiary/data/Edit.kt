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
        redo.clear(); sync()
    }
    fun popUndo(): Edit? = undo.removeLastOrNull()?.also { redo.addLast(it); sync() }
    fun popRedo(): Edit? = redo.removeLastOrNull()?.also { undo.addLast(it); sync() }
    /** DB 반영이 실패하면 되돌려 놓기 */
    fun restoreUndo(e: Edit) { redo.remove(e); undo.addLast(e); sync() }
    fun restoreRedo(e: Edit) { undo.remove(e); redo.addLast(e); sync() }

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
