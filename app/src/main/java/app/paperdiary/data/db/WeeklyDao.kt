package app.paperdiary.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * v10 위클리 블록 표 6개 (DESIGN.md §6-4). date는 모두 epochDay.
 * 기간 [from, to)는 반열린 범위예요. 쓰기마다 changeSeq 트리거가 올라가요.
 */
@Dao
interface WeeklyDao {
    // ── 위시리스트 · 체크리스트 (date = 그 주 첫날) ──
    @Query("SELECT * FROM wish_item WHERE date = :week ORDER BY sort, id") fun wishes(week: Long): Flow<List<WishItemEntity>>
    @Query("SELECT COALESCE(MAX(sort), -1) + 1 FROM wish_item WHERE date = :week") suspend fun nextWishSort(week: Long): Int
    @Upsert suspend fun upsertWish(w: WishItemEntity)
    @Query("DELETE FROM wish_item WHERE id = :id") suspend fun deleteWish(id: String)

    @Query("SELECT * FROM checklist_item WHERE date = :week ORDER BY sort, id") fun checklist(week: Long): Flow<List<ChecklistItemEntity>>
    @Query("SELECT COALESCE(MAX(sort), -1) + 1 FROM checklist_item WHERE date = :week") suspend fun nextChecklistSort(week: Long): Int
    @Upsert suspend fun upsertChecklist(c: ChecklistItemEntity)
    @Query("DELETE FROM checklist_item WHERE id = :id") suspend fun deleteChecklist(id: String)

    // 종이 칸 한 줄 = sort 번호 하나 (손글씨는 위젯 획으로 그 줄 위에 있어요)
    @Query("SELECT * FROM checklist_item WHERE date = :week AND sort = :row LIMIT 1") suspend fun checklistRow(week: Long, row: Int): ChecklistItemEntity?
    @Query("SELECT * FROM wish_item WHERE date = :week AND sort = :row LIMIT 1") suspend fun wishRow(week: Long, row: Int): WishItemEntity?

    // ── 해빗: 지우지 않고 archived로 숨겨요 (지난 체크 기록 보존) ──
    @Query("SELECT * FROM habit WHERE archived = 0 ORDER BY sort, id") fun activeHabits(): Flow<List<HabitEntity>>
    @Query("SELECT * FROM habit ORDER BY archived, sort, id") fun allHabits(): Flow<List<HabitEntity>>
    @Query("SELECT COUNT(*) FROM habit WHERE archived = 0") suspend fun activeHabitCount(): Int
    @Query("SELECT COALESCE(MAX(sort), -1) + 1 FROM habit") suspend fun nextHabitSort(): Int
    @Upsert suspend fun upsertHabit(h: HabitEntity)
    @Query("UPDATE habit SET name = :name WHERE id = :id") suspend fun renameHabit(id: String, name: String)
    @Query("UPDATE habit SET archived = :archived WHERE id = :id") suspend fun setHabitArchived(id: String, archived: Boolean)

    @Query("SELECT * FROM habit_check WHERE date >= :from AND date < :to") fun habitChecks(from: Long, to: Long): Flow<List<HabitCheckEntity>>
    @Upsert suspend fun upsertHabitCheck(c: HabitCheckEntity)

    // ── 무드 (하루 하나) ──
    @Query("SELECT * FROM mood WHERE date >= :from AND date < :to ORDER BY date") fun moods(from: Long, to: Long): Flow<List<MoodEntity>>
    @Upsert suspend fun upsertMood(m: MoodEntity)
    @Query("DELETE FROM mood WHERE date = :date") suspend fun deleteMood(date: Long)

    // ── 지출 (획은 StrokeEntity.inkGroupId로 이 줄을 가리켜요) ──
    @Query("SELECT * FROM expense WHERE date >= :from AND date < :to ORDER BY date") fun expenses(from: Long, to: Long): Flow<List<ExpenseEntity>>
    @Query("SELECT * FROM expense WHERE ink_group_id = :group") suspend fun expenseOf(group: String): ExpenseEntity?
    @Upsert suspend fun upsertExpense(e: ExpenseEntity)
    @Query("DELETE FROM expense WHERE ink_group_id = :group") suspend fun deleteExpense(group: String)
    @Query("SELECT DISTINCT s.inkGroupId FROM StrokeEntity s LEFT JOIN expense e ON e.ink_group_id = s.inkGroupId WHERE s.inkGroupId IS NOT NULL AND (e.ink_group_id IS NULL OR (e.state = 'NEEDS_CHECK' AND e.memo IS NULL))")
    suspend fun pendingGroups(): List<String>

    @Query("SELECT * FROM StrokeEntity WHERE inkGroupId = :group ORDER BY createdAt, id")
    suspend fun groupInk(group: String): List<StrokeEntity>
    @Query("SELECT COUNT(*) FROM StrokeEntity WHERE inkGroupId = :group") suspend fun strokeCountOf(group: String): Int
}
