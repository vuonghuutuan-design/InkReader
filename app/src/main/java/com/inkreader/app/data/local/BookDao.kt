package com.inkreader.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books WHERE deletedAt IS NULL ORDER BY COALESCE(lastReadAt, addedAt) DESC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrashBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books")
    suspend fun getAllBooksIncludingTrash(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :id LIMIT 1")
    suspend fun getBookById(id: String): BookEntity?

    @Query("SELECT * FROM books WHERE driveFileId = :driveFileId LIMIT 1")
    suspend fun getBookByDriveFileId(driveFileId: String): BookEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM books WHERE sourceFingerprint = :fingerprint)")
    suspend fun existsByFingerprint(fingerprint: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: BookEntity)

    @Query(
        """
        UPDATE books
        SET currentUnitIndex = :unitIndex,
            progressInUnit = :progressInUnit,
            overallProgress = :overallProgress,
            lastReadAt = :lastReadAt,
            readingStatus = CASE
                WHEN :overallProgress >= 0.99 THEN 'COMPLETED'
                WHEN readingStatus = 'WANT_TO_READ' AND :overallProgress > 0.0 THEN 'READING'
                ELSE readingStatus
            END
        WHERE id = :bookId
        """
    )
    suspend fun updateProgress(
        bookId: String,
        unitIndex: Int,
        progressInUnit: Float,
        overallProgress: Float,
        lastReadAt: Long
    )

    @Query("UPDATE books SET title = :title, author = :author WHERE id = :bookId")
    suspend fun renameBook(bookId: String, title: String, author: String)

    @Query("UPDATE books SET readingStatus = :status WHERE id = :bookId")
    suspend fun updateReadingStatus(bookId: String, status: String)

    @Query("UPDATE books SET isFavorite = :favorite WHERE id = :bookId")
    suspend fun updateFavorite(bookId: String, favorite: Boolean)

    @Query("UPDATE books SET deletedAt = :deletedAt WHERE id = :bookId")
    suspend fun setDeletedAt(bookId: String, deletedAt: Long?)

    @Query("UPDATE books SET isDownloadedLocal = :downloaded, localPath = :localPath, extractedDir = :extractedDir, fileSizeBytes = :fileSizeBytes WHERE id = :bookId")
    suspend fun updateLocalStorageState(
        bookId: String,
        downloaded: Boolean,
        localPath: String,
        extractedDir: String?,
        fileSizeBytes: Long
    )

    @Query("UPDATE books SET readingTimeMs = readingTimeMs + :deltaMs WHERE id = :bookId")
    suspend fun addReadingTime(bookId: String, deltaMs: Long)

    @Query("UPDATE books SET readingTimeMs = CASE WHEN :readingTimeMs > readingTimeMs THEN :readingTimeMs ELSE readingTimeMs END WHERE id = :bookId")
    suspend fun restoreReadingTimeIfGreater(bookId: String, readingTimeMs: Long)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteBookById(bookId: String)

    @Query("DELETE FROM books WHERE deletedAt IS NOT NULL")
    suspend fun deleteAllTrashBooks()

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY unitIndex ASC, progressInUnit ASC")
    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAllBookmarks(): List<BookmarkEntity>

    @Query("SELECT COUNT(*) FROM bookmarks")
    fun observeBookmarkCount(): Flow<Int>

    @Insert
    suspend fun insertBookmark(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteBookmarkById(bookmarkId: Long)

    @Query("SELECT * FROM highlights WHERE bookId = :bookId ORDER BY unitIndex ASC, progressInUnit ASC, createdAt DESC")
    fun observeHighlights(bookId: String): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights")
    suspend fun getAllHighlights(): List<HighlightEntity>

    @Query("SELECT COUNT(*) FROM highlights")
    fun observeHighlightCount(): Flow<Int>

    @Insert
    suspend fun insertHighlight(highlight: HighlightEntity): Long

    @Query("UPDATE highlights SET note = :note, colorName = :colorName WHERE id = :highlightId")
    suspend fun updateHighlight(highlightId: Long, note: String, colorName: String)

    @Query("DELETE FROM highlights WHERE id = :highlightId")
    suspend fun deleteHighlightById(highlightId: Long)

    @Query("SELECT * FROM shelves ORDER BY name COLLATE NOCASE ASC")
    fun observeShelves(): Flow<List<ShelfEntity>>

    @Query("SELECT * FROM shelves")
    suspend fun getAllShelves(): List<ShelfEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShelf(shelf: ShelfEntity)

    @Query("UPDATE shelves SET name = :name WHERE id = :shelfId")
    suspend fun renameShelf(shelfId: String, name: String)

    @Query("DELETE FROM shelves WHERE id = :shelfId")
    suspend fun deleteShelfById(shelfId: String)

    @Query("SELECT * FROM book_shelf_cross_ref")
    fun observeBookShelfCrossRefs(): Flow<List<BookShelfCrossRef>>

    @Query("SELECT * FROM book_shelf_cross_ref")
    suspend fun getAllBookShelfCrossRefs(): List<BookShelfCrossRef>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBookShelfCrossRef(ref: BookShelfCrossRef)

    @Query("DELETE FROM book_shelf_cross_ref WHERE bookId = :bookId AND shelfId = :shelfId")
    suspend fun deleteBookShelfCrossRef(bookId: String, shelfId: String)

    @Query("DELETE FROM book_shelf_cross_ref WHERE bookId = :bookId")
    suspend fun clearBookShelves(bookId: String)

    @Query("SELECT * FROM watched_folders ORDER BY displayName COLLATE NOCASE ASC")
    fun observeWatchedFolders(): Flow<List<WatchedFolderEntity>>

    @Query("SELECT * FROM watched_folders")
    suspend fun getAllWatchedFolders(): List<WatchedFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchedFolder(folder: WatchedFolderEntity)

    @Query("UPDATE watched_folders SET lastScannedAt = :timestamp WHERE uriString = :uriString")
    suspend fun updateFolderScannedAt(uriString: String, timestamp: Long)

    @Query("DELETE FROM watched_folders WHERE uriString = :uriString")
    suspend fun deleteWatchedFolder(uriString: String)

    @Query("SELECT * FROM text_replacements ORDER BY createdAt DESC")
    fun observeTextReplacements(): Flow<List<TextReplacementEntity>>

    @Query("SELECT * FROM text_replacements")
    suspend fun getAllTextReplacements(): List<TextReplacementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTextReplacement(rule: TextReplacementEntity): Long

    @Query("UPDATE text_replacements SET enabled = :enabled WHERE id = :id")
    suspend fun setReplacementEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM text_replacements WHERE id = :id")
    suspend fun deleteTextReplacementById(id: Long)

    // --- EMR Stylus Page Ink Annotations ---

    @Query("SELECT * FROM page_ink_annotations WHERE bookId = :bookId AND unitIndex = :unitIndex AND pageKey = :pageKey LIMIT 1")
    fun observePageInk(bookId: String, unitIndex: Int, pageKey: String): Flow<PageInkAnnotationEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPageInk(annotation: PageInkAnnotationEntity)

    @Query("DELETE FROM page_ink_annotations WHERE bookId = :bookId AND unitIndex = :unitIndex AND pageKey = :pageKey")
    suspend fun deletePageInk(bookId: String, unitIndex: Int, pageKey: String)

    @Query("DELETE FROM page_ink_annotations WHERE bookId = :bookId")
    suspend fun clearBookInk(bookId: String)

    // --- SQLite FTS4 Offline Full-Text Search ---

    @Insert
    suspend fun insertFtsEntries(entries: List<BookTextFtsEntity>)

    @Query("DELETE FROM book_text_fts WHERE bookId = :bookId")
    suspend fun deleteBookFts(bookId: String)

    @Query("SELECT COUNT(*) FROM book_text_fts WHERE bookId = :bookId")
    suspend fun countBookFts(bookId: String): Int

    @Query(
        """
        SELECT bookId, bookTitle, unitIndex, unitTitle, contentText
        FROM book_text_fts
        WHERE bookId = :bookId AND book_text_fts MATCH :matchQuery
        ORDER BY unitIndex ASC
        LIMIT :limit
        """
    )
    suspend fun searchBookFts(bookId: String, matchQuery: String, limit: Int = 80): List<BookTextFtsEntity>

    @Query(
        """
        SELECT bookId, bookTitle, unitIndex, unitTitle, contentText
        FROM book_text_fts
        WHERE book_text_fts MATCH :matchQuery
        LIMIT :limit
        """
    )
    suspend fun searchLibraryFts(matchQuery: String, limit: Int = 50): List<BookTextFtsEntity>
}
