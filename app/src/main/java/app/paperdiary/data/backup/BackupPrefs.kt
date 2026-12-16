package app.paperdiary.data.backup

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** 백업 상태. 복원 진행 상태는 commit()으로 바로 디스크에 써요 (중간에 꺼져도 남게) */
class BackupPrefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)

    var lastBackupSeq: Long?
        get() = if (p.contains("lastSeq")) p.getLong("lastSeq", 0) else null
        set(v) { p.edit().apply { if (v == null) remove("lastSeq") else putLong("lastSeq", v) }.apply() }

    var withMediaDefault: Boolean
        get() = p.getBoolean("withMedia", true)
        set(v) { p.edit().putBoolean("withMedia", v).apply() }

    val restoreState: String? get() = p.getString("restoreState", null)
    val restoreOld: String? get() = p.getString("restoreOld", null)
    val restoreExpect: Map<String, Int>
        get() = p.getString("restoreExpect", null)?.let { runCatching { Json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }.orEmpty()

    fun beginSwap(oldDir: String, expect: Map<String, Int>) {
        p.edit().putString("restoreState", SWAPPING).putString("restoreOld", oldDir)
            .putString("restoreExpect", Json.encodeToString(expect)).commit()
    }
    fun markSwapped() { p.edit().putString("restoreState", SWAPPED).commit() }
    fun clearRestore() { p.edit().remove("restoreState").remove("restoreOld").remove("restoreExpect").commit() }

    val restoreActive get() = restoreState != null

    companion object {
        const val SWAPPING = "SWAPPING"
        const val SWAPPED = "SWAPPED"
    }
}

/**
 * ⑪-5′ 6단계: 앱 시작 때 (DB를 열기 **전에**) 덜 끝난 복원을 마무리하거나 원복해요.
 * - SWAPPING(바꾸던 중 꺼짐) → old/ 로 원복
 * - SWAPPED → 새 DB가 열리고 행 수가 맞으면 old/ 삭제, 아니면 원복
 */
object RestoreRecovery {
    fun run(ctx: Context) {
        val prefs = BackupPrefs(ctx)
        val state = prefs.restoreState ?: return
        val oldDir = prefs.restoreOld?.let(::File)
        val dbFile = ctx.getDatabasePath(app.paperdiary.data.db.AppDatabase.NAME)
        val ok = state == BackupPrefs.SWAPPED && dbFile.exists() && BackupRepo.integrityOk(dbFile) &&
            runCatching { SnapshotInfo.read(dbFile).counts }.getOrNull()?.let { c ->
                listOf("diaries", "pages", "strokes").all { c[it] == prefs.restoreExpect[it] }
            } == true
        if (ok) {
            oldDir?.deleteRecursively()
        } else if (oldDir != null && File(oldDir, dbFile.name).exists()) {
            listOf("", "-wal", "-shm").forEach { File(dbFile.path + it).delete() }
            listOf("", "-wal", "-shm").forEach { s -> File(oldDir, dbFile.name + s).takeIf { it.exists() }?.renameTo(File(dbFile.path + s)) }
            oldDir.deleteRecursively()
        }
        prefs.clearRestore()
    }
}
