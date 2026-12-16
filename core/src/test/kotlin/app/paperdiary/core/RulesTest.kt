package app.paperdiary.core

import app.paperdiary.core.backup.BackupRules
import app.paperdiary.core.backup.Check
import app.paperdiary.core.backup.Manifest
import app.paperdiary.core.backup.Manifest.Companion.toJson
import app.paperdiary.core.geom.Box
import app.paperdiary.core.geom.Frame
import app.paperdiary.core.geom.Grid
import app.paperdiary.core.geom.Pt
import app.paperdiary.core.geom.lassoPick
import app.paperdiary.core.ink.InputBatch
import app.paperdiary.core.ink.InputCodec
import app.paperdiary.core.ink.InputPoint
import app.paperdiary.core.media.MediaFile
import app.paperdiary.core.media.MediaRules
import app.paperdiary.core.pen.PenSpec
import app.paperdiary.core.pen.recolor
import app.paperdiary.core.template.BuiltinStickers
import app.paperdiary.core.template.Layout
import app.paperdiary.core.template.WidgetSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RulesTest {
    private fun near(a: Pt, b: Pt) = abs(a.x - b.x) < 1e-3 && abs(a.y - b.y) < 1e-3

    @Test fun rotated_widget_local_page_roundtrip() {   // 25 · 29
        val f = Frame(Box(20f, 30f, 80f, 70f), angleDeg = 15f)
        for (p in listOf(Pt(0f, 0f), Pt(10f, 5f), Pt(60f, 40f))) assertTrue(near(p, f.pageToLocal(f.localToPage(p))))
        assertTrue(near(Pt(50f, 50f), f.localToPage(Pt(30f, 20f))))  // 가운데는 회전해도 가운데
        assertTrue(f.hit(Pt(50f, 50f))); assertFalse(f.hit(Pt(5f, 5f)))
    }

    @Test fun lasso_needs_more_than_half_inside() {
        val loop = listOf(Pt(0f, 0f), Pt(10f, 0f), Pt(10f, 10f), Pt(0f, 10f))
        val picked = lassoPick(
            mapOf(
                "in" to listOf(Pt(1f, 1f), Pt(2f, 2f), Pt(20f, 20f)),
                "half" to listOf(Pt(1f, 1f), Pt(20f, 20f)),
                "out" to listOf(Pt(20f, 20f)),
            ), loop,
        )
        assertEquals(setOf("in"), picked)
    }

    @Test fun grid_snap_stays_inside() {
        assertEquals(0 to 0, Grid.snap(Pt(-50f, -50f), 2, 2))
        assertEquals(Grid.COLS - 2 to Grid.ROWS - 2, Grid.snap(Pt(500f, 500f), 2, 2))
    }

    @Test fun codec_roundtrip_and_transform_keep_every_field() {   // #227
        val b = InputBatch(0.1f, listOf(InputPoint(1f, 2f, 0, 3, 0.4f, 0.2f, 1.1f), InputPoint(3f, 4f, 16, 3, 0.9f, -1f, -1f)))
        assertEquals(b, InputCodec.decode(InputCodec.encode(b)))
        val moved = InputCodec.decode(InputCodec.transform(InputCodec.encode(b)) { it + Pt(10f, 0f) })
        assertEquals(listOf(11f, 13f), moved.points.map { it.x })
        assertEquals(b.points.map { it.copy(x = 0f) }, moved.points.map { it.copy(x = 0f) })
        assertEquals(0.1f, moved.strokeUnitLengthCm)
    }

    @Test fun highlighter_recolor_keeps_alpha() {   // 23
        assertEquals(PenSpec.HL_ALPHA, recolor(0, 0xFF112233.toInt()) ushr 24)
        assertEquals(0xFF, recolor(1, 0xFF112233.toInt()) ushr 24)
    }

    @Test fun pen_palette_and_my_colors() {   // DESIGN.md §5
        assertEquals(8, PenSpec.PEN_COLORS.size)
        assertEquals(listOf(0xFF1F1F1F, 0xFF3E5C8A, 0xFFC0453A).map { it.toInt() }, PenSpec.PEN_COLORS.take(3))
        var my = emptyList<Int>()
        for (i in 1..10) my = app.paperdiary.core.pen.addMyColor(my, 0xFF000000.toInt() or i)
        assertEquals(PenSpec.MY_COLORS_MAX, my.size)
        assertEquals(0xFF00000A.toInt(), my.first())                     // 새 색이 맨 앞
        assertFalse((0xFF000000.toInt() or 1) in my)                     // 가장 오래된 색부터 빠짐
        my = app.paperdiary.core.pen.addMyColor(my, 0xFF000005.toInt())  // 같은 색은 앞으로만
        assertEquals(listOf(5, 10, 9), my.take(3).map { it and 0xFF })
        assertEquals(8, my.distinct().size)
        assertEquals(0xFF, app.paperdiary.core.pen.addMyColor(emptyList(), 0x40123456).first() ushr 24)
    }

    @Test fun eyedropper_knows_paper() {
        assertTrue(app.paperdiary.core.pen.isPaperColor(0xFFFAFAF8.toInt()))
        assertTrue(app.paperdiary.core.pen.isPaperColor(0xFFE4E7E1.toInt()))   // 모눈 근처
        assertFalse(app.paperdiary.core.pen.isPaperColor(0xFF3E5C8A.toInt()))
        assertFalse(app.paperdiary.core.pen.isPaperColor(0xFFD0D0D0.toInt()))
    }

    @Test fun zip_entry_names() {
        val h = "a".repeat(64)
        assertTrue(BackupRules.isSafeEntry("manifest.json"))
        assertTrue(BackupRules.isSafeEntry("diary.db"))
        assertTrue(BackupRules.isSafeEntry("media/$h.jpg"))
        assertFalse(BackupRules.isSafeEntry("../evil"))
        assertFalse(BackupRules.isSafeEntry("media/../../x.jpg"))
        assertFalse(BackupRules.isSafeEntry("/etc/passwd"))
        assertFalse(BackupRules.isSafeEntry("media/sub/$h.jpg"))
    }

    @Test fun backup_check() {   // 44 · 45
        val m = Manifest(dbVersion = 9, appVersion = "1", createdAt = 0, counts = emptyMap(), sha256 = mapOf("diary.db" to "x"))
        assertTrue(BackupRules.check(m.toJson(), 9, mapOf("diary.db" to "x"), true) is Check.Ok)
        assertEquals(Check.Bad(BackupRules.DAMAGED), BackupRules.check(m.toJson(), 9, mapOf("diary.db" to "y"), true))
        assertEquals(Check.Bad(BackupRules.NOT_BACKUP), BackupRules.check("not json", 9, emptyMap(), true))
        assertEquals(Check.Bad(BackupRules.NOT_BACKUP), BackupRules.check(null, 9, emptyMap(), true))
        assertEquals(Check.Bad(BackupRules.NEED_UPDATE), BackupRules.check(m.copy(dbVersion = 10).toJson(), 9, mapOf("diary.db" to "x"), true))
        assertEquals(Check.Bad(BackupRules.DAMAGED), BackupRules.check(m.toJson(), 9, mapOf("diary.db" to "x"), false))
    }

    @Test fun auto_backup_keeps_three_and_before_restore() {   // 48
        val names = listOf("auto-2026-12-01.pdiary", "auto-2026-12-02.pdiary", "auto-2026-12-03.pdiary", "auto-2026-12-04.pdiary", "before-restore-1.pdiary")
        assertEquals(listOf("auto-2026-12-01.pdiary"), BackupRules.autoToDelete(names))
        assertFalse(BackupRules.shouldAutoBackup(5, 5)); assertTrue(BackupRules.shouldAutoBackup(6, 5))
    }

    @Test fun sweep_rules() {   // 70 · 71 · 73-1
        val now = 10 * MediaRules.DAY_MS
        val files = listOf(
            MediaFile("used.png", 0), MediaFile("old.png", 0), MediaFile("new.jpg", now - 1000),
            MediaFile("imp-1.tmp", 0), MediaFile("imp-2.tmp", 0), MediaFile("imp-3.tmp", now - 1000),
        )
        assertEquals(listOf("old.png", "imp-2.tmp"), MediaRules.sweepTargets(files, setOf("used"), setOf("imp-1.tmp"), now))
    }

    @Test fun layout_json_roundtrip() {
        val l = Layout(widgets = listOf(WidgetSlot("TODO", 0, 0, 4, 6)))
        assertEquals(l, Layout.parse(l.toJson()))
        assertEquals(Layout(), Layout.parse("broken"))
        assertEquals(20, BuiltinStickers.all.size)
    }
}
