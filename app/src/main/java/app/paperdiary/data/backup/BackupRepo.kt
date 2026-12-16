package app.paperdiary.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import app.paperdiary.BuildConfig
import app.paperdiary.core.backup.BackupRules
import app.paperdiary.core.backup.Check
import app.paperdiary.core.backup.Manifest
import app.paperdiary.core.backup.Manifest.Companion.toJson
import app.paperdiary.core.backup.sha256
import app.paperdiary.core.db.Schema
import app.paperdiary.data.Locks
import app.paperdiary.data.db.AppDatabase
import app.paperdiary.data.media.MediaStore
import app.paperdiary.data.now
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 백업 파일을 쓸 곳 */
sealed interface Sink {
    data class ToUri(val uri: Uri) : Sink          // SAF: 내 파일·구글 드라이브 폴더 등
    data class ToFile(val file: File) : Sink       // 앱 안 자동 백업
}

data class Inspected(val manifest: Manifest, val dir: File)

/**
 * ⑪ 백업·복원 (+ #250 · #256 고친 판)
 * - 내보내기 전체(스냅숏 → media 담기 → zip 완료)를 Locks.backup 안에서 · 스냅숏이 가리키는 해시는 pinned
 * - 복원: 지우지 않고 옆에 두고 바꾸기 + 다음 시작 때 마무리/원복 (RestoreRecovery)
 */
class BackupRepo(
    private val ctx: Context,
    private val db: () -> AppDatabase,
    private val closeDb: () -> Unit,
    private val media: MediaStore,
) {
    val prefs = BackupPrefs(ctx)
    val autoDir = File(ctx.filesDir, "autobackup").apply { mkdirs() }
    private val dbFile get() = ctx.getDatabasePath(AppDatabase.NAME)

    // ── 내보내기 ────────────────────────────────────────

    /** skipIfSeq와 스냅숏 변경 번호가 같으면 아무것도 안 쓰고 null */
    suspend fun export(sink: Sink, withMedia: Boolean = true, skipIfSeq: Long? = null): Result<Manifest?> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 30) Locks.backup.withLock { exportLocked(sink, withMedia, skipIfSeq) }
                else Locks.edit.withLock { Locks.backup.withLock { exportLocked(sink, withMedia, skipIfSeq) } }
            }
        }

    /** 잠금을 이미 잡은 상태에서만 불러요 (API 29 이하면 edit도) */
    private suspend fun exportLocked(sink: Sink, withMedia: Boolean, skipIfSeq: Long?): Manifest? {
        val snap = File.createTempFile("snap-", ".db", ctx.cacheDir).apply { delete() }   // 작업마다 다른 파일
        try {
            snapshot(snap)
            val info = SnapshotInfo.read(snap)
            if (skipIfSeq != null && info.changeSeq == skipIfSeq) return null
            val hashes = if (withMedia) info.allMedia else info.artOnly          // ⑭-5 속지 배경은 늘 담아요
            media.pinned += hashes
            try {
                val files = buildMap {
                    put(Manifest.DB_ENTRY, snap)
                    hashes.forEach { h -> media.file(h).takeIf { it.exists() }?.let { put(Manifest.MEDIA_DIR + it.name, it) } }
                }
                val m = Manifest(
                    dbVersion = Schema.VERSION, appVersion = BuildConfig.VERSION_NAME, createdAt = now(),
                    changeSeq = info.changeSeq, withMedia = withMedia, counts = info.counts,
                    sha256 = files.mapValues { (_, f) -> f.inputStream().use { sha256(it) } },
                )
                writeZip(sink, m, files)
                return m
            } finally {
                media.pinned -= hashes
            }
        } finally {
            snap.delete()
        }
    }

    private suspend fun snapshot(snap: File) {
        val sdb = db().openHelper.writableDatabase
        if (Build.VERSION.SDK_INT >= 30) {                                      // SQLite 3.28+ → VACUUM INTO
            sdb.execSQL("VACUUM INTO '${snap.path.replace("'", "''")}'")
            return
        }
        // ⑪-2″ 구형: 모든 쓰기를 멈춘 상태(Locks.edit)에서 체크포인트 결과 확인 후 복사
        repeat(3) {
            val ok = sdb.query("PRAGMA wal_checkpoint(TRUNCATE)").use { c ->
                c.moveToFirst() && c.getInt(0) == 0 && c.getInt(1) == c.getInt(2)
            }
            if (ok) { dbFile.copyTo(snap, overwrite = true); return }
            delay(200)
        }
        error("checkpoint busy")                                                 // 이번 백업은 건너뛰고 다음에
    }

    private fun writeZip(sink: Sink, m: Manifest, files: Map<String, File>) {
        fun write(os: OutputStream) = ZipOutputStream(os.buffered()).use { z ->
            z.putNextEntry(ZipEntry(Manifest.NAME)); z.write(m.toJson().toByteArray()); z.closeEntry()
            files.forEach { (name, f) -> z.putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
        when (sink) {
            is Sink.ToUri -> ctx.contentResolver.openOutputStream(sink.uri, "wt")!!.use(::write)
            is Sink.ToFile -> {
                val tmp = File(sink.file.parentFile, sink.file.name + ".part")
                tmp.outputStream().use { write(it); }
                check(tmp.renameTo(sink.file)) { "rename failed" }
            }
        }
    }

    /** ⑪-3′ 자동 백업 하루 한 번: 바뀐 게 없으면 건너뛰고, auto-* 최근 3개만 */
    suspend fun autoBackup(): Result<Manifest?> {
        val f = File(autoDir, "auto-${LocalDate.now()}.pdiary")
        val r = export(Sink.ToFile(f), withMedia = true, skipIfSeq = prefs.lastBackupSeq)
        r.getOrNull()?.let { prefs.lastBackupSeq = it.changeSeq }
        BackupRules.autoToDelete(autoDir.list().orEmpty().toList()).forEach { File(autoDir, it).delete() }
        return r
    }

    // ── 복원 ────────────────────────────────────────────

    /** ⑪-4 + ⑪-5′ 1단계: 덮기 전에 검사하고, 임시 DB를 따로 열어 이전·검증까지 */
    suspend fun inspect(src: Uri): Check = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "restore-${now()}").apply { mkdirs() }
        val bad = { why: String -> dir.deleteRecursively(); Check.Bad(why) }
        val opened = runCatching { ctx.contentResolver.openInputStream(src)!!.use { unzipSafe(it, dir) } }
        if (opened.isFailure) return@withContext bad(BackupRules.NOT_BACKUP)
        val manifestText = File(dir, Manifest.NAME).takeIf { it.exists() }?.readText()
        val shaOf = { name: String -> File(dir, name).takeIf { it.exists() }?.inputStream()?.use { sha256(it) } }
        val parsed = manifestText?.let { runCatching { Manifest.parse(it) }.getOrNull() }
        val actual = parsed?.sha256?.keys?.associateWith(shaOf).orEmpty()
        val dbF = File(dir, Manifest.DB_ENTRY)
        val check = BackupRules.check(manifestText, Schema.VERSION, actual, dbF.exists() && integrityOk(dbF))
        if (check !is Check.Ok) return@withContext bad((check as Check.Bad).why)

        // 임시 DB를 Room으로 열면 옛 버전이면 MIGRATION_x_9 이 돌고 스키마 검사까지 해요
        val migrated = runCatching {
            val tmpDb = AppDatabase.build(ctx, dbF.absolutePath)
            try { tmpDb.openHelper.writableDatabase.query("SELECT COUNT(*) FROM PageEntity").close() } finally { tmpDb.close() }
            integrityOk(dbF) && SnapshotInfo.read(dbF).counts.matches(check.manifest.counts)
        }.getOrDefault(false)
        if (!migrated) return@withContext bad(BackupRules.DAMAGED)
        Check.Ok(check.manifest).also { pendingDir = dir }
    }

    /** inspect가 통과시킨 폴더 (restore가 써요) */
    @Volatile private var pendingDir: File? = null

    /**
     * ⑪-5′ 2~5단계. 성공하면 앱을 다시 시작해요 (ProcessPhoenix).
     * 실패하면 예외 → 지금 내용 그대로.
     */
    suspend fun restore(m: Manifest) = withContext(Dispatchers.IO) {
        val dir = checkNotNull(pendingDir) { "inspect 먼저" }
        Locks.edit.withLock {                                                         // 2. 쓰기 잠금
            Locks.backup.withLock {
                val before = File(autoDir, "before-restore-${now()}.pdiary")
                checkNotNull(exportLocked(Sink.ToFile(before), withMedia = true, skipIfSeq = null)) // 3. 성공 확인
                val old = File(ctx.filesDir, "restore-old-${now()}").apply { mkdirs() }
                prefs.beginSwap(old.path, m.counts)                                    // 4. 진행 상태 먼저 기록
                closeDb()
                listOf("", "-wal", "-shm").forEach { s ->
                    File(dbFile.path + s).takeIf { it.exists() }?.let { check(it.renameTo(File(old, AppDatabase.NAME + s))) }
                }
                val tmp = File(dbFile.parentFile, AppDatabase.NAME + ".incoming")
                File(dir, Manifest.DB_ENTRY).copyTo(tmp, overwrite = true)
                listOf("-wal", "-shm").forEach { s -> File(dir, Manifest.DB_ENTRY + s).takeIf { it.exists() }?.copyTo(File(dbFile.path + s), true) }
                check(tmp.renameTo(dbFile))
                File(dir, "media").listFiles().orEmpty().forEach { f ->               // 없는 파일만 더하기 (⑫-7)
                    val out = File(media.dir, f.name); if (!out.exists()) f.copyTo(out)
                }
                prefs.markSwapped()                                                    // 5. 다음 시작 때 검증
                dir.deleteRecursively(); pendingDir = null
            }
        }
    }

    /** "복원 전으로 되돌리기": 가장 최근 before-restore 파일을 같은 절차로 (다른 임시 경로) */
    fun latestBeforeRestore(): File? = autoDir.listFiles { f -> f.name.startsWith("before-restore-") }?.maxByOrNull { it.name }

    fun autoBackups(): List<File> = autoDir.listFiles { f -> f.name.endsWith(".pdiary") }.orEmpty().sortedByDescending { it.name }

    // ── 도우미 ──────────────────────────────────────────

    private fun unzipSafe(input: InputStream, dir: File) = ZipInputStream(input.buffered()).use { z ->
        while (true) {
            val e = z.nextEntry ?: break
            require(!e.isDirectory && BackupRules.isSafeEntry(e.name)) { "bad entry ${e.name}" }
            val out = File(dir, e.name).apply { parentFile?.mkdirs() }
            require(out.canonicalPath.startsWith(dir.canonicalPath + File.separator))
            out.outputStream().use { o -> LimitedStream(z, BackupRules.MAX_ENTRY_BYTES).copyTo(o) }
        }
    }

    private class LimitedStream(input: InputStream, private val max: Long) : FilterInputStream(input) {
        private var n = 0L
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) { n += it; require(n <= max) { "too big" } } }
        override fun close() {}   // zip 스트림은 닫지 않아요
    }

    companion object {
        fun integrityOk(f: File): Boolean = runCatching {
            SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
                d.rawQuery("PRAGMA integrity_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
            }
        }.getOrDefault(false)

        /** v10 개수는 manifest에 있을 때만 비교해요 (v9 이하 백업은 이 표가 이전 뒤 비어 있어요) */
        private fun Map<String, Int>.matches(expect: Map<String, Int>) =
            listOf("diaries", "pages", "strokes", "widgets", "freeItems").all { this[it] == expect[it] } &&
                SnapshotInfo.V10_COUNTS.keys.all { it !in expect || this[it] == expect[it] }
    }
}

/** 스냅숏에서 읽는 것들 (라이브 DB가 아니라 스냅숏 기준 ⑪-3′) */
data class SnapshotInfo(val counts: Map<String, Int>, val changeSeq: Long, val allMedia: Set<String>, val artOnly: Set<String>) {
    companion object {
        /** v10 표 6개 (counts 이름 → 표 이름). v9 이하 백업 manifest에는 없어요 */
        val V10_COUNTS = mapOf(
            "wishItems" to "wish_item", "checklistItems" to "checklist_item", "habits" to "habit",
            "habitChecks" to "habit_check", "moods" to "mood", "expenses" to "expense",
        )

        fun read(f: File): SnapshotInfo = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
            fun count(sql: String) = d.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            fun list(sql: String) = d.rawQuery(sql, null).use { c -> buildSet { while (c.moveToNext()) c.getString(0)?.let(::add) } }
            val counts = mapOf(
                "diaries" to count("SELECT COUNT(*) FROM DiaryEntity"),
                "pages" to count("SELECT COUNT(*) FROM PageEntity"),
                "strokes" to count("SELECT COUNT(*) FROM StrokeEntity"),
                "widgets" to count("SELECT COUNT(*) FROM WidgetEntity"),
                "freeItems" to count("SELECT COUNT(*) FROM FreeItemEntity"),
                "stickers" to count("SELECT COUNT(*) FROM StickerEntity"),
                "templates" to count("SELECT COUNT(*) FROM TemplateEntity"),
                "freePages" to count("SELECT COUNT(*) FROM PageEntity WHERE kind = 'FREE'"),
            ) + V10_COUNTS.mapValues { (_, table) -> count("SELECT COUNT(*) FROM `$table`") }
            val seq = d.rawQuery("SELECT value FROM MetaEntity WHERE key = 'changeSeq'", null).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
            val art = list("SELECT substr(art, 3) FROM PageEntity WHERE art LIKE 'm:%'") +
                list("SELECT substr(art, 3) FROM TemplateEntity WHERE art LIKE 'm:%'")
            val other = list("SELECT photo FROM WidgetEntity WHERE photo IS NOT NULL") +
                list("SELECT substr(sticker, 3) FROM FreeItemEntity WHERE sticker LIKE 'm:%'") +
                list("SELECT substr(ref, 3) FROM StickerEntity WHERE ref LIKE 'm:%' AND hidden = 0")
            SnapshotInfo(counts, seq, art + other, art)
        }
    }
}
