package com.notitia.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class NotitiaTypeConverters {
    @TypeConverter
    fun fromCategory(category: MessageCategory): String = category.name

    @TypeConverter
    fun toCategory(value: String): MessageCategory =
        runCatching { MessageCategory.valueOf(value) }.getOrDefault(MessageCategory.OTHER)
}

@Database(
    entities = [
        WatchedGroupEntity::class,
        MessageEntity::class,
        TodoItemEntity::class,
        TimetableSlotEntity::class,
        ClassCancellationEntity::class,
        HolidayOverrideEntity::class,
        DateSlotOverrideEntity::class,
        BringReminderEntity::class
    ],
    version = 14,
    exportSchema = true
)
@TypeConverters(NotitiaTypeConverters::class)
abstract class NotitiaDatabase : RoomDatabase() {
    abstract fun watchedGroupDao(): WatchedGroupDao
    abstract fun messageDao(): MessageDao
    abstract fun todoDao(): TodoDao
    abstract fun timetableDao(): TimetableDao
    abstract fun classCancellationDao(): ClassCancellationDao
    abstract fun holidayOverrideDao(): HolidayOverrideDao
    abstract fun dateSlotOverrideDao(): DateSlotOverrideDao
    abstract fun bringReminderDao(): BringReminderDao

    companion object {
        @Volatile
        private var INSTANCE: NotitiaDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todo_items ADD COLUMN notes TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todo_items ADD COLUMN emergencyNotified INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todo_items ADD COLUMN customLeadHours INTEGER")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `holiday_overrides` (`dateIso` TEXT NOT NULL, `sourceMessageId` INTEGER, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`dateIso`))"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE holiday_overrides ADD COLUMN isHoliday INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE holiday_overrides ADD COLUMN title TEXT")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE holiday_overrides ADD COLUMN timetableTemplateDayKey TEXT")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `date_slot_overrides` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`dateIso` TEXT NOT NULL, " +
                        "`periodNumber` INTEGER NOT NULL, " +
                        "`subjectCode` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`room` TEXT NOT NULL, " +
                        "`colorHex` TEXT NOT NULL, " +
                        "`isLabOverride` INTEGER, " +
                        "`sourceMessageId` INTEGER, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_date_slot_overrides_dateIso` ON `date_slot_overrides` (`dateIso`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_date_slot_overrides_sourceMessageId` ON `date_slot_overrides` (`sourceMessageId`)")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE class_cancellations ADD COLUMN createdAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE date_slot_overrides ADD COLUMN isMoved INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todo_items ADD COLUMN customLeadHoursExact REAL")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN batchId TEXT NOT NULL DEFAULT 'B'")
                db.execSQL("DROP INDEX IF EXISTS `index_messages_dedupHash`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_messages_batchId_dedupHash` ON `messages` (`batchId`, `dedupHash`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_batchId` ON `messages` (`batchId`)")

                db.execSQL("ALTER TABLE todo_items ADD COLUMN batchId TEXT NOT NULL DEFAULT 'B'")
                db.execSQL("ALTER TABLE timetable_slots ADD COLUMN batchId TEXT NOT NULL DEFAULT 'B'")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_timetable_slots_batchId` ON `timetable_slots` (`batchId`)")

                db.execSQL("ALTER TABLE class_cancellations ADD COLUMN batchId TEXT NOT NULL DEFAULT 'B'")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_class_cancellations_batchId` ON `class_cancellations` (`batchId`)")

                db.execSQL("ALTER TABLE date_slot_overrides ADD COLUMN batchId TEXT NOT NULL DEFAULT 'B'")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_date_slot_overrides_batchId` ON `date_slot_overrides` (`batchId`)")

                db.execSQL("DROP TABLE IF EXISTS `holiday_overrides_new`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `holiday_overrides_new` (" +
                        "`dateIso` TEXT NOT NULL, " +
                        "`isHoliday` INTEGER NOT NULL DEFAULT 0, " +
                        "`title` TEXT, " +
                        "`timetableTemplateDayKey` TEXT, " +
                        "`sourceMessageId` INTEGER, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`batchId` TEXT NOT NULL DEFAULT 'B', " +
                        "PRIMARY KEY(`batchId`, `dateIso`))"
                )
                db.execSQL(
                    "INSERT INTO `holiday_overrides_new` (`dateIso`, `isHoliday`, `title`, `timetableTemplateDayKey`, `sourceMessageId`, `createdAt`, `batchId`) " +
                        "SELECT `dateIso`, `isHoliday`, `title`, `timetableTemplateDayKey`, `sourceMessageId`, `createdAt`, 'B' FROM `holiday_overrides`"
                )
                db.execSQL("DROP TABLE `holiday_overrides`")
                db.execSQL("ALTER TABLE `holiday_overrides_new` RENAME TO `holiday_overrides`")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todo_items ADD COLUMN expiresAtMillis INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `bring_reminders` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`dateIso` TEXT NOT NULL, " +
                        "`itemText` TEXT NOT NULL, " +
                        "`subjectName` TEXT, " +
                        "`sourceMessageId` INTEGER, " +
                        "`batchId` TEXT NOT NULL DEFAULT 'B', " +
                        "`isNotified` INTEGER NOT NULL DEFAULT 0, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bring_reminders_batchId_dateIso` ON `bring_reminders` (`batchId`, `dateIso`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bring_reminders_sourceMessageId` ON `bring_reminders` (`sourceMessageId`)")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todo_items ADD COLUMN isImportantToUser INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todo_items ADD COLUMN completedAtMillis INTEGER")
            }
        }

        fun getInstance(context: Context): NotitiaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NotitiaDatabase::class.java,
                    "notitia.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14
                    )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
