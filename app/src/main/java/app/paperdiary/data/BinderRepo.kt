package app.paperdiary.data

import androidx.room.withTransaction
import app.paperdiary.core.binder.DiarySpec
import app.paperdiary.core.binder.FreePage
import app.paperdiary.core.binder.Leaf
import app.paperdiary.core.binder.Ordering
import app.paperdiary.core.binder.PageKind
import app.paperdiary.core.binder.Placement
import app.paperdiary.core.binder.spineOf
import app.paperdiary.core.db.PaperBg
import app.paperdiary.core.media.MediaRules
import app.paperdiary.core.template.Layout
import app.paperdiary.data.db.AppDatabase
import app.paperdiary.data.db.DiaryEntity
import app.paperdiary.data.db.FreeItemEntity
import app.paperdiary.data.db.FreeKind
import app.paperdiary.data.db.PageEntity
import app.paperdiary.data.db.WidgetEntity
import app.paperdiary.data.db.WidgetType
import app.paperdiary.data.db.calendarStart
import app.paperdiary.data.db.MetaEntity
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** 고른 템플릿 (기본 또는 내 것) — 넣을 때 전부 복사해요 (⑭-0). second가 있으면 오른쪽 쪽도 바로 뒤에 넣어요 */
data class TemplateChoice(
    val ref: String, val name: String, val background: PaperBg, val art: String?, val layout: Layout,
    val second: Layout? = null,
)

/** ④ 책장·바인더 + ⑭ 자유 속지. weekStart = DESIGN.md §6-4 주 시작 요일 */
class BinderRepo(private val db: AppDatabase, private val weekStart: StateFlow<DayOfWeek> = MutableStateFlow(DayOfWeek.MONDAY)) {
    private val dao = db.dao()

    fun diaries() = dao.diaries()

    /**
     * 새 다이어리는 기간 없이(months = 0) 빈 페이지 한 장으로 시작해요.
     * 날짜 속지(칸막이·먼슬리·위클리)는 만들지 않고, 페이지는 '+'로 늘리고 위젯을 원하는 대로 넣어요.
     * 예전에 만든 기간 다이어리(months > 0)는 그대로 열려요.
     */
    suspend fun createDiary(name: String, cover: Int): DiaryEntity = Locks.edit.withLock {
        db.withTransaction {
            val firstKey = Leaf.FREE_PREFIX + uuid()
            val d = DiaryEntity(
                uuid(), name.ifBlank { "새 다이어리" }, cover, YearMonth.now().toString(), months = 0, kinds = "",
                lastPageKey = firstKey, createdAt = now(),
            )
            dao.upsertDiary(d)
            dao.insertPage(
                PageEntity(
                    "${d.id}:$firstKey", date = null, background = PaperBg.PLAIN, title = "첫 페이지",
                    diaryId = d.id, kind = PageKind.FREE, key = firstKey, anchorKey = Ordering.TAIL, sortKey = 1.0,
                    widgetsSeeded = true,
                )
            )
            d
        }
    }

    private fun baseSpine(diaryId: String): Flow<Pair<DiaryEntity, List<Leaf>>> = combine(
        dao.diary(diaryId).filterNotNull(), dao.insertedDailies(diaryId), dao.legacyKeys(diaryId), dao.freePages(diaryId), weekStart,
    ) { d, ins, leg, free, ws ->
        d to spineOf(
            DiarySpec(d.startMonth, d.months, d.kinds), ins.toSet(), leg,
            free.map { FreePage(it.key, it.title ?: "속지", it.anchorKey ?: Ordering.TAIL, it.sortKey) },
            weekStart = ws,
        )
    }

    /** 오늘 탭·처음 열 속지가 쓰는 주 시작 요일 */
    val currentWeekStart: DayOfWeek get() = weekStart.value

    fun spine(id: String) = combine(baseSpine(id), dao.bookPages(id), dao.flags("removed:$id:")) { pair, pages, flags ->
        val byKey = pages.associateBy { it.key }
        val removed = flags.map { it.key.removePrefix("removed:$id:") }.toSet()
        pair.first to pair.second.filter { it.key !in removed && byKey[it.key]?.trashedAt == null }
            .map { leaf -> byKey[leaf.key]?.title?.let { leaf.copy(label = it) } ?: leaf }
    }

    fun hidden(id: String) = dao.flags("hidden:$id:").map { rows -> rows.map { it.key.removePrefix("hidden:$id:") }.toSet() }
    suspend fun hide(id: String, key: String, hide: Boolean) = Locks.edit.withLock {
        val flag = "hidden:$id:$key"
        if (hide) dao.putMeta(listOf(MetaEntity(flag, 1L))) else dao.clearFlag(flag)
    }

    suspend fun count(id: String) = spine(id).first().second.size + dao.bookRows(id).count { it.trashedAt != null }
    suspend fun nameBook(id: String, name: String) = Locks.edit.withLock { dao.nameBook(id, name.trim()) }

    private suspend fun erase(p: PageEntity) {
        dao.clearPageExpenses(p.id)
        dao.deletePageStrokes(p.id)
        dao.deletePageWidgets(p.id)
        dao.deletePageItems(p.id)
        dao.deletePageRow(p.id)
        dao.clearFlag("hidden:" + p.diaryId + ":" + p.key)
        if (p.kind != PageKind.FREE) dao.putMeta(listOf(MetaEntity("removed:" + p.diaryId + ":" + p.key, 1L)))
    }

    suspend fun deleteBook(id: String) = Locks.edit.withLock {
        db.withTransaction {
            dao.bookRows(id).forEach { erase(it) }
            dao.clearFlags("hidden:$id:")
            dao.clearFlags("removed:$id:")
            dao.deleteBook(id)
        }
    }

    suspend fun erasePages(ids: List<String>, trashOnly: Boolean) = Locks.edit.withLock {
        db.withTransaction {
            ids.forEach { id -> dao.page(id)?.takeIf { !trashOnly || it.trashedAt != null }?.let { erase(it) } }
        }
    }

    fun pageIdOf(d: DiaryEntity, leaf: Leaf) = if (leaf.isLegacy) leaf.key.drop(1) else "${d.id}:${leaf.key}"

    /** ④-4 처음 열 때만 속지 행이 생기고 기본 위젯이 깔려요. 한 트랜잭션 */
    suspend fun open(d: DiaryEntity, leaf: Leaf, rememberPage: Boolean = true): String = Locks.edit.withLock {
        db.withTransaction {
            val id = pageIdOf(d, leaf)
            if (dao.diaryNow(d.id) == null || dao.metaValue("removed:" + d.id + ":" + leaf.key) != null ||
                (leaf.isFree && dao.page(id) == null)) return@withTransaction id
            val date = when (leaf.kind) {
                PageKind.DAILY, PageKind.WEEKLY -> leaf.dateText.takeIf { !leaf.isLegacy }
                PageKind.MONTHLY, PageKind.DIVIDER -> leaf.dateText + "-01"
                PageKind.FREE -> null
            }
            val inserted = dao.insertPage(PageEntity(id, date, PaperBg.PLAIN, diaryId = d.id, kind = leaf.kind, key = leaf.key)) != -1L
            if (inserted) { seedDefaults(id, leaf); dao.markSeeded(id) }
            if (rememberPage) dao.setLastPage(d.id, leaf.key)
            id
        }
    }

    private suspend fun seedDefaults(pageId: String, leaf: Leaf) {
        fun w(type: WidgetType, col: Int, row: Int, sw: Int, sh: Int) = WidgetEntity(uuid(), pageId, type, col, row, sw, sh)
        val rows = when (leaf.kind) {
            PageKind.MONTHLY -> listOf(w(WidgetType.MONTH_CAL, 0, 1, 4, 5))
            PageKind.WEEKLY -> listOf(w(WidgetType.WEEK_LEFT, 0, 0, 2, 6), w(WidgetType.WEEK_RIGHT, 2, 0, 2, 6))  // 왼쪽 월~수 · 오른쪽 목~일
            PageKind.DAILY -> if (leaf.isLegacy) emptyList() else listOf(w(WidgetType.DAY_TIMELINE, 0, 0, 2, 6))
            PageKind.DIVIDER, PageKind.FREE -> emptyList()
        }
        if (rows.isNotEmpty()) dao.upsertWidgets(rows)
    }

    /** 위클리 날짜 메뉴 "이 날 데일리 끼우기" */
    suspend fun insertDaily(d: DiaryEntity, day: LocalDate) = open(d, Leaf(PageKind.DAILY, "D$day", ""))

    /** ⑭-3 템플릿으로 자유 속지 넣기 */
    suspend fun insertFree(d: DiaryEntity, tpl: TemplateChoice, at: Placement): Leaf = Locks.edit.withLock {
        db.withTransaction {
            val key = "F" + uuid()
            val id = "${d.id}:$key"
            applyRenumber(d.id, at)
            dao.insertPage(
                PageEntity(
                    id, date = null, background = tpl.background, art = tpl.art, title = tpl.name,
                    diaryId = d.id, kind = PageKind.FREE, key = key, anchorKey = at.anchorKey, sortKey = at.sortKey,
                    widgetsSeeded = true,
                )
            )
            copyLayout(id, tpl.layout)
            tpl.second?.let { right ->                                 // 두 쪽 템플릿: 같은 묶음에서 바로 뒤
                val key2 = key + "_R"; val id2 = "${d.id}:$key2"
                val next = dao.nextFreeSort(d.id, at.anchorKey, at.sortKey)
                dao.insertPage(
                    PageEntity(
                        id2, date = null, background = tpl.background, art = tpl.art, title = "${tpl.name} (오른쪽)",
                        diaryId = d.id, kind = PageKind.FREE, key = key2, anchorKey = at.anchorKey,
                        sortKey = Ordering.between(at.sortKey, next), widgetsSeeded = true,
                    )
                )
                copyLayout(id2, right)
            }
            if (tpl.ref.startsWith("m:")) dao.touchTemplate(tpl.ref.drop(2), now())
            dao.setLastPage(d.id, key)
            Leaf(PageKind.FREE, key, tpl.name, at.anchorKey, at.sortKey)
        }
    }

    /** 날짜 없는 속지라 일정·위클리 블록 위젯은 이번 주(달·날)를 payload에 적어 둬요 */
    private suspend fun copyLayout(pageId: String, layout: Layout) {
        var z = 0
        val today = LocalDate.now()
        dao.upsertWidgets(layout.widgets.map {
            val type = WidgetType.valueOf(it.type)
            val payload = if (type.needsAnchor && it.payload.isBlank()) type.calendarStart(today, weekStart.value).toString() else it.payload
            WidgetEntity(uuid(), pageId, type, it.col, it.row, it.spanW, it.spanH, angle = it.angle, z = ++z, payload = payload)
        })
        dao.upsertItems(layout.items.map {
            FreeItemEntity(uuid(), pageId, FreeKind.valueOf(it.kind), it.text, it.sticker, it.x, it.y, it.w, it.h, ++z, it.angle, it.flip)
        })
    }

    private suspend fun applyRenumber(diaryId: String, at: Placement) =
        at.renumber.forEach { (key, sort) -> dao.setSortKey(diaryId, key, sort) }

    /** ⑭-2′ 옮기기: anchorKey·sortKey 두 열만 → 속지 ID 그대로라 필기·위젯이 따라와요 */
    suspend fun moveFree(d: DiaryEntity, leaf: Leaf, at: Placement) = Locks.edit.withLock {
        db.withTransaction { applyRenumber(d.id, at); dao.movePage(pageIdOf(d, leaf), at.anchorKey, at.sortKey) }
    }

    suspend fun rename(pageId: String, title: String) = Locks.edit.withLock { dao.renamePage(pageId, title) }

    /** 복제: 배경·위젯·스티커·필기를 새 ID로 (바로 뒤에) */
    suspend fun duplicateFree(d: DiaryEntity, leaf: Leaf, at: Placement) = Locks.edit.withLock {
        db.withTransaction {
            val srcId = pageIdOf(d, leaf)
            val src = dao.page(srcId) ?: return@withTransaction
            val key = "F" + uuid(); val id = "${d.id}:$key"
            applyRenumber(d.id, at)
            dao.insertPage(src.copy(id = id, key = key, anchorKey = at.anchorKey, sortKey = at.sortKey, title = (src.title ?: "속지") + " 사본", version = 0))
            val widgets = dao.widgetsOf(srcId)
            val wMap = widgets.associate { it.id to uuid() }
            dao.upsertWidgets(widgets.map { it.copy(id = wMap.getValue(it.id), pageId = id) })
            dao.upsertItems(dao.itemsOf(srcId).map { it.copy(id = uuid(), pageId = id) })
            dao.upsertStrokes(dao.strokesOfNow(srcId).map { it.copy(id = uuid(), pageId = id, ownerId = it.ownerId?.let { owner -> wMap[app.paperdiary.core.CalendarInk.base(owner)]?.let { mapped -> app.paperdiary.core.CalendarInk.remap(owner, mapped) } }) })
        }
    }

    suspend fun trash(pageId: String) = Locks.edit.withLock { dao.trashPage(pageId, now()) }
    suspend fun untrash(pageId: String) = Locks.edit.withLock { dao.trashPage(pageId, null) }
    fun trashed() = dao.trashedPages()

    /** ⑭ 휴지통 7일 지난 속지를 진짜 지워요 (앱 시작 때). 배경 파일은 다음 sweep이 정리해요 */
    suspend fun purgeTrash() = Locks.edit.withLock {
        db.withTransaction {
            dao.trashExpired(now() - MediaRules.TRASH_DAYS * MediaRules.DAY_MS).forEach { p ->
                erase(p)
            }
        }
    }
}
