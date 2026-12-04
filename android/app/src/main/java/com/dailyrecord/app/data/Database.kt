package com.dailyrecord.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CountdownEntity::class, RecordEntity::class, TagEntity::class, CategoryEntity::class, PeriodEntity::class],
    version = 13,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun countdownDao(): CountdownDao
    abstract fun recordDao(): RecordDao
    abstract fun tagDao(): TagDao
    abstract fun categoryDao(): CategoryDao
    abstract fun periodDao(): PeriodDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE records ADD COLUMN method TEXT NOT NULL DEFAULT ''")
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE records ADD COLUMN time TEXT NOT NULL DEFAULT '00:00'")
            }
        }
        /** v3→v4：新增 categories 表（倒数日分类，含图标/颜色） */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS categories (
                    id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, icon TEXT NOT NULL,
                    color TEXT NOT NULL, builtin INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)""")
                val now = System.currentTimeMillis()
                listOf(
                    "生活|🏠|#4A9BE8", "工作|💼|#7C8FE8", "节日|🎉|#E5A23D", "纪念日|❤️|#4F6BED",
                ).forEachIndexed { i, s ->
                    val p = s.split("|")
                    db.execSQL("INSERT OR IGNORE INTO categories VALUES ('builtin-$i','${p[0]}','${p[1]}','${p[2]}',1,$now,$now)")
                }
            }
        }

        /** v4→v5：countdowns 增加 sortOrder 列（拖动排序），用现有顺序初始化 */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE countdowns ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                // 用原顺序（置顶优先、日期升序）填充 sortOrder
                val cursor = db.query("SELECT id FROM countdowns ORDER BY isPinned DESC, targetDate ASC")
                var i = 0
                cursor.use {
                    while (it.moveToNext()) {
                        val id = it.getString(it.getColumnIndex("id"))
                        db.execSQL("UPDATE countdowns SET sortOrder=$i WHERE id='$id'")
                        i++
                    }
                }
            }
        }

        /** v5→v6：countdowns 增加 includeStartDay 列（正数日是否含起始日），默认不含 */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE countdowns ADD COLUMN includeStartDay INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v6→v7：countdowns 增加农历字段，默认公历 */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE countdowns ADD COLUMN calendarType TEXT NOT NULL DEFAULT 'solar'")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN lunarYear INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN lunarMonth INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN lunarDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN lunarLeap INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v7→v8：倒数日通用重复规则 7 列；7 条 ALTER 全带 NOT NULL DEFAULT，2 条 UPDATE 只补新列 */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE countdowns ADD COLUMN originDate TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN repeatUnit TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN repeatInterval INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN endType TEXT NOT NULL DEFAULT 'FOREVER'")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN endCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN endDate TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE countdowns ADD COLUMN landing TEXT NOT NULL DEFAULT 'CLAMP'")
                // 回填首次发生日：以现有 targetDate 为可考最早锚点（农历旧值已被滚动，真实首次日历史未落库）
                db.execSQL("UPDATE countdowns SET originDate = targetDate")
                // 农历旧记录保持既有「年年重复」行为
                db.execSQL("UPDATE countdowns SET repeatUnit = 'YEAR', repeatInterval = 1 WHERE calendarType = 'lunar'")
            }
        }

        /** v8→v9：countdowns 增加展示类型列；旧数据统一回落单向倒数，保持既有观感 */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE countdowns ADD COLUMN displayType TEXT NOT NULL DEFAULT 'ONE_WAY_COUNTDOWN'")
            }
        }

        /**
         * v9→v10：精简无业务用途的列（倒计时 isPinned/createdAt/updatedAt、记录 updatedAt、
         * 分类 builtin/updatedAt、标签 updatedAt）。Room 不支持 DROP COLUMN，统一走
         * 「旧表改名 → 建新表 → 按列名拷贝 → 删旧表」；displayType 与各表 createdAt 保留。
         * INSERT 显式列名，不依赖旧表列顺序，兼容历史多次 ALTER 形成的列布局。
         */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // ---- countdowns ----
                db.execSQL("ALTER TABLE countdowns RENAME TO countdowns_old")
                db.execSQL("""CREATE TABLE countdowns (
                    id TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, targetDate TEXT NOT NULL,
                    category TEXT NOT NULL, tone TEXT NOT NULL, sortOrder INTEGER NOT NULL,
                    includeStartDay INTEGER NOT NULL, remindDays INTEGER NOT NULL,
                    calendarType TEXT NOT NULL DEFAULT 'solar', lunarYear INTEGER NOT NULL DEFAULT 0,
                    lunarMonth INTEGER NOT NULL DEFAULT 0, lunarDay INTEGER NOT NULL DEFAULT 0,
                    lunarLeap INTEGER NOT NULL DEFAULT 0, note TEXT NOT NULL,
                    repeatUnit TEXT NOT NULL DEFAULT 'NONE', repeatInterval INTEGER NOT NULL DEFAULT 1,
                    endType TEXT NOT NULL DEFAULT 'FOREVER', endCount INTEGER NOT NULL DEFAULT 0,
                    endDate TEXT NOT NULL DEFAULT '', landing TEXT NOT NULL DEFAULT 'CLAMP',
                    displayType TEXT NOT NULL DEFAULT 'ONE_WAY_COUNTDOWN')""")
                db.execSQL("""INSERT INTO countdowns (id,title,targetDate,category,tone,sortOrder,includeStartDay,remindDays,
                    calendarType,lunarYear,lunarMonth,lunarDay,lunarLeap,note,repeatUnit,repeatInterval,
                    endType,endCount,endDate,landing,displayType)
                    SELECT id,title,targetDate,category,tone,sortOrder,includeStartDay,remindDays,
                    calendarType,lunarYear,lunarMonth,lunarDay,lunarLeap,note,repeatUnit,repeatInterval,
                    endType,endCount,endDate,landing,displayType FROM countdowns_old""")
                db.execSQL("DROP TABLE countdowns_old")

                // ---- records：保留 createdAt（排序用），删 updatedAt ----
                db.execSQL("ALTER TABLE records RENAME TO records_old")
                db.execSQL("""CREATE TABLE records (
                    id TEXT PRIMARY KEY NOT NULL, date TEXT NOT NULL, time TEXT NOT NULL,
                    title TEXT NOT NULL, durationMin INTEGER NOT NULL, mood TEXT NOT NULL,
                    method TEXT NOT NULL DEFAULT '', tags TEXT NOT NULL, note TEXT NOT NULL,
                    createdAt INTEGER NOT NULL)""")
                db.execSQL("""INSERT INTO records (id,date,time,title,durationMin,mood,method,tags,note,createdAt)
                    SELECT id,date,time,title,durationMin,mood,method,tags,note,createdAt FROM records_old""")
                db.execSQL("DROP TABLE records_old")

                // ---- categories：保留 createdAt，删 builtin/updatedAt ----
                db.execSQL("ALTER TABLE categories RENAME TO categories_old")
                db.execSQL("""CREATE TABLE categories (
                    id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, icon TEXT NOT NULL,
                    color TEXT NOT NULL, createdAt INTEGER NOT NULL)""")
                db.execSQL("""INSERT INTO categories (id,name,icon,color,createdAt)
                    SELECT id,name,icon,color,createdAt FROM categories_old""")
                db.execSQL("DROP TABLE categories_old")

                // ---- tags：保留 createdAt，删 updatedAt ----
                db.execSQL("ALTER TABLE tags RENAME TO tags_old")
                db.execSQL("""CREATE TABLE tags (
                    id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, color TEXT NOT NULL,
                    createdAt INTEGER NOT NULL)""")
                db.execSQL("""INSERT INTO tags (id,name,color,createdAt)
                    SELECT id,name,color,createdAt FROM tags_old""")
                db.execSQL("DROP TABLE tags_old")
            }
        }

        /**
         * v10→v11：删除 countdowns.originDate（首次发生日与 targetDate 恒等，起点统一用 targetDate）。
         * 沿用「旧表改名 → 建新表 → 按列名 INSERT SELECT → 删旧表」；显式列名且不再选取 originDate，
         * 因此无论 v10 旧表是否仍带该列（旧版应用升级上来的库带、经新版 MIGRATION_9_10 建的不带）都兼容。
         */
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE countdowns RENAME TO countdowns_old")
                db.execSQL("""CREATE TABLE countdowns (
                    id TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, targetDate TEXT NOT NULL,
                    category TEXT NOT NULL, tone TEXT NOT NULL, sortOrder INTEGER NOT NULL,
                    includeStartDay INTEGER NOT NULL, remindDays INTEGER NOT NULL,
                    calendarType TEXT NOT NULL DEFAULT 'solar', lunarYear INTEGER NOT NULL DEFAULT 0,
                    lunarMonth INTEGER NOT NULL DEFAULT 0, lunarDay INTEGER NOT NULL DEFAULT 0,
                    lunarLeap INTEGER NOT NULL DEFAULT 0, note TEXT NOT NULL,
                    repeatUnit TEXT NOT NULL DEFAULT 'NONE', repeatInterval INTEGER NOT NULL DEFAULT 1,
                    endType TEXT NOT NULL DEFAULT 'FOREVER', endCount INTEGER NOT NULL DEFAULT 0,
                    endDate TEXT NOT NULL DEFAULT '', landing TEXT NOT NULL DEFAULT 'CLAMP',
                    displayType TEXT NOT NULL DEFAULT 'ONE_WAY_COUNTDOWN')""")
                db.execSQL("""INSERT INTO countdowns (id,title,targetDate,category,tone,sortOrder,includeStartDay,remindDays,
                    calendarType,lunarYear,lunarMonth,lunarDay,lunarLeap,note,repeatUnit,repeatInterval,
                    endType,endCount,endDate,landing,displayType)
                    SELECT id,title,targetDate,category,tone,sortOrder,includeStartDay,remindDays,
                    calendarType,lunarYear,lunarMonth,lunarDay,lunarLeap,note,repeatUnit,repeatInterval,
                    endType,endCount,endDate,landing,displayType FROM countdowns_old""")
                db.execSQL("DROP TABLE countdowns_old")
            }
        }

        /** v11→v12：新增 periods 表（月经记录），不动任何旧表，仅 CREATE。 */
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS periods (
                    id TEXT PRIMARY KEY NOT NULL, startDate TEXT NOT NULL, endDate TEXT NOT NULL,
                    flow TEXT NOT NULL, note TEXT NOT NULL, createdAt INTEGER NOT NULL)""")
            }
        }

        /** v12→v13：periods 增加 dailyFlows 列（逐日经量），旧记录默认空串。 */
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE periods ADD COLUMN dailyFlows TEXT NOT NULL DEFAULT ''")
            }
        }

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "daily-record.db",
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13).build().also { INSTANCE = it }
        }
    }
}
