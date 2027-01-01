package app.paperdiary.data

import app.paperdiary.core.db.ExpenseState
import app.paperdiary.core.db.WishState
import app.paperdiary.core.weekly.ExpenseSummary
import app.paperdiary.core.weekly.WeeklyRules
import app.paperdiary.data.db.AppDatabase
import app.paperdiary.data.db.ChecklistItemEntity
import app.paperdiary.data.db.ExpenseEntity
import app.paperdiary.data.db.HabitCheckEntity
import app.paperdiary.data.db.HabitEntity
import app.paperdiary.data.db.MoodEntity
import app.paperdiary.data.db.WishItemEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import com.google.mlkit.vision.digitalink.recognition.*
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import app.paperdiary.core.ink.InputCodec
import app.paperdiary.core.weekly.ExpenseInk
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/** 위클리 올인원 블록이 그릴 한 주 치. done = (epochDay, habitId) 체크된 칸 · moods = epochDay → 1~5 */
data class WeekData(
    val start: LocalDate,
    val checklist: List<ChecklistItemEntity>,
    val wishes: List<WishItemEntity>,
    val habits: List<HabitEntity>,
    val done: Set<Pair<Long, String>>,
    val moods: Map<Long, Int>,
    val expenses: List<ExpenseEntity>,
) {
    val summary: ExpenseSummary get() = ExpenseSummary.of(expenses.map { it.amount to it.state })
    fun expensesOn(d: LocalDate) = expenses.filter { it.date == d.toEpochDay() }
}

/**
 * v10 위클리 블록 읽기·쓰기 (DESIGN.md §3 · §6-2~6-4).
 * - 날짜는 LocalDate로 받고 DB에는 epochDay로 넣어요
 * - 위시·체크리스트의 week = 그 주 첫날 (week_start 기준, 부르는 쪽이 맞춰서 넘겨요)
 * - 쓰기는 모두 Locks.edit 안에서. changeSeq는 트리거가 올려요
 */
class WeeklyRepo(private val db: AppDatabase) {
    private val dao = db.weekly()
    private suspend fun <T> write(block: suspend () -> T): T = Locks.edit.withLock { block() }

    /** 위클리 올인원 한 주 치 (start = 그 주 첫날). 표 6개 중 하나라도 바뀌면 새로 와요 */
    @Suppress("UNCHECKED_CAST")
    fun week(start: LocalDate): Flow<WeekData> {
        val from = start; val to = start.plusDays(7)
        return combine(
            listOf(checklist(start), wishes(start), activeHabits(), habitChecks(from, to), moods(from, to), expenses(from, to)),
        ) { a ->
            WeekData(
                start, a[0] as List<ChecklistItemEntity>, a[1] as List<WishItemEntity>, a[2] as List<HabitEntity>,
                (a[3] as List<HabitCheckEntity>).filter { it.done }.mapTo(HashSet()) { it.date to it.habitId },
                (a[4] as List<MoodEntity>).associate { it.date to it.level },
                a[5] as List<ExpenseEntity>,
            )
        }
    }

    /** 체크리스트 줄 톡: 그 줄(sort = row)이 없으면 체크된 줄을 새로 만들고, 있으면 체크를 뒤집어요 */
    suspend fun toggleChecklistRow(week: LocalDate, row: Int) = write {
        val w = week.toEpochDay()
        val cur = dao.checklistRow(w, row)
        dao.upsertChecklist(cur?.copy(done = !cur.done) ?: ChecklistItemEntity(uuid(), w, sort = row, done = true))
    }

    /** 위시리스트 줄 톡: 없음 → △ 고민 중 → ○ 산 것 → ✕ 안 산 것 → 없음 */
    suspend fun cycleWishRow(week: LocalDate, row: Int) = write {
        val w = week.toEpochDay()
        val cur = dao.wishRow(w, row)
        when (cur?.state) {
            null -> dao.upsertWish(WishItemEntity(uuid(), w, sort = row, state = WishState.THINKING))
            WishState.THINKING -> dao.upsertWish(cur.copy(state = WishState.BOUGHT))
            WishState.BOUGHT -> dao.upsertWish(cur.copy(state = WishState.SKIPPED))
            WishState.SKIPPED -> dao.deleteWish(cur.id)
        }
    }

    // ── 위시리스트 ──
    fun wishes(week: LocalDate): Flow<List<WishItemEntity>> = dao.wishes(week.toEpochDay())

    suspend fun addWish(week: LocalDate, text: String? = null): WishItemEntity = write {
        val w = week.toEpochDay()
        WishItemEntity(uuid(), w, text, sort = dao.nextWishSort(w)).also { dao.upsertWish(it) }
    }
    suspend fun updateWish(item: WishItemEntity) = write { dao.upsertWish(item) }
    suspend fun setWishState(item: WishItemEntity, state: WishState) = write { dao.upsertWish(item.copy(state = state)) }
    suspend fun deleteWish(id: String) = write { dao.deleteWish(id) }

    // ── 체크리스트 ──
    fun checklist(week: LocalDate): Flow<List<ChecklistItemEntity>> = dao.checklist(week.toEpochDay())

    suspend fun addChecklist(week: LocalDate, text: String? = null): ChecklistItemEntity = write {
        val w = week.toEpochDay()
        ChecklistItemEntity(uuid(), w, text, sort = dao.nextChecklistSort(w)).also { dao.upsertChecklist(it) }
    }
    suspend fun updateChecklist(item: ChecklistItemEntity) = write { dao.upsertChecklist(item) }
    suspend fun setChecklistDone(item: ChecklistItemEntity, done: Boolean) = write { dao.upsertChecklist(item.copy(done = done)) }
    suspend fun deleteChecklist(id: String) = write { dao.deleteChecklist(id) }

    // ── 해빗: 지우지 않고 숨겨요 → 지난 주 체크 기록이 그대로 남아요 ──
    fun activeHabits(): Flow<List<HabitEntity>> = dao.activeHabits()
    fun allHabits(): Flow<List<HabitEntity>> = dao.allHabits()

    /** 보이는 해빗이 이미 5개면 null (§6-2 최대 5줄) */
    suspend fun addHabit(name: String): HabitEntity? = write {
        if (dao.activeHabitCount() >= WeeklyRules.MAX_HABITS) return@write null
        HabitEntity(uuid(), name.trim(), sort = dao.nextHabitSort()).also { dao.upsertHabit(it) }
    }
    suspend fun renameHabit(id: String, name: String) = write { dao.renameHabit(id, name.trim()) }
    suspend fun archiveHabit(id: String) = write { dao.setHabitArchived(id, true) }

    /** 숨긴 해빗 다시 보이기. 보이는 해빗이 이미 5개면 false */
    suspend fun unarchiveHabit(id: String): Boolean = write {
        if (dao.activeHabitCount() >= WeeklyRules.MAX_HABITS) return@write false
        dao.setHabitArchived(id, false); true
    }

    fun habitChecks(from: LocalDate, to: LocalDate): Flow<List<HabitCheckEntity>> = dao.habitChecks(from.toEpochDay(), to.toEpochDay())
    suspend fun setHabitDone(date: LocalDate, habitId: String, done: Boolean) =
        write { dao.upsertHabitCheck(HabitCheckEntity(date.toEpochDay(), habitId, done)) }

    // ── 무드 (1~5는 화면이 막고, 여기서도 한 번 더 확인해요) ──
    fun moods(from: LocalDate, to: LocalDate): Flow<List<MoodEntity>> = dao.moods(from.toEpochDay(), to.toEpochDay())

    suspend fun setMood(date: LocalDate, level: Int, note: String? = null) {
        require(WeeklyRules.isValidMood(level)) { "mood.level은 1~5예요: $level" }
        write { dao.upsertMood(MoodEntity(date.toEpochDay(), level, note)) }
    }
    suspend fun clearMood(date: LocalDate) = write { dao.deleteMood(date.toEpochDay()) }

    // ── 지출 (§6-3) ──
    fun expenses(from: LocalDate, to: LocalDate): Flow<List<ExpenseEntity>> = dao.expenses(from.toEpochDay(), to.toEpochDay())

    /** "주간 합계" 줄: NEEDS_CHECK 빼고 더해요 */
    fun summary(from: LocalDate, to: LocalDate): Flow<ExpenseSummary> =
        expenses(from, to).map { rows -> ExpenseSummary.of(rows.map { it.amount to it.state }) }

    /** 인식 결과·직접 입력 저장. (date, inkGroupId)가 같으면 덮어써요 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<String, Job>()
    private var lastLine: Pair<String, CompletableDeferred<Unit>>? = null

    suspend fun resumePending() = write {
        dao.pendingGroups().filterNot(jobs::containsKey).forEach(::inkChanged)
    }

    private val model by lazy {
        DigitalInkRecognitionModel.builder(requireNotNull(DigitalInkRecognitionModelIdentifier.fromLanguageTag("ko"))).build()
    }
    private val recognizer by lazy {
        DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
    }

    // applyEdit holds Locks.edit. Cancellation is checked again inside write.
    fun inkChanged(group: String) {
        val day = group.substringBefore(':').toLongOrNull() ?: return
        lastLine?.let { (previous, signal) -> if (previous != group) signal.complete(Unit) }
        val nextLine = CompletableDeferred<Unit>()
        lastLine = group to nextLine
        jobs.remove(group)?.cancel()
        jobs[group] = scope.launch {
            try {
                val initial = dao.groupInk(group)
                if (initial.isEmpty()) {
                    dropExpenseIfNoStrokes(group)
                    return@launch
                }
                val date = LocalDate.ofEpochDay(day)
                putExpense(date, group, null, ExpenseState.NEEDS_CHECK)
                withTimeoutOrNull(1500L) { nextLine.await() }
                // Read the complete line after the last stroke, including late commits.
                val rows = dao.groupInk(group)
                if (rows.isEmpty()) return@launch
                val ink = Ink.builder()
                for (row in rows) {
                    val stroke = Ink.Stroke.builder()
                    for (p in InputCodec.points(row.inputs)) stroke.addPoint(Ink.Point.create(p.x, p.y))
                    ink.addStroke(stroke.build())
                }
                val manager = RemoteModelManager.getInstance()
                if (!manager.isModelDownloaded(model).await())
                    manager.download(model, DownloadConditions.Builder().requireWifi().build()).await()
                val texts = recognizer.recognize(ink.build()).await().candidates.map { it.text }
                val (amount, state) = ExpenseInk.choose(texts)
                putExpense(date, group, amount, state, texts.take(3).joinToString(" / "))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("ExpenseInk", "Recognition unavailable", e)
            } finally {
                val job = coroutineContext[Job]
                withContext(NonCancellable) {
                    Locks.edit.withLock { if (jobs[group] === job) jobs.remove(group) }
                }
            }
        }
    }

    suspend fun putExpense(date: LocalDate, inkGroupId: String, amount: Long?, state: ExpenseState, memo: String? = null) =
        write { currentCoroutineContext().ensureActive(); if (dao.strokeCountOf(inkGroupId) > 0) dao.upsertExpense(ExpenseEntity(date.toEpochDay(), inkGroupId, amount, memo, state)) }

    /** 사용자가 금액을 확인했어요 → CONFIRMED */
    suspend fun confirmExpense(inkGroupId: String, amount: Long) = write {
        jobs.remove(inkGroupId)?.cancel()
        dao.expenseOf(inkGroupId)?.let { dao.upsertExpense(it.copy(amount = amount, state = ExpenseState.CONFIRMED)) }
    }

    /** §6-3 줄의 획이 모두 없어지면 지출 줄도 지워요 (지우기·되돌리기 뒤에 불러요) */
    suspend fun dropExpenseIfNoStrokes(inkGroupId: String) = write {
        if (dao.strokeCountOf(inkGroupId) == 0) dao.deleteExpense(inkGroupId)
    }
}
