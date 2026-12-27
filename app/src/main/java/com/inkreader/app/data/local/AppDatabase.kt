package com.inkreader.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        BookmarkEntity::class,
        HighlightEntity::class,
        ShelfEntity::class,
        BookShelfCrossRef::class,
        WatchedFolderEntity::class,
        TextReplacementEntity::class,
        PageInkAnnotationEntity::class,
        BookTextFtsEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `page_ink_annotations` (
                        `bookId` TEXT NOT NULL,
                        `unitIndex` INTEGER NOT NULL,
                        `pageKey` TEXT NOT NULL,
                        `strokesPayload` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`, `unitIndex`, `pageKey`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_page_ink_annotations_bookId_unitIndex` ON `page_ink_annotations` (`bookId`, `unitIndex`)"
                )
                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS `book_text_fts` USING FTS4(
                        `bookId` TEXT NOT NULL,
                        `bookTitle` TEXT NOT NULL,
                        `unitIndex` INTEGER NOT NULL,
                        `unitTitle` TEXT NOT NULL,
                        `contentText` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "inkreader.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
