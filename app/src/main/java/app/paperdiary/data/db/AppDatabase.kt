package app.paperdiary.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.paperdiary.core.db.Schema
import app.paperdiary.core.db.SqlTarget

@Database(
    version = Schema.VERSION,
    entities = [
        StrokeEntity::class, PageEntity::class, WidgetEntity::class, FreeItemEntity::class,
        DiaryEntity::class, MetaEntity::class, StickerEntity::class, TemplateEntity::class,
        WishItemEntity::class, ChecklistItemEntity::class, HabitEntity::class, HabitCheckEntity::class,
        MoodEntity::class, ExpenseEntity::class,
    ],
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): DiaryDao
    abstract fun weekly(): WeeklyDao

    companion object {
        const val NAME = "diary.db"

        /** name에 절대 경로를 주면 그 파일을 열어요 (복원 검사용 임시 DB ⑪-5′ 1단계) */
        fun build(ctx: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder(ctx.applicationContext, AppDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) = Schema.afterFreshCreate(db.asTarget())
                })
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}

fun SupportSQLiteDatabase.asTarget(): SqlTarget = object : SqlTarget {
    override fun exec(sql: String) = execSQL(sql)
    override fun columns(table: String): Set<String> = query("PRAGMA table_info(`$table`)").use { c ->
        val i = c.getColumnIndex("name")
        buildSet { while (c.moveToNext()) add(c.getString(i)) }
    }
}

/** core Schema.steps 를 Room Migration 으로 (1→2 … 9→10) */
val MIGRATIONS: Array<Migration> = Schema.steps.keys.sorted().map { from ->
    object : Migration(from, from + 1) {
        override fun migrate(db: SupportSQLiteDatabase) = Schema.steps.getValue(from).forEach { it.apply(db.asTarget()) }
    }
}.toTypedArray()
