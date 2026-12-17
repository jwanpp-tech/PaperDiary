package app.paperdiary.data.template

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import app.paperdiary.core.db.PaperBg
import app.paperdiary.core.geom.Paper
import app.paperdiary.core.media.MediaRef
import app.paperdiary.core.template.BuiltinTemplates
import app.paperdiary.core.template.ItemSlot
import app.paperdiary.core.template.Layout
import app.paperdiary.core.template.WidgetSlot
import app.paperdiary.data.Locks
import app.paperdiary.data.TemplateChoice
import app.paperdiary.data.db.DiaryDao
import app.paperdiary.data.db.FreeKind
import app.paperdiary.data.db.TemplateEntity
import app.paperdiary.data.media.MediaStore
import app.paperdiary.data.now
import app.paperdiary.data.uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** ⑭ 속지 템플릿 */
class TemplateRepo(private val ctx: Context, private val dao: DiaryDao, private val media: MediaStore) {

    val builtins: List<TemplateChoice> = BuiltinTemplates.all.map { TemplateChoice(it.ref, it.name, it.background, it.art, it.layout, it.second) }

    fun mine(): Flow<List<TemplateChoice>> = dao.myTemplates().map { rows ->
        rows.map { TemplateChoice("m:${it.id}", it.name, it.background, it.art, Layout.parse(it.layoutJson)) }
    }

    suspend fun delete(ref: String) = Locks.edit.withLock { dao.deleteTemplate(ref.removePrefix("m:")) }   // 넣은 속지는 그대로

    /** ⑭-4 "이 속지를 템플릿으로": 배경·위젯·스티커 배치만. 필기는 빼고, 위젯 안 내용(체크·사진)은 비워요 */
    suspend fun saveFromPage(pageId: String, name: String) = Locks.edit.withLock {
        val page = dao.page(pageId) ?: return@withLock
        val layout = Layout(
            widgets = dao.widgetsOf(pageId).map { WidgetSlot(it.type.name, it.col, it.row, it.spanW, it.spanH, it.angle) },
            items = dao.itemsOf(pageId).filter { it.kind == FreeKind.STICKER }
                .map { ItemSlot(it.kind.name, it.x, it.y, it.w, it.h, null, it.sticker, it.angle, it.flip) },
        )
        dao.upsertTemplate(TemplateEntity(uuid(), name, page.background, page.art, layout.toJson(), now()))
    }

    /** ⑭-4 그림 가져오기: A5 비율, 짧은 변 2480px(≈300dpi) PNG, 맞추기/채우기 */
    suspend fun importImage(uri: Uri, name: String, fill: Boolean) {
        val src = media.decodeForEdit(uri, maxSide = 3508)
        saveArt(withContext(Dispatchers.Default) { fitA5(src, fill) }, name)
    }

    /** ⑭-4 PDF 가져오기: 고른 쪽마다 템플릿 하나 */
    suspend fun importPdf(uri: Uri, baseName: String, pages: List<Int>? = null, fill: Boolean = false) = withContext(Dispatchers.IO) {
        ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
            PdfRenderer(fd).use { pdf ->
                val which = pages ?: (0 until pdf.pageCount).toList()
                for (i in which) {
                    val bmp = pdf.openPage(i).use { p ->
                        val scale = 2480f / minOf(p.width, p.height)
                        Bitmap.createBitmap((p.width * scale).toInt(), (p.height * scale).toInt(), Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(Color.WHITE)
                            p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                    saveArt(fitA5(bmp, fill), if (which.size > 1) "$baseName ${i + 1}쪽" else baseName)
                }
            }
        }
    }

    private suspend fun saveArt(bmp: Bitmap, name: String) {
        val hash = media.importPng(bmp)
        try {
            Locks.edit.withLock {
                dao.upsertTemplate(TemplateEntity(uuid(), name, PaperBg.PLAIN, MediaRef.mine(hash), Layout().toJson(), now()))
            }
        } finally { media.release(hash) }
    }

    companion object {
        /** A5(148:210) 캔버스에 맞추기(남는 곳 투명 → 종이색) / 채우기(잘라내기) */
        fun fitA5(src: Bitmap, fill: Boolean): Bitmap {
            val w = 2480; val h = (w * Paper.HEIGHT_MM / Paper.WIDTH_MM).toInt()
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(out)
            val s = if (fill) maxOf(w / src.width.toFloat(), h / src.height.toFloat()) else minOf(w / src.width.toFloat(), h / src.height.toFloat())
            val dw = src.width * s; val dh = src.height * s
            val l = (w - dw) / 2; val t = (h - dh) / 2
            c.drawBitmap(src, null, android.graphics.RectF(l, t, l + dw, t + dh), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            return out
        }
    }
}
