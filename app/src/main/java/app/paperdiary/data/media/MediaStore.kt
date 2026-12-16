package app.paperdiary.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import app.paperdiary.core.backup.sha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * ⑫-2′ · ⑬-4 그림 저장소.
 * - files/media/<최종 바이트 해시>.jpg|png — **고치지도 덮지도 않아요** (새 그림 = 새 파일)
 * - 작업마다 다른 tmp → 다 쓴 뒤 해시 이름 붙이기 → 반쪽 파일 없음
 * - 해시가 돌아온 뒤에만 DB에 연결해요
 */
class MediaStore(private val ctx: Context) {
    val dir = File(ctx.filesDir, "media").apply { mkdirs() }
    private val tmpDir = File(dir, "tmp").apply { mkdirs() }

    /** 저장은 했지만 아직 DB에 안 넣은 해시 (⑬-5′) */
    private val pending: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    /** 내보내기 중 스냅숏이 가리키는 해시 (⑫-6′) */
    val pinned: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    /** 지금 쓰고 있는 tmp 이름 */
    private val activeTmp: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    fun pendingImports(): Set<String> = synchronized(pending) { pending.toSet() }
    fun activeTmpNames(): Set<String> = synchronized(activeTmp) { activeTmp.toSet() }

    fun file(hash: String): File = File(dir, "$hash.jpg").takeIf { it.exists() } ?: File(dir, "$hash.png")
    fun exists(hash: String) = file(hash).exists()

    /** 사진: 긴 쪽 2,000px JPEG 88. EXIF 회전은 ImageDecoder가 맞춰요 */
    suspend fun importPhoto(uri: Uri): String = withContext(Dispatchers.IO) {
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            val long = maxOf(info.size.width, info.size.height)
            if (long > 2000) {
                val s = 2000f / long
                d.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
            }
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        write(bmp, Bitmap.CompressFormat.JPEG, 88, "jpg")
    }

    /** 스티커·템플릿 그림: 투명 배경 때문에 PNG */
    suspend fun importPng(bmp: Bitmap): String = withContext(Dispatchers.IO) { write(bmp, Bitmap.CompressFormat.PNG, 100, "png") }

    /** 편집용으로 줄여 읽기 (스티커 만들기 1024px) */
    suspend fun decodeForEdit(uri: Uri, maxSide: Int): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            val long = maxOf(info.size.width, info.size.height)
            if (long > maxSide) {
                val s = maxSide.toFloat() / long
                d.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
            }
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.isMutableRequired = true
        }
    }

    private fun write(bmp: Bitmap, fmt: Bitmap.CompressFormat, q: Int, ext: String): String {
        val tmp = File.createTempFile("imp-", ".tmp", tmpDir)
        activeTmp += tmp.name
        try {
            tmp.outputStream().use { bmp.compress(fmt, q, it); it.fd.sync() }
            val hash = tmp.inputStream().use { sha256(it) }          // 이름 = 저장된 바이트
            val out = File(dir, "$hash.$ext")
            pending += hash
            if (out.exists()) tmp.delete() else check(tmp.renameTo(out)) { "rename failed" }
            return hash
        } finally {
            activeTmp -= tmp.name
            if (tmp.exists()) tmp.delete()
        }
    }

    /** DB에 연결이 끝났거나 실패했을 때 꼭 불러요 (finally) */
    fun release(hash: String) { pending -= hash }

    // ── 화면용 비트맵: 지금 배율에 맞는 크기만, 앱 메모리의 1/8 캐시 ──
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    suspend fun loadScaled(hash: String, targetPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val f = file(hash); if (!f.exists()) return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= targetPx.coerceAtLeast(64)) sample *= 2
        val key = "$hash@$sample"
        cache.get(key) ?: BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?.also { cache.put(key, it) }
    }
}
