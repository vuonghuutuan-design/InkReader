package com.inkreader.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import com.inkreader.app.domain.model.Shelf
import com.inkreader.app.domain.model.TextReplacement
import com.inkreader.app.domain.model.WatchedFolder

@Entity(tableName = "shelves")
data class ShelfEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long
) {
    fun toDomain(): Shelf = Shelf(id = id, name = name, createdAt = createdAt)
}

@Entity(
    tableName = "book_shelf_cross_ref",
    primaryKeys = ["bookId", "shelfId"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ShelfEntity::class,
            parentColumns = ["id"],
            childColumns = ["shelfId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId"), Index("shelfId")]
)
data class BookShelfCrossRef(
    val bookId: String,
    val shelfId: String
)

@Entity(tableName = "watched_folders")
data class WatchedFolderEntity(
    @PrimaryKey val uriString: String,
    val displayName: String,
    val lastScannedAt: Long?
) {
    fun toDomain(): WatchedFolder = WatchedFolder(
        uriString = uriString,
        displayName = displayName,
        lastScannedAt = lastScannedAt
    )
}

@Entity(tableName = "text_replacements")
data class TextReplacementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourcePattern: String,
    val replacementText: String,
    val caseSensitive: Boolean = false,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toDomain(): TextReplacement = TextReplacement(
        id = id,
        sourcePattern = sourcePattern,
        replacementText = replacementText,
        caseSensitive = caseSensitive,
        enabled = enabled,
        createdAt = createdAt
    )
}

/**
 * Persists EMR Stylus freehand pen & highlighter strokes per page on iFLYTEK AINOTE Air 2.
 */
@Entity(
    tableName = "page_ink_annotations",
    primaryKeys = ["bookId", "unitIndex", "pageKey"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["bookId", "unitIndex"])]
)
data class PageInkAnnotationEntity(
    val bookId: String,
    val unitIndex: Int,
    val pageKey: String,
    val strokesPayload: String,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * SQLite FTS4 virtual table indexing chapter text and book metadata for instant offline full-text search
 * on low-power E-Ink devices (compatible with all Android 11+ OEM SQLite builds).
 */
@Fts4
@Entity(tableName = "book_text_fts")
data class BookTextFtsEntity(
    val bookId: String,
    val bookTitle: String,
    val unitIndex: Int,
    val unitTitle: String,
    val contentText: String
)
