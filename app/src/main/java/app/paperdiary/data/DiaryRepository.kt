package app.paperdiary.data

import androidx.room.withTransaction
import app.paperdiary.core.ink.InputBatch
import app.paperdiary.core.ink.InputCodec
import app.paperdiary.core.pen.PenKind
import app.paperdiary.data.db.AppDatabase
import app.paperdiary.data.db.FreeItemEntity
import app.paperdiary.data.db.StrokeEntity
import app.paperdiary.data.db.WidgetEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 속지 안 내용(획·위젯·자유 요소) 읽기·쓰기. 쓰기 함수는 Locks.edit 안에서 불러요. */
class DiaryRepository(private val db: AppDatabase, private val weekly: WeeklyRepo) {
    val dao = db.dao()

    fun strokes(pageId: String): Flow<List<StrokeEntity>> = dao.strokesOf(pageId)
    fun widgets(pageId: String): Flow<List<WidgetEntity>> = dao.widgetsFlow(pageId)
    fun items(pageId: String): Flow<List<FreeItemEntity>> = dao.itemsFlow(pageId)

    /** #164 늘 DB 최신 획으로 */
    suspend fun rows(ids: List<String>): List<StrokeEntity> = if (ids.isEmpty()) emptyList() else dao.strokeRows(ids)
    suspend fun widgetsOf(pageId: String) = dao.widgetsOf(pageId)

    /** 잠금 + 트랜잭션 한 번에 */
    suspend fun <T> locked(block: suspend () -> T): T = Locks.edit.withLock { block() }

    /** ⑨-3 획 저장: 층·속성 같이, 버전 올리기 같은 트랜잭션 */
    suspend fun newStroke(pageId: String, ownerId: String?, inputs: InputBatch, pen: PenKind, color: Int, sizeMm: Float): StrokeEntity {
        val bytes = withContext(Dispatchers.Default) { InputCodec.encode(inputs) }
        return StrokeEntity(
            id = uuid(), pageId = pageId, ownerId = ownerId, brushFamily = pen.family,
            colorArgb = color, sizeMm = sizeMm, layer = pen.layer, inputs = bytes, createdAt = now(),
        )
    }

    /** ③-3 / ⑨-5: 되돌리기 1건을 한 트랜잭션으로. 닿은 속지 버전도 올려요 */
    suspend fun applyEdit(e: Edit, forward: Boolean) {
        if (e.isEmpty) return
        db.withTransaction {
            if (e.pages.any { dao.page(it) == null }) return@withTransaction
            val (sOut, sIn) = if (forward) e.removed to e.added else e.added to e.removed
            val (wOut, wIn) = if (forward) e.wBefore to e.wAfter else e.wAfter to e.wBefore
            val (fOut, fIn) = if (forward) e.fBefore to e.fAfter else e.fAfter to e.fBefore
            if (sOut.isNotEmpty()) dao.deleteStrokes(sOut.map { it.id })
            if (wOut.isNotEmpty()) dao.deleteWidgets(wOut.map { it.id })
            if (fOut.isNotEmpty()) dao.deleteItems(fOut.map { it.id })
            if (wIn.isNotEmpty()) dao.upsertWidgets(wIn)
            if (fIn.isNotEmpty()) dao.upsertItems(fIn)
            if (sIn.isNotEmpty()) dao.upsertStrokes(sIn)
            dao.bumpVersions(e.pages)
        }
        if (e.moveHistories != null) return // Same ink groups, preserve confirmed amounts.
        (e.removed + e.added).mapNotNull { it.inkGroupId }.distinct().forEach(weekly::inkChanged)
    }

    suspend fun saveViewport(pageId: String, s: Float, x: Float, y: Float) = locked { dao.saveViewport(pageId, s, x, y) }
    suspend fun nextZ(pageId: String) = dao.maxZ(pageId) + 1
}
