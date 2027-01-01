package app.paperdiary.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {
    // ── 획 ─────────────────────────────────────────────
    @Query("SELECT * FROM StrokeEntity WHERE pageId = :pageId ORDER BY layer, createdAt")
    fun strokesOf(pageId: String): Flow<List<StrokeEntity>>

    @Query("SELECT * FROM StrokeEntity WHERE pageId = :pageId")
    suspend fun strokesOfNow(pageId: String): List<StrokeEntity>

    @Query("SELECT * FROM StrokeEntity WHERE id IN (:ids)")
    suspend fun strokeRows(ids: List<String>): List<StrokeEntity>

    @Query("SELECT * FROM StrokeEntity WHERE pageId = :pageId AND (ownerId = :ownerId OR instr(ownerId, :ownerId || '#') = 1)")
    suspend fun strokesOwnedBy(pageId: String, ownerId: String): List<StrokeEntity>

    @Upsert suspend fun upsertStrokes(rows: List<StrokeEntity>)
    @Query("DELETE FROM StrokeEntity WHERE id IN (:ids)") suspend fun deleteStrokes(ids: List<String>)

    // ── 속지 ───────────────────────────────────────────
    @Query("SELECT * FROM PageEntity WHERE id = :id") suspend fun page(id: String): PageEntity?
    @Query("SELECT * FROM PageEntity WHERE id = :id") fun pageFlow(id: String): Flow<PageEntity?>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertPage(p: PageEntity): Long   // 이미 있으면 -1
    @Upsert suspend fun upsertPage(p: PageEntity)

    @Query("UPDATE PageEntity SET version = version + 1 WHERE id IN (:ids)")
    suspend fun bumpVersions(ids: List<String>)

    @Query("UPDATE PageEntity SET lastScale = :s, lastOffsetX = :x, lastOffsetY = :y WHERE id = :id")
    suspend fun saveViewport(id: String, s: Float, x: Float, y: Float)

    @Query("UPDATE PageEntity SET widgetsSeeded = 1 WHERE id = :id") suspend fun markSeeded(id: String)

    @Query("SELECT `key` FROM PageEntity WHERE diaryId = :d AND kind = 'DAILY' AND `key` LIKE 'D%'")
    fun insertedDailies(d: String): Flow<List<String>>

    @Query("SELECT `key` FROM PageEntity WHERE diaryId = :d AND `key` LIKE 'L%' ORDER BY id")
    fun legacyKeys(d: String): Flow<List<String>>

    @Query("SELECT * FROM PageEntity WHERE diaryId = :d AND kind = 'FREE' AND trashedAt IS NULL")
    fun freePages(d: String): Flow<List<PageEntity>>

    @Query("SELECT * FROM PageEntity WHERE trashedAt IS NOT NULL ORDER BY trashedAt DESC")
    fun trashedPages(): Flow<List<PageEntity>>

    @Query("SELECT * FROM PageEntity WHERE trashedAt IS NOT NULL AND trashedAt < :before")
    suspend fun trashExpired(before: Long): List<PageEntity>

    /** 같은 묶음에서 after 바로 뒤 자유 속지의 sortKey (없으면 null) */
    @Query("SELECT MIN(sortKey) FROM PageEntity WHERE diaryId = :d AND kind = 'FREE' AND trashedAt IS NULL AND anchorKey = :anchor AND sortKey > :after")
    suspend fun nextFreeSort(d: String, anchor: String, after: Double): Double?

    @Query("UPDATE PageEntity SET anchorKey = :anchor, sortKey = :sort WHERE id = :id")
    suspend fun movePage(id: String, anchor: String, sort: Double)

    @Query("UPDATE PageEntity SET sortKey = :sort WHERE diaryId = :d AND `key` = :key")
    suspend fun setSortKey(d: String, key: String, sort: Double)

    @Query("UPDATE PageEntity SET title = :title WHERE id = :id") suspend fun renamePage(id: String, title: String)
    @Query("UPDATE PageEntity SET trashedAt = :at WHERE id = :id") suspend fun trashPage(id: String, at: Long?)

    @Query("DELETE FROM PageEntity WHERE id = :id") suspend fun deletePageRow(id: String)
    @Query("DELETE FROM StrokeEntity WHERE pageId = :id") suspend fun deletePageStrokes(id: String)
    @Query("DELETE FROM WidgetEntity WHERE pageId = :id") suspend fun deletePageWidgets(id: String)
    @Query("DELETE FROM FreeItemEntity WHERE pageId = :id") suspend fun deletePageItems(id: String)

    // ── 위젯 · 자유 요소 ────────────────────────────────
    @Query("SELECT * FROM WidgetEntity WHERE pageId = :p ORDER BY z") fun widgetsFlow(p: String): Flow<List<WidgetEntity>>
    @Query("SELECT * FROM WidgetEntity WHERE pageId = :p ORDER BY z") suspend fun widgetsOf(p: String): List<WidgetEntity>
    @Upsert suspend fun upsertWidgets(rows: List<WidgetEntity>)
    @Query("DELETE FROM WidgetEntity WHERE id IN (:ids)") suspend fun deleteWidgets(ids: List<String>)

    @Query("SELECT * FROM FreeItemEntity WHERE pageId = :p ORDER BY z") fun itemsFlow(p: String): Flow<List<FreeItemEntity>>
    @Query("SELECT * FROM FreeItemEntity WHERE pageId = :p ORDER BY z") suspend fun itemsOf(p: String): List<FreeItemEntity>
    @Upsert suspend fun upsertItems(rows: List<FreeItemEntity>)
    @Query("DELETE FROM FreeItemEntity WHERE id IN (:ids)") suspend fun deleteItems(ids: List<String>)

    @Query("SELECT COALESCE(MAX(z), 0) FROM (SELECT z FROM WidgetEntity WHERE pageId = :p UNION ALL SELECT z FROM FreeItemEntity WHERE pageId = :p)")
    suspend fun maxZ(p: String): Int

    // ── 다이어리 ────────────────────────────────────────
    @Query("SELECT * FROM DiaryEntity ORDER BY shelfOrder, createdAt") fun diaries(): Flow<List<DiaryEntity>>
    @Query("SELECT * FROM DiaryEntity WHERE id = :id") fun diary(id: String): Flow<DiaryEntity?>
    @Query("SELECT * FROM DiaryEntity WHERE id = :id") suspend fun diaryNow(id: String): DiaryEntity?
    @Query("SELECT * FROM PageEntity WHERE diaryId = :id") fun bookPages(id: String): Flow<List<PageEntity>>
    @Query("SELECT * FROM PageEntity WHERE diaryId = :id") suspend fun bookRows(id: String): List<PageEntity>
    @Query("DELETE FROM DiaryEntity WHERE id = :id") suspend fun deleteBook(id: String)
    @Query("UPDATE DiaryEntity SET name = :name WHERE id = :id") suspend fun nameBook(id: String, name: String)
    @Query("SELECT * FROM MetaEntity WHERE instr(`key`, :prefix) = 1") fun flags(prefix: String): Flow<List<MetaEntity>>
    @Query("DELETE FROM MetaEntity WHERE instr(`key`, :prefix) = 1") suspend fun clearFlags(prefix: String)
    @Query("DELETE FROM MetaEntity WHERE `key` = :key") suspend fun clearFlag(key: String)
    @Query("DELETE FROM expense WHERE ink_group_id IN (SELECT inkGroupId FROM StrokeEntity WHERE pageId = :id) AND NOT EXISTS (SELECT 1 FROM StrokeEntity WHERE pageId != :id AND inkGroupId = expense.ink_group_id)")
    suspend fun clearPageExpenses(id: String)

    @Upsert suspend fun upsertDiary(d: DiaryEntity)
    @Query("UPDATE DiaryEntity SET lastPageKey = :key WHERE id = :id") suspend fun setLastPage(id: String, key: String)

    // ── 스티커 · 템플릿 ─────────────────────────────────
    @Query("SELECT * FROM StickerEntity WHERE hidden = 0 ORDER BY addedAt DESC") fun myStickers(): Flow<List<StickerEntity>>
    @Query("SELECT * FROM StickerEntity WHERE lastUsed > 0 ORDER BY lastUsed DESC LIMIT 20") fun recentStickers(): Flow<List<StickerEntity>>
    @Upsert suspend fun upsertSticker(s: StickerEntity)
    @Query("INSERT OR IGNORE INTO StickerEntity (ref, addedAt, lastUsed, hidden) VALUES (:ref, :now, :now, 0)")
    suspend fun insertStickerIfMissing(ref: String, now: Long)
    @Query("UPDATE StickerEntity SET lastUsed = :now WHERE ref = :ref") suspend fun touchStickerRow(ref: String, now: Long)
    @Query("UPDATE StickerEntity SET hidden = 1 WHERE ref = :ref") suspend fun hideSticker(ref: String)

    @Query("SELECT * FROM TemplateEntity ORDER BY createdAt DESC") fun myTemplates(): Flow<List<TemplateEntity>>
    @Upsert suspend fun upsertTemplate(t: TemplateEntity)
    @Query("DELETE FROM TemplateEntity WHERE id = :id") suspend fun deleteTemplate(id: String)
    @Query("UPDATE TemplateEntity SET lastUsed = :now WHERE id = :id") suspend fun touchTemplate(id: String, now: Long)

    // ── 정리(sweep)·백업이 쓰는 "쓰는 해시" (⑫-6 · ⑬-5′ · ⑭-5) ──
    @Query("SELECT DISTINCT photo FROM WidgetEntity WHERE photo IS NOT NULL") suspend fun allPhotoHashes(): List<String>
    @Query("SELECT DISTINCT substr(sticker, 3) FROM FreeItemEntity WHERE sticker LIKE 'm:%'") suspend fun allStickerHashesOnPages(): List<String>
    @Query("SELECT substr(ref, 3) FROM StickerEntity WHERE ref LIKE 'm:%' AND hidden = 0") suspend fun visibleMyStickerHashes(): List<String>
    @Query("SELECT DISTINCT substr(art, 3) FROM PageEntity WHERE art LIKE 'm:%'") suspend fun allPageArtHashes(): List<String>
    @Query("SELECT DISTINCT substr(art, 3) FROM TemplateEntity WHERE art LIKE 'm:%'") suspend fun allTemplateArtHashes(): List<String>

    @Query("SELECT `value` FROM MetaEntity WHERE `key` = 'changeSeq'") suspend fun changeSeq(): Long?
    @Query("UPDATE MetaEntity SET `value` = `value` + 1 WHERE `key` = 'changeSeq'") suspend fun bumpChangeSeq()

    // ── 펜 내 색 (DESIGN.md §5) — 'pen.my.0'(새 색) … 'pen.my.7'. DB에 있어서 백업에 같이 들어가요 ──
    @Query("SELECT * FROM MetaEntity WHERE `key` LIKE 'pen.my.%' ORDER BY `key`") suspend fun myColorRows(): List<MetaEntity>
    @Query("DELETE FROM MetaEntity WHERE `key` LIKE 'pen.my.%'") suspend fun clearMyColors()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMeta(rows: List<MetaEntity>)

    @Query("SELECT `value` FROM MetaEntity WHERE `key` = :key") suspend fun metaValue(key: String): Long?
}
