package app.paperdiary.core.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.security.MessageDigest

/** ⑪-1 백업 파일(.pdiary = zip) 안의 manifest.json */
@Serializable
data class Manifest(
    val format: Int = FORMAT,
    val dbVersion: Int,
    val appVersion: String,
    val createdAt: Long,
    val changeSeq: Long = 0,                 // ⑪-3′ 스냅숏 시점의 변경 번호
    val withMedia: Boolean = true,           // ⑫-7 "사진 빼고 백업"이면 false
    val counts: Map<String, Int>,            // diaries·pages·strokes·widgets·freeItems·stickers·templates·freePages
                                             // + v10 wishItems·checklistItems·habits·habitChecks·moods·expenses
    val sha256: Map<String, String>,         // 파일 이름 → 해시
) {
    companion object {
        const val FORMAT = 1
        const val NAME = "manifest.json"
        const val DB_ENTRY = "diary.db"
        const val MEDIA_DIR = "media/"
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

        fun parse(text: String): Manifest = json.decodeFromString(text)
        fun Manifest.toJson(): String = json.encodeToString(this)
    }
}

sealed interface Check {
    data class Ok(val manifest: Manifest) : Check
    data class Bad(val why: String) : Check
}

object BackupRules {
    const val MAX_ENTRY_BYTES = 200L * 1024 * 1024
    const val AUTO_KEEP = 3

    const val NOT_BACKUP = "다이어리 백업 파일이 아니에요"
    const val NEED_UPDATE = "앱을 업데이트한 뒤 복원해 주세요"
    const val DAMAGED = "파일이 손상됐어요"

    /** ⑪-4 zip 항목 이름 검사: ../ 경로·절대 경로·이상한 이름 거부 */
    fun isSafeEntry(name: String): Boolean {
        if (name.isEmpty() || name.startsWith("/") || name.startsWith("\\") || name.contains('\u0000')) return false
        if (name.contains(':')) return false
        val parts = name.replace('\\', '/').split('/')
        if (parts.any { it == ".." }) return false
        return name == Manifest.NAME || name == Manifest.DB_ENTRY ||
            (name.startsWith(Manifest.MEDIA_DIR) && parts.size == 2 && parts[1].matches(Regex("[0-9a-f]{64}\\.(jpg|png)")))
    }

    /** ⑪-4 덮기 전 검사 (파일 해시 계산은 호출하는 쪽이 해서 넘겨요) */
    fun check(manifestText: String?, appDbVersion: Int, actualSha: Map<String, String?>, dbIntegrityOk: Boolean): Check {
        val m = manifestText?.let { runCatching { Manifest.parse(it) }.getOrNull() } ?: return Check.Bad(NOT_BACKUP)
        if (Manifest.DB_ENTRY !in m.sha256) return Check.Bad(NOT_BACKUP)
        return when {
            m.format > Manifest.FORMAT || m.dbVersion > appDbVersion -> Check.Bad(NEED_UPDATE)
            m.sha256.any { (n, h) -> actualSha[n] != h } -> Check.Bad(DAMAGED)
            !dbIntegrityOk -> Check.Bad(DAMAGED)
            else -> Check.Ok(m)
        }
    }

    /** ⑪-3 자동 백업 정리: auto-*.pdiary 중 최근 3개만. before-restore-* 는 건드리지 않아요 */
    fun autoToDelete(names: List<String>): List<String> =
        names.filter { it.startsWith("auto-") && it.endsWith(".pdiary") }.sortedDescending().drop(AUTO_KEEP)

    /** ⑪-3′ 바뀐 게 없으면 건너뛰기 */
    fun shouldAutoBackup(seqAtSnapshot: Long, lastBackupSeq: Long?) = lastBackupSeq == null || seqAtSnapshot != lastBackupSeq
}

fun sha256(input: InputStream): String {
    val md = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buf); if (n < 0) break
        md.update(buf, 0, n)
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}

fun sha256(bytes: ByteArray): String = sha256(bytes.inputStream())
