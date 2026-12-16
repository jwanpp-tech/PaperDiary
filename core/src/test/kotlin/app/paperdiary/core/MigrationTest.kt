package app.paperdiary.core

import app.paperdiary.core.db.Schema
import app.paperdiary.core.db.SqlTarget
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * 진짜 SQLite에서 v1 → v9 이전을 돌려 봐요 (확인 목록 38′·41·46·60·73′·82, #276 "v1→v9 한 번에").
 * Room의 스키마 검사 규칙(열 이름·형·NOT NULL·기본 키, 엔티티에 기본값이 있으면 그 값)을 그대로 따라 비교해요.
 */
class MigrationTest {
    private lateinit var c: Connection
    private val t = object : SqlTarget {
        override fun exec(sql: String) { c.createStatement().use { it.execute(sql) } }
        override fun columns(table: String) = cols(c, table).keys
    }

    @Before fun open() { c = DriverManager.getConnection("jdbc:sqlite::memory:") }
    @After fun close() { c.close() }

    private fun v(n: Int) { Schema.V1.forEach(t::exec); if (n > 1) Schema.migrate(t, 1, n) }
    private fun q(sql: String): List<List<Any?>> = c.createStatement().use { st ->
        st.executeQuery(sql).use { rs ->
            val n = rs.metaData.columnCount
            buildList { while (rs.next()) add((1..n).map { rs.getObject(it) }) }
        }
    }
    private fun one(sql: String) = q(sql).single().single()

    data class Col(val type: String, val notNull: Boolean, val pk: Int, val dflt: String?)

    private fun cols(conn: Connection, table: String): Map<String, Col> = conn.createStatement().use { st ->
        st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
            buildMap { while (rs.next()) put(rs.getString("name"), Col(rs.getString("type"), rs.getInt("notnull") == 1, rs.getInt("pk"), rs.getString("dflt_value"))) }
        }
    }

    private fun indexes(conn: Connection, table: String): Map<String, Pair<Boolean, List<String>>> =
        conn.createStatement().use { st ->
            val list = st.executeQuery("PRAGMA index_list(`$table`)").use { rs ->
                buildList { while (rs.next()) add(rs.getString("name") to (rs.getInt("unique") == 1)) }
            }.filter { it.first.startsWith("index_") }
            list.associate { (name, uniq) ->
                name to (uniq to conn.createStatement().use { s2 ->
                    s2.executeQuery("PRAGMA index_info(`$name`)").use { r -> buildList { while (r.next()) add(r.getString("name")) } }
                })
            }
        }

    private fun tables(conn: Connection) = conn.createStatement().use { st ->
        st.executeQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'").use { rs ->
            buildSet { while (rs.next()) add(rs.getString(1)) }
        }
    }

    @Test fun v1_to_v9_matches_fresh_room_schema() {
        v(9)
        val fresh = DriverManager.getConnection("jdbc:sqlite::memory:")
        fresh.createStatement().use { st -> Schema.FRESH_V9.forEach { st.execute(it) } }
        assertEquals(tables(fresh), tables(c))
        for (tb in tables(fresh)) {
            val want = cols(fresh, tb); val got = cols(c, tb)
            assertEquals("$tb 열 이름", want.keys, got.keys)
            for ((name, w) in want) {
                val g = got.getValue(name)
                assertEquals("$tb.$name 형", w.type, g.type)
                assertEquals("$tb.$name NOT NULL", w.notNull, g.notNull)
                assertEquals("$tb.$name 기본 키", w.pk, g.pk)
                if (w.dflt != null) assertEquals("$tb.$name 기본값", w.dflt, g.dflt)   // Room 규칙
            }
            assertEquals("$tb 인덱스", indexes(fresh, tb), indexes(c, tb))
        }
        fresh.close()
    }

    @Test fun every_start_version_reaches_v9() {
        for (start in 1..9) {
            c.close(); c = DriverManager.getConnection("jdbc:sqlite::memory:")
            v(start); if (start < 9) Schema.migrate(t, start)
            assertEquals("v$start", 16, cols(c, "PageEntity").size)
        }
    }

    @Test fun highlighter_strokes_move_to_lower_layer_in_v5() {   // 21
        v(4)
        t.exec("INSERT INTO PageEntity (id, date, background) VALUES ('p', '2026-12-07', 'PLAIN')")
        t.exec("INSERT INTO StrokeEntity (id, pageId, brushFamily, colorArgb, sizeMm, inputs, createdAt) VALUES ('h', 'p', 'highlighter', 0, 4.5, x'00', 1)")
        t.exec("INSERT INTO StrokeEntity (id, pageId, brushFamily, colorArgb, sizeMm, inputs, createdAt) VALUES ('f', 'p', 'pressurePen', 0, 0.5, x'00', 2)")
        Schema.migrate(t, 4)
        assertEquals(0, one("SELECT layer FROM StrokeEntity WHERE id='h'"))
        assertEquals(1, one("SELECT layer FROM StrokeEntity WHERE id='f'"))
    }

    @Test fun v5_to_v6_recovers_orphan_pages_and_keeps_existing() {   // 38′ · 41
        v(5)
        t.exec("INSERT INTO PageEntity (id, date, background, lastScale, lastOffsetX, lastOffsetY, widgetsSeeded, version) VALUES ('old', '2026-12-01', 'LINED', 2.5, 10, 20, 1, 7)")
        t.exec("INSERT INTO StrokeEntity (id, pageId, brushFamily, colorArgb, sizeMm, inputs, createdAt) VALUES ('s1', 'onlyStroke', 'marker', 0, 0.5, x'00', 1)")
        t.exec("INSERT INTO FreeItemEntity (id, pageId, kind, x, y, w, h) VALUES ('f1', 'onlyFree', 'TEXT', 1, 1, 1, 1)")
        t.exec("INSERT INTO StrokeEntity (id, pageId, brushFamily, colorArgb, sizeMm, inputs, createdAt) VALUES ('carry', '', 'marker', 0, 0.5, x'00', 1)")
        Schema.migrate(t, 5, 6)

        assertEquals(3L, (one("SELECT COUNT(*) FROM PageEntity WHERE diaryId='legacy'") as Number).toLong())
        assertEquals(0L, (one("SELECT COUNT(*) FROM PageEntity WHERE id=''") as Number).toLong())   // 이월 대기로는 속지 안 생김
        val rec = q("SELECT lastScale, widgetsSeeded, key FROM PageEntity WHERE id IN ('onlyStroke','onlyFree') ORDER BY id")
        assertEquals(2, rec.size)
        rec.forEach { assertEquals(1.0, (it[0] as Number).toDouble(), 0.0); assertEquals(1, it[1]) }
        assertEquals("LonlyFree", rec[0][2])
        val old = q("SELECT lastScale, lastOffsetX, lastOffsetY, version, background FROM PageEntity WHERE id='old'").single()
        assertEquals(listOf(2.5, 10.0, 20.0), old.take(3).map { (it as Number).toDouble() })
        assertEquals(7L, (old[3] as Number).toLong()); assertEquals("LINED", old[4])
        assertEquals("내 다이어리", one("SELECT name FROM DiaryEntity WHERE id='legacy'"))
        assertEquals("s1", one("SELECT id FROM StrokeEntity WHERE pageId='onlyStroke'"))   // 필기 그대로
    }

    @Test fun empty_v5_db_makes_no_legacy_diary() {
        v(5); Schema.migrate(t, 5, 6)
        assertEquals(0L, (one("SELECT COUNT(*) FROM DiaryEntity") as Number).toLong())
    }

    @Test fun v6_to_v7_widgets_open_with_empty_frame() {   // 60
        v(6)
        t.exec("INSERT INTO WidgetEntity (id, pageId, type, col, row, spanW, spanH) VALUES ('w', 'p', 'TODO', 0, 0, 2, 2)")
        Schema.migrate(t, 6, 7)
        val r = q("SELECT photo, cropX, cropY, cropZoom FROM WidgetEntity").single()
        assertEquals(null, r[0]); assertEquals(listOf(0.5, 0.5, 1.0), r.drop(1).map { (it as Number).toDouble() })
    }

    @Test fun v7_with_existing_angle_keeps_rotation() {   // 73′
        v(7)
        t.exec("ALTER TABLE FreeItemEntity ADD COLUMN angle REAL NOT NULL DEFAULT 0")
        t.exec("INSERT INTO FreeItemEntity (id, pageId, kind, x, y, w, h, angle) VALUES ('f', 'p', 'TEXT', 1, 1, 1, 1, 30)")
        Schema.migrate(t, 7)
        assertEquals(30.0, (one("SELECT angle FROM FreeItemEntity") as Number).toDouble(), 0.0)
        assertEquals(null, one("SELECT sticker FROM FreeItemEntity"))
    }

    @Test fun v8_to_v9_pages_look_the_same() {   // 82
        v(8)
        t.exec("INSERT INTO PageEntity (id, date, background, lastScale, lastOffsetX, lastOffsetY, version, diaryId, kind, key) VALUES ('d:W2026-12-07', '2026-12-07', 'GRID', 1.5, 3, 4, 9, 'd', 'WEEKLY', 'W2026-12-07')")
        Schema.migrate(t, 8)
        val r = q("SELECT art, title, anchorKey, sortKey, trashedAt, version, lastScale, background FROM PageEntity").single()
        assertEquals(listOf<Any?>(null, null, null), r.take(3))
        assertEquals(0.0, (r[3] as Number).toDouble(), 0.0); assertEquals(null, r[4])
        assertEquals(9L, (r[5] as Number).toLong()); assertEquals(1.5, (r[6] as Number).toDouble(), 0.0); assertEquals("GRID", r[7])
    }

    @Test fun change_seq_counts_every_table_write() {   // 51
        v(9)
        val before = (one("SELECT value FROM MetaEntity WHERE key='changeSeq'") as Number).toLong()
        t.exec("INSERT INTO WidgetEntity (id, pageId, type, col, row, spanW, spanH) VALUES ('w', 'p', 'TODO', 0, 0, 2, 2)")
        t.exec("UPDATE WidgetEntity SET col = 1 WHERE id = 'w'")      // 획 수는 그대로, 위젯만 옮김
        t.exec("INSERT INTO TemplateEntity (id, name, background, layoutJson, createdAt) VALUES ('t', 'x', 'PLAIN', '{}', 0)")
        assertEquals(before + 3, (one("SELECT value FROM MetaEntity WHERE key='changeSeq'") as Number).toLong())
    }

    @Test fun fresh_install_gets_triggers_too() {
        c.createStatement().use { st -> Schema.FRESH_V9.forEach { st.execute(it) } }
        Schema.afterFreshCreate(t)
        t.exec("INSERT INTO StickerEntity (ref, addedAt) VALUES ('b:star', 0)")
        assertEquals(1L, (one("SELECT value FROM MetaEntity WHERE key='changeSeq'") as Number).toLong())
        val n = (one("SELECT COUNT(*) FROM sqlite_master WHERE type='trigger'") as Number).toInt()
        assertEquals(Schema.TRACKED.size * 3, n)
    }

    @Test fun migrated_and_fresh_have_same_triggers() {
        v(9)
        val n = (one("SELECT COUNT(*) FROM sqlite_master WHERE type='trigger'") as Number).toInt()
        assertTrue(n == Schema.TRACKED.size * 3)
    }
}
