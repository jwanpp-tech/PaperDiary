package app.paperdiary.data.sticker

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import app.paperdiary.core.media.MediaRef
import app.paperdiary.data.Locks
import app.paperdiary.data.db.DiaryDao
import app.paperdiary.data.db.StickerEntity
import app.paperdiary.data.media.MediaStore
import app.paperdiary.data.now
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface MakeResult {
    data class Done(val ref: String) : MakeResult
    data class CutByHand(val source: Bitmap) : MakeResult     // 자동 분리 실패 → 손으로 오리기 화면
}

/** ⑬ 스티커 서랍 */
class StickerRepo(private val dao: DiaryDao, private val media: MediaStore) {
    fun mine() = dao.myStickers()
    fun recent() = dao.recentStickers()

    /** 붙일 때 '최근' 순서 남기기 (기본 스티커는 쓴 적 있을 때만 행이 생겨요). Locks.edit 안에서 불러요 */
    suspend fun touch(ref: String) {
        dao.insertStickerIfMissing(ref, now())
        dao.touchStickerRow(ref, now())
    }

    suspend fun hide(ref: String) = Locks.edit.withLock { dao.hideSticker(ref) }

    private val segmenter by lazy {
        SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
    }

    /** ⑬-4 사진 → 피사체 분리(기기 안) → 투명 여백 자르기 → PNG 저장 → 서랍에. 무거운 일은 잠금 밖 */
    suspend fun makeFromPhoto(uri: Uri): MakeResult {
        val src = media.decodeForEdit(uri, maxSide = 1024)
        val fg = runCatching { segmenter.process(InputImage.fromBitmap(src, 0)).await().foregroundBitmap }.getOrNull()
            ?: return MakeResult.CutByHand(src)
        val trimmed = withContext(Dispatchers.Default) { trimTransparent(fg, pad = 8) } ?: return MakeResult.CutByHand(src)
        return MakeResult.Done(saveToDrawer(trimmed))
    }

    /** 손으로 오린 결과(또는 붓으로 손본 결과)를 서랍에 넣기 */
    suspend fun saveToDrawer(bmp: Bitmap): String {
        val hash = media.importPng(bmp)
        try {
            val ref = MediaRef.mine(hash)
            Locks.edit.withLock { dao.upsertSticker(StickerEntity(ref, addedAt = now())) }
            return ref
        } finally {
            media.release(hash)
        }
    }

    companion object {
        fun trimTransparent(b: Bitmap, pad: Int): Bitmap? {
            var l = b.width; var t = b.height; var r = -1; var btm = -1
            val row = IntArray(b.width)
            for (y in 0 until b.height) {
                b.getPixels(row, 0, b.width, 0, y, b.width, 1)
                for (x in 0 until b.width) if (Color.alpha(row[x]) > 8) {
                    if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > btm) btm = y
                }
            }
            if (r < 0) return null
            l = (l - pad).coerceAtLeast(0); t = (t - pad).coerceAtLeast(0)
            r = (r + pad).coerceAtMost(b.width - 1); btm = (btm + pad).coerceAtMost(b.height - 1)
            return Bitmap.createBitmap(b, l, t, r - l + 1, btm - t + 1)
        }
    }
}
