package com.inkreader.app.domain.model

enum class BookFormat(val extension: String, val displayLabel: String) {
    EPUB("epub", "EPUB"),
    PDF("pdf", "PDF"),
    AZW3("azw3", "AZW3");

    companion object {
        fun fromExtension(ext: String): BookFormat? =
            entries.firstOrNull { it.extension.equals(ext.trimStart('.'), ignoreCase = true) }
    }
}

enum class ReadingStatus(val label: String) {
    READING("Đang đọc"),
    WANT_TO_READ("Muốn đọc"),
    COMPLETED("Đã xong");

    companion object {
        fun fromName(name: String?): ReadingStatus =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: WANT_TO_READ
    }
}

enum class LibrarySortOption(val label: String) {
    RECENT("Gần đây"),
    TITLE("Tên A–Z"),
    AUTHOR("Tác giả"),
    PROGRESS("Tiến độ"),
    SIZE("Dung lượng")
}

enum class LibraryFilter {
    ALL,
    READING,
    WANT_TO_READ,
    COMPLETED,
    FAVORITE,
    ON_DRIVE
}

enum class HighlightColor(val label: String, val hex: String, val einkBadge: String) {
    YELLOW("Gạch đậm", "#E5E5E5", "■"),
    GREEN("Khung viền", "#DCDCDC", "□"),
    BLUE("Gạch nét đôi", "#D0D0D0", "═"),
    PINK("Đánh dấu sao", "#C8C8C8", "★");

    companion object {
        fun fromName(name: String): HighlightColor =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: YELLOW
    }
}

data class Book(
    val id: String,
    val title: String,
    val author: String,
    val format: BookFormat,
    val localPath: String,
    val coverPath: String?,
    val extractedDir: String?,
    val totalUnits: Int,
    val currentUnitIndex: Int,
    val progressInUnit: Float,
    val overallProgress: Float,
    val addedAt: Long,
    val lastReadAt: Long?,
    val readingStatus: ReadingStatus = ReadingStatus.WANT_TO_READ,
    val isFavorite: Boolean = false,
    val deletedAt: Long? = null,
    val readingTimeMs: Long = 0L,
    val sourceFingerprint: String? = null,
    val driveFileId: String? = null,
    val driveSourceUrl: String? = null,
    val fileSizeBytes: Long = 0L,
    val isDownloadedLocal: Boolean = true,
    val shelfIds: Set<String> = emptySet()
)

data class Shelf(
    val id: String,
    val name: String,
    val createdAt: Long
)

data class WatchedFolder(
    val uriString: String,
    val displayName: String,
    val lastScannedAt: Long?
)

data class TextReplacement(
    val id: Long = 0,
    val sourcePattern: String,
    val replacementText: String,
    val caseSensitive: Boolean = false,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

data class ReadingStats(
    val totalBooks: Int,
    val readingCount: Int,
    val wantToReadCount: Int,
    val completedCount: Int,
    val favoriteCount: Int,
    val trashCount: Int,
    val totalReadingTimeMs: Long,
    val totalHighlights: Int,
    val totalBookmarks: Int,
    val localStorageBytes: Long
)

data class BackupOptions(
    val includePreferences: Boolean = true,
    val includeReplacements: Boolean = true,
    val includeTrash: Boolean = false
)

data class TocItem(
    val title: String,
    val unitIndex: Int,
    val href: String? = null
)

data class Bookmark(
    val id: Long = 0,
    val bookId: String,
    val unitIndex: Int,
    val progressInUnit: Float,
    val label: String,
    val createdAt: Long
)

data class Highlight(
    val id: Long = 0,
    val bookId: String,
    val unitIndex: Int,
    val progressInUnit: Float,
    val selectedText: String,
    val note: String,
    val color: HighlightColor,
    val createdAt: Long
)

data class SearchResult(
    val unitIndex: Int,
    val chapterTitle: String,
    val snippet: String,
    val progressInUnit: Float
)

data class ReflowableChapter(
    val index: Int,
    val title: String,
    val href: String,
    val relativePath: String
)

sealed interface BookContent {
    data class Reflowable(
        val bookId: String,
        val baseDir: String,
        val chapters: List<ReflowableChapter>,
        val toc: List<TocItem>
    ) : BookContent

    data class Pdf(
        val bookId: String,
        val filePath: String,
        val pageCount: Int,
        val toc: List<TocItem>
    ) : BookContent
}
