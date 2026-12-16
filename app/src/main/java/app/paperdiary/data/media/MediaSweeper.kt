package app.paperdiary.data.media

import app.paperdiary.core.media.MediaFile
import app.paperdiary.core.media.MediaRules
import app.paperdiary.data.LiveHistories
import app.paperdiary.data.Locks
import app.paperdiary.data.db.DiaryDao
import app.paperdiary.data.now
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * ⑫-6′ · ⑬-5′ · ⑭-5 쓰지 않는 그림 정리.
 * 순서: 앱 시작 → 덜 끝난 복원 마무리(RestoreRecovery) → sweep. 복원 표시가 남아 있으면 건너뛰어요.
 * 내보내기·복원과 같은 Locks.backup 안에서 돌아요.
 */
class MediaSweeper(private val dao: DiaryDao, private val media: MediaStore, private val restoreActive: () -> Boolean) {

    suspend fun sweep(): Int = Locks.backup.withLock {
        if (restoreActive()) return@withLock 0
        withContext(Dispatchers.IO) {
            val used = HashSet<String>().apply {
                addAll(dao.allPhotoHashes())
                addAll(dao.allStickerHashesOnPages())
                addAll(dao.visibleMyStickerHashes())
                addAll(dao.allPageArtHashes())          // 휴지통 속지 포함
                addAll(dao.allTemplateArtHashes())
                addAll(media.pinned)
                addAll(media.pendingImports())
                addAll(LiveHistories.referencedMedia())
            }
            val files = (media.dir.listFiles().orEmpty().toList() + File(media.dir, "tmp").listFiles().orEmpty().toList())
                .filter { it.isFile }
            val byName = files.associateBy { it.name }
            val targets = MediaRules.sweepTargets(files.map { MediaFile(it.name, it.lastModified()) }, used, media.activeTmpNames(), now())
            targets.count { byName[it]?.delete() == true }
        }
    }
}
