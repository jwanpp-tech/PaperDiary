package app.paperdiary.core.db

/**
 * DB 이전(마이그레이션) SQL을 한곳에 모았어요.
 * - 앱: Room `Migration`이 이 단계를 그대로 실행해요 (app/.../db/Migrations.kt)
 * - 테스트: core 테스트가 진짜 SQLite에서 v1 → v9를 돌려 검사해요 (MigrationTest)
 *
 * 원칙 (#241·#243·#266): 기존 표는 새로 만들지 않고 **열만 더해요**. 필기·뷰포트·버전은 건드리지 않아요.
 */
interface SqlTarget {
    fun exec(sql: String)
    fun columns(table: String): Set<String>
}

sealed interface Op {
    fun apply(t: SqlTarget)

    data class Sql(val sql: String) : Op {
        override fun apply(t: SqlTarget) = t.exec(sql)
    }

    /** #266 hasColumn: 실제 스키마에 이미 있으면 건드리지 않아요 → 기존 값 보존 */
    data class AddColumnIfMissing(val table: String, val column: String, val decl: String) : Op {
        override fun apply(t: SqlTarget) {
            if (column !in t.columns(table)) t.exec("ALTER TABLE `$table` ADD COLUMN `$column` $decl")
        }
    }
}

/** 종이 배경. DB에는 이름으로 저장돼요 → 값은 더하기만 해요 */
enum class PaperBg { PLAIN, LINED, GRID, DOT }

object Schema {
    const val VERSION = 9
    const val META_SEQ = "changeSeq"

    /** v1 처음 모양 (① 종이 + 손글씨) */
    val V1: List<String> = listOf(
        """CREATE TABLE IF NOT EXISTS `StrokeEntity` (`id` TEXT NOT NULL, `pageId` TEXT NOT NULL,
            `brushFamily` TEXT NOT NULL, `colorArgb` INTEGER NOT NULL, `sizeMm` REAL NOT NULL,
            `inputs` BLOB NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))""",
        "CREATE INDEX IF NOT EXISTS `index_StrokeEntity_pageId` ON `StrokeEntity` (`pageId`)",
        """CREATE TABLE IF NOT EXISTS `PageEntity` (`id` TEXT NOT NULL, `date` TEXT,
            `background` TEXT NOT NULL, PRIMARY KEY(`id`))""",
    )

    /** 바뀐 내용이 있는지 알려 주는 번호(⑪-3′)를 올리는 트리거 */
    fun changeSeqTriggers(table: String): List<Op> = listOf("INSERT", "UPDATE", "DELETE").map { ev ->
        Op.Sql(
            "CREATE TRIGGER IF NOT EXISTS `seq_${table}_${ev.lowercase()}` AFTER $ev ON `$table` " +
                "BEGIN UPDATE `MetaEntity` SET `value` = `value` + 1 WHERE `key` = '$META_SEQ'; END"
        )
    }

    private val META = listOf(
        Op.Sql("CREATE TABLE IF NOT EXISTS `MetaEntity` (`key` TEXT NOT NULL, `value` INTEGER NOT NULL, PRIMARY KEY(`key`))"),
        Op.Sql("INSERT OR IGNORE INTO `MetaEntity` (`key`, `value`) VALUES ('$META_SEQ', 0)"),
    )

    val TRACKED = listOf(
        "StrokeEntity", "PageEntity", "WidgetEntity", "FreeItemEntity", "DiaryEntity",
        "StickerEntity", "TemplateEntity",
    )

    /** from → from+1 */
    val steps: Map<Int, List<Op>> = mapOf(
        // ② 위젯 + 위젯에 붙은 글씨(ownerId)
        1 to listOf(
            Op.Sql("ALTER TABLE `StrokeEntity` ADD COLUMN `ownerId` TEXT"),
            Op.Sql(
                """CREATE TABLE IF NOT EXISTS `WidgetEntity` (`id` TEXT NOT NULL, `pageId` TEXT NOT NULL,
                `type` TEXT NOT NULL, `col` INTEGER NOT NULL, `row` INTEGER NOT NULL, `spanW` INTEGER NOT NULL,
                `spanH` INTEGER NOT NULL, `payload` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`id`))"""
            ),
            Op.Sql("CREATE INDEX IF NOT EXISTS `index_WidgetEntity_pageId` ON `WidgetEntity` (`pageId`)"),
        ),
        // ③ 요소 배치: 위젯 기울기·겹침 순서·잠금 + 자유 요소
        2 to listOf(
            Op.Sql("ALTER TABLE `WidgetEntity` ADD COLUMN `angle` REAL NOT NULL DEFAULT 0"),
            Op.Sql("ALTER TABLE `WidgetEntity` ADD COLUMN `z` INTEGER NOT NULL DEFAULT 0"),
            Op.Sql("ALTER TABLE `WidgetEntity` ADD COLUMN `locked` INTEGER NOT NULL DEFAULT 0"),
            Op.Sql(
                """CREATE TABLE IF NOT EXISTS `FreeItemEntity` (`id` TEXT NOT NULL, `pageId` TEXT NOT NULL,
                `kind` TEXT NOT NULL, `text` TEXT, `x` REAL NOT NULL, `y` REAL NOT NULL, `w` REAL NOT NULL,
                `h` REAL NOT NULL, `z` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))"""
            ),
            Op.Sql("CREATE INDEX IF NOT EXISTS `index_FreeItemEntity_pageId` ON `FreeItemEntity` (`pageId`)"),
        ),
        // ⑤ 속지 확대 상태 + 기본 위젯 한 번만 깔기
        3 to listOf(
            Op.Sql("ALTER TABLE `PageEntity` ADD COLUMN `lastScale` REAL NOT NULL DEFAULT 1"),
            Op.Sql("ALTER TABLE `PageEntity` ADD COLUMN `lastOffsetX` REAL NOT NULL DEFAULT 0"),
            Op.Sql("ALTER TABLE `PageEntity` ADD COLUMN `lastOffsetY` REAL NOT NULL DEFAULT 0"),
            Op.Sql("ALTER TABLE `PageEntity` ADD COLUMN `widgetsSeeded` INTEGER NOT NULL DEFAULT 0"),
        ),
        // ⑨-2 형광펜 층 + 속지 버전
        4 to listOf(
            Op.Sql("ALTER TABLE `StrokeEntity` ADD COLUMN `layer` INTEGER NOT NULL DEFAULT 1"),
            Op.Sql("ALTER TABLE `PageEntity` ADD COLUMN `version` INTEGER NOT NULL DEFAULT 0"),
            Op.Sql("UPDATE `StrokeEntity` SET `layer` = 0 WHERE `brushFamily` = 'highlighter'"),
        ),
        // ④-2″ 다이어리·속지 (#241·#243 고친 판)
        5 to listOf(
            Op.Sql(
                """CREATE TABLE IF NOT EXISTS `DiaryEntity` (`id` TEXT NOT NULL, `name` TEXT NOT NULL,
                `cover` INTEGER NOT NULL, `startMonth` TEXT NOT NULL, `months` INTEGER NOT NULL,
                `kinds` TEXT NOT NULL DEFAULT 'MW', `shelfOrder` INTEGER NOT NULL DEFAULT 0, `lastPageKey` TEXT,
                `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"""
            ),
            Op.Sql("ALTER TABLE `PageEntity` ADD COLUMN `diaryId` TEXT NOT NULL DEFAULT ''"),
            Op.Sql("ALTER TABLE `PageEntity` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'DAILY'"),
            Op.Sql("ALTER TABLE `PageEntity` ADD COLUMN `key` TEXT NOT NULL DEFAULT ''"),
            // 획·위젯·자유 요소만 있고 속지 행이 없는 pageId 복구 (이월 대기 '' 제외, 값은 모두 직접 넣기 #243)
            Op.Sql(
                """INSERT OR IGNORE INTO `PageEntity`
                (`id`, `date`, `background`, `lastScale`, `lastOffsetX`, `lastOffsetY`, `widgetsSeeded`, `version`)
                SELECT p, NULL, '${PaperBg.entries.first().name}', 1.0, 0.0, 0.0, 1, 0 FROM (
                  SELECT `pageId` p FROM `StrokeEntity` UNION SELECT `pageId` FROM `WidgetEntity`
                  UNION SELECT `pageId` FROM `FreeItemEntity`) WHERE p <> ''"""
            ),
            Op.Sql("UPDATE `PageEntity` SET `diaryId` = 'legacy', `kind` = 'DAILY', `key` = 'L' || `id` WHERE `diaryId` = ''"),
            Op.Sql(
                """INSERT OR IGNORE INTO `DiaryEntity` (`id`, `name`, `cover`, `startMonth`, `months`, `createdAt`)
                SELECT 'legacy', '내 다이어리', 0, strftime('%Y-%m','now'), 12, 0
                WHERE EXISTS (SELECT 1 FROM `PageEntity` WHERE `diaryId` = 'legacy')"""
            ),
            // 열쇠를 다 채운 **뒤에** 인덱스
            Op.Sql("CREATE UNIQUE INDEX IF NOT EXISTS `index_PageEntity_diaryId_key` ON `PageEntity` (`diaryId`, `key`)"),
        ),
        // ⑫-1 사진·폴라로이드 + ⑪-3′ 변경 번호
        6 to listOf(
            Op.Sql("ALTER TABLE `WidgetEntity` ADD COLUMN `photo` TEXT"),
            Op.Sql("ALTER TABLE `WidgetEntity` ADD COLUMN `cropX` REAL NOT NULL DEFAULT 0.5"),
            Op.Sql("ALTER TABLE `WidgetEntity` ADD COLUMN `cropY` REAL NOT NULL DEFAULT 0.5"),
            Op.Sql("ALTER TABLE `WidgetEntity` ADD COLUMN `cropZoom` REAL NOT NULL DEFAULT 1"),
        ) + META + listOf("StrokeEntity", "PageEntity", "WidgetEntity", "FreeItemEntity", "DiaryEntity")
            .flatMap(::changeSeqTriggers),
        // ⑬-1′ 스티커 (이미 있는 열은 건드리지 않음 → 기존 회전값 보존)
        7 to listOf(
            Op.AddColumnIfMissing("FreeItemEntity", "sticker", "TEXT"),
            Op.AddColumnIfMissing("FreeItemEntity", "angle", "REAL NOT NULL DEFAULT 0"),
            Op.AddColumnIfMissing("FreeItemEntity", "flip", "INTEGER NOT NULL DEFAULT 0"),
            Op.Sql(
                """CREATE TABLE IF NOT EXISTS `StickerEntity` (`ref` TEXT NOT NULL, `addedAt` INTEGER NOT NULL,
                `lastUsed` INTEGER NOT NULL DEFAULT 0, `hidden` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`ref`))"""
            ),
        ) + changeSeqTriggers("StickerEntity"),
        // ⑭-2 속지 템플릿 · 자유 속지 · 휴지통
        8 to listOf(
            Op.AddColumnIfMissing("PageEntity", "art", "TEXT"),
            Op.AddColumnIfMissing("PageEntity", "title", "TEXT"),
            Op.AddColumnIfMissing("PageEntity", "anchorKey", "TEXT"),
            Op.AddColumnIfMissing("PageEntity", "sortKey", "REAL NOT NULL DEFAULT 0"),
            Op.AddColumnIfMissing("PageEntity", "trashedAt", "INTEGER"),
            Op.Sql(
                """CREATE TABLE IF NOT EXISTS `TemplateEntity` (`id` TEXT NOT NULL, `name` TEXT NOT NULL,
                `background` TEXT NOT NULL, `art` TEXT, `layoutJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL,
                `lastUsed` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))"""
            ),
        ) + changeSeqTriggers("TemplateEntity"),
    )

    fun migrate(t: SqlTarget, from: Int, to: Int = VERSION) {
        require(from in 1..to && to <= VERSION) { "이전 경로가 없어요: $from → $to" }
        for (v in from until to) steps.getValue(v).forEach { it.apply(t) }
    }

    /** 새로 설치했을 때 (Room이 표를 다 만든 뒤): 변경 번호 행과 트리거만 더해요 */
    fun afterFreshCreate(t: SqlTarget) {
        META.forEach { it.apply(t) }
        TRACKED.flatMap(::changeSeqTriggers).forEach { it.apply(t) }
    }

    /**
     * 새로 설치했을 때 Room이 엔티티로 만드는 v9 모양.
     * app의 엔티티(Entities.kt)를 바꾸면 여기도 같이 바꿔요 → MigrationTest가 둘을 비교해요.
     * (기기에서는 app/androidTest의 MigrationInstrumentedTest가 진짜 Room 스키마와 다시 비교해요)
     */
    val FRESH_V9: List<String> = listOf(
        """CREATE TABLE `StrokeEntity` (`id` TEXT NOT NULL, `pageId` TEXT NOT NULL, `ownerId` TEXT,
            `brushFamily` TEXT NOT NULL, `colorArgb` INTEGER NOT NULL, `sizeMm` REAL NOT NULL,
            `layer` INTEGER NOT NULL DEFAULT 1, `inputs` BLOB NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))""",
        "CREATE INDEX `index_StrokeEntity_pageId` ON `StrokeEntity` (`pageId`)",
        """CREATE TABLE `PageEntity` (`id` TEXT NOT NULL, `date` TEXT, `background` TEXT NOT NULL,
            `lastScale` REAL NOT NULL, `lastOffsetX` REAL NOT NULL, `lastOffsetY` REAL NOT NULL,
            `widgetsSeeded` INTEGER NOT NULL DEFAULT 0, `version` INTEGER NOT NULL DEFAULT 0,
            `diaryId` TEXT NOT NULL DEFAULT '', `kind` TEXT NOT NULL DEFAULT 'DAILY', `key` TEXT NOT NULL DEFAULT '',
            `art` TEXT, `title` TEXT, `anchorKey` TEXT, `sortKey` REAL NOT NULL DEFAULT 0, `trashedAt` INTEGER,
            PRIMARY KEY(`id`))""",
        "CREATE UNIQUE INDEX `index_PageEntity_diaryId_key` ON `PageEntity` (`diaryId`, `key`)",
        """CREATE TABLE `WidgetEntity` (`id` TEXT NOT NULL, `pageId` TEXT NOT NULL, `type` TEXT NOT NULL,
            `col` INTEGER NOT NULL, `row` INTEGER NOT NULL, `spanW` INTEGER NOT NULL, `spanH` INTEGER NOT NULL,
            `angle` REAL NOT NULL DEFAULT 0, `z` INTEGER NOT NULL DEFAULT 0, `locked` INTEGER NOT NULL DEFAULT 0,
            `payload` TEXT NOT NULL DEFAULT '', `photo` TEXT, `cropX` REAL NOT NULL DEFAULT 0.5,
            `cropY` REAL NOT NULL DEFAULT 0.5, `cropZoom` REAL NOT NULL DEFAULT 1, PRIMARY KEY(`id`))""",
        "CREATE INDEX `index_WidgetEntity_pageId` ON `WidgetEntity` (`pageId`)",
        """CREATE TABLE `FreeItemEntity` (`id` TEXT NOT NULL, `pageId` TEXT NOT NULL, `kind` TEXT NOT NULL,
            `text` TEXT, `sticker` TEXT, `x` REAL NOT NULL, `y` REAL NOT NULL, `w` REAL NOT NULL, `h` REAL NOT NULL,
            `z` INTEGER NOT NULL DEFAULT 0, `angle` REAL NOT NULL DEFAULT 0, `flip` INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY(`id`))""",
        "CREATE INDEX `index_FreeItemEntity_pageId` ON `FreeItemEntity` (`pageId`)",
        """CREATE TABLE `DiaryEntity` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `cover` INTEGER NOT NULL,
            `startMonth` TEXT NOT NULL, `months` INTEGER NOT NULL, `kinds` TEXT NOT NULL DEFAULT 'MW',
            `shelfOrder` INTEGER NOT NULL DEFAULT 0, `lastPageKey` TEXT, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))""",
        "CREATE TABLE `MetaEntity` (`key` TEXT NOT NULL, `value` INTEGER NOT NULL, PRIMARY KEY(`key`))",
        """CREATE TABLE `StickerEntity` (`ref` TEXT NOT NULL, `addedAt` INTEGER NOT NULL,
            `lastUsed` INTEGER NOT NULL DEFAULT 0, `hidden` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`ref`))""",
        """CREATE TABLE `TemplateEntity` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `background` TEXT NOT NULL,
            `art` TEXT, `layoutJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL,
            `lastUsed` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))""",
    )
}
