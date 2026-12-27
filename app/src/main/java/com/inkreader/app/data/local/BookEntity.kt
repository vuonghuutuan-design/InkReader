package com.inkreader.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.inkreader.app.domain.model.Book
import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.domain.model.ReadingStatus

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String,
    val format: String,
    val localPath: String,
    val coverPath: String?,
    val extractedDir: String?,
    val totalUnits: Int,
    val currentUnitIndex: Int,
    val progressInUnit: Float,
    val overallProgress: Float,
    val addedAt: Long,
    val lastReadAt: Long?,
    val readingStatus: String = ReadingStatus.WANT_TO_READ.name,
    val isFavorite: Boolean = false,
    val deletedAt: Long? = null,
    val readingTimeMs: Long = 0L,
    val sourceFingerprint: String? = null,
    val driveFileId: String? = null,
    val driveSourceUrl: String? = null,
    val fileSizeBytes: Long = 0L,
    val isDownloadedLocal: Boolean = true
) {
    fun toDomain(shelfIds: Set<String> = emptySet()): Book = Book(
        id = id,
        title = title,
        author = author,
        format = BookFormat.fromExtension(format) ?: BookFormat.EPUB,
        localPath = localPath,
        coverPath = coverPath,
        extractedDir = extractedDir,
        totalUnits = totalUnits,
        currentUnitIndex = currentUnitIndex,
        progressInUnit = progressInUnit,
        overallProgress = overallProgress,
        addedAt = addedAt,
        lastReadAt = lastReadAt,
        readingStatus = ReadingStatus.fromName(readingStatus),
        isFavorite = isFavorite,
        deletedAt = deletedAt,
        readingTimeMs = readingTimeMs,
        sourceFingerprint = sourceFingerprint,
        driveFileId = driveFileId,
        driveSourceUrl = driveSourceUrl,
        fileSizeBytes = fileSizeBytes,
        isDownloadedLocal = isDownloadedLocal,
        shelfIds = shelfIds
    )
}
