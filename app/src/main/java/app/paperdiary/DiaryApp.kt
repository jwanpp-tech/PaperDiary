package app.paperdiary

import android.app.Application
import android.content.Context
import app.paperdiary.data.BinderRepo
import app.paperdiary.data.DiaryRepository
import app.paperdiary.data.MyColorStore
import app.paperdiary.data.MetaPrefs
import app.paperdiary.data.WeeklyRepo
import app.paperdiary.ui.page.PenTools
import app.paperdiary.data.backup.AutoBackupWorker
import app.paperdiary.data.backup.BackupRepo
import app.paperdiary.data.backup.RestoreRecovery
import app.paperdiary.data.calendar.CalendarSource
import app.paperdiary.data.db.AppDatabase
import app.paperdiary.data.media.MediaStore
import app.paperdiary.data.media.MediaSweeper
import app.paperdiary.data.sticker.StickerRepo
import app.paperdiary.data.template.TemplateRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 손으로 묶는 의존성 (DI 라이브러리 없이) */
class AppGraph(ctx: Context) {
    private val app = ctx.applicationContext
    @Volatile private var _db: AppDatabase? = null
    val db: AppDatabase get() = _db ?: synchronized(this) { _db ?: AppDatabase.build(app).also { _db = it } }

    fun closeDb() = synchronized(this) { _db?.close(); _db = null }

    val media by lazy { MediaStore(app) }
    val repo by lazy { DiaryRepository(db, weekly) }
    val binder by lazy { BinderRepo(db, meta.weekStart) }
    val calendar by lazy { CalendarSource(app) }
    val stickers by lazy { StickerRepo(db.dao(), media) }
    val templates by lazy { TemplateRepo(app, db.dao(), media) }
    val backup by lazy { BackupRepo(app, { db }, ::closeDb, media) }
    val sweeper by lazy { MediaSweeper(db.dao(), media) { backup.prefs.restoreActive } }
    val myColors by lazy { MyColorStore { db } }
    val meta by lazy { MetaPrefs { db } }                     // week_start · retro_style (DESIGN.md §6-2 · §6-4)
    val weekly by lazy { WeeklyRepo(db) }
}

class DiaryApp : Application() {
    lateinit var graph: AppGraph
        private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        app.paperdiary.ui.theme.PaperTypeface.load(this)   // 위젯 안 글씨용 Pretendard·고운돋움 (백그라운드)
        RestoreRecovery.run(this)                // 1. DB 열기 전에 덜 끝난 복원 마무리/원복 (⑪-5′ 6)
        graph = AppGraph(this)
        PenTools.saveMyColors = { list -> appScope.launch { runCatching { graph.myColors.save(list) } } }
        appScope.launch {
            runCatching { PenTools.myColors.value = graph.myColors.load() }   // 펜 내 색 (DESIGN.md §5)
            runCatching { graph.weekly.resumePending() }
            runCatching { graph.meta.load() }                                 // 주 시작 요일 · 회고 모양 (DESIGN.md §6-2 · §6-4)
            runCatching { graph.binder.purgeTrash() }   // 2. 휴지통 7일 (⑭)
            runCatching { graph.sweeper.sweep() }       // 3. 쓰지 않는 그림 정리 (⑫-6′ · ⑬-5′)
        }
        AutoBackupWorker.schedule(this)           // 4. 하루 한 번 자동 백업 (⑪-3)
    }
}

val Context.graph: AppGraph get() = (applicationContext as DiaryApp).graph
