package app.paperdiary

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.paperdiary.core.db.Schema
import app.paperdiary.data.db.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 기기(또는 에뮬레이터)에서 진짜 Room으로 v1 → v10을 열어 봐요.
 * Room은 열 때 엔티티와 실제 표를 비교해서, 하나라도 다르면 IllegalStateException을 던져요.
 * → 이 테스트가 녹색이면 "마이그레이션 SQL = 엔티티" 가 기기에서도 맞다는 뜻이에요 (#276 A 통과 기준).
 *
 * 실행: Android Studio에서 이 파일 ▶, 또는 ./gradlew :app:connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class MigrationInstrumentedTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "migration-test.db"

    @Before @After fun clean() { ctx.deleteDatabase(name) }

    private fun createAt(version: Int, seed: SQLiteDatabase.() -> Unit = {}) {
        val f = ctx.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            Schema.V1.forEach(db::execSQL)
            if (version > 1) Schema.migrate(object : app.paperdiary.core.db.SqlTarget {
                override fun exec(sql: String) = db.execSQL(sql)
                override fun columns(table: String) = db.rawQuery("PRAGMA table_info(`$table`)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
                }
            }, 1, version)
            db.seed()
            db.version = version
        }
    }

    @Test fun every_old_version_opens_with_room_and_keeps_strokes() = runBlocking {
        for (v in 1..10) {
            clean()
            createAt(v) {
                execSQL("INSERT INTO PageEntity (id, date, background) VALUES ('p1', '2026-12-07', 'PLAIN')")
                execSQL("INSERT INTO StrokeEntity (id, pageId, brushFamily, colorArgb, sizeMm, inputs, createdAt) VALUES ('s1', 'p1', 'pressurePen', 0, 0.5, x'00', 1)")
            }
            val db = AppDatabase.build(ctx, name)
            try {
                assertEquals("v$v", 1, db.dao().strokeRows(listOf("s1")).size)        // 열리면서 검사 통과 + 필기 그대로
                assertEquals("v$v", 1, db.dao().page("p1")?.let { 1 } ?: 0)
            } finally { db.close() }
        }
    }

    @Test fun v5_orphan_strokes_become_legacy_pages() = runBlocking {    // 확인 목록 41
        createAt(5) {
            execSQL("INSERT INTO StrokeEntity (id, pageId, brushFamily, colorArgb, sizeMm, inputs, createdAt, layer) VALUES ('s1', 'orphan', 'marker', 0, 0.5, x'00', 1, 1)")
            execSQL("INSERT INTO FreeItemEntity (id, pageId, kind, x, y, w, h) VALUES ('f1', 'free', 'TEXT', 1, 1, 1, 1)")
            execSQL("INSERT INTO StrokeEntity (id, pageId, brushFamily, colorArgb, sizeMm, inputs, createdAt, layer) VALUES ('c1', '', 'marker', 0, 0.5, x'00', 1, 1)")
        }
        val db = AppDatabase.build(ctx, name)
        try {
            assertEquals(1f, db.dao().page("orphan")!!.lastScale)
            assertEquals("legacy", db.dao().page("free")!!.diaryId)
            assertEquals(null, db.dao().page(""))
        } finally { db.close() }
    }

    @Test fun monthBarsSavesAndSignalsBackup() = runBlocking {
        val db = AppDatabase.build(ctx, name)
        try {
            val prefs = app.paperdiary.data.MetaPrefs { db }
            prefs.load()
            assertEquals(false, prefs.monthBars.value)
            val before = db.dao().changeSeq()!!
            prefs.setMonthBars(true)
            prefs.setMonthBars(true)
            assertEquals(before + 1, db.dao().changeSeq())
            val loaded = app.paperdiary.data.MetaPrefs { db }
            loaded.load()
            assertEquals(true, loaded.monthBars.value)
            loaded.setMonthBars(false)
            assertEquals(0L, db.dao().metaValue("month_bars"))
            assertEquals(before + 2, db.dao().changeSeq())
        } finally { db.close() }
    }

    @Test fun fresh_install_has_change_seq() = runBlocking {
        val db = AppDatabase.build(ctx, name)
        try { assertEquals(0L, db.dao().changeSeq()) } finally { db.close() }
    }
}
