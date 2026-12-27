package com.inkreader.app.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.inkreader.app.data.local.BookDao
import com.inkreader.app.data.local.BookEntity
import com.inkreader.app.data.local.BookShelfCrossRef
import com.inkreader.app.data.local.BookTextFtsEntity
import com.inkreader.app.data.local.BookmarkEntity
import com.inkreader.app.data.local.HighlightEntity
import com.inkreader.app.data.local.PageInkAnnotationEntity
import com.inkreader.app.data.local.ShelfEntity
import com.inkreader.app.data.local.TextReplacementEntity
import com.inkreader.app.data.local.WatchedFolderEntity
import com.inkreader.app.data.preferences.ReadingPreferencesStore
import com.inkreader.app.domain.model.BackupOptions
import com.inkreader.app.domain.model.Book
import com.inkreader.app.domain.model.BookContent
import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.domain.model.Bookmark
import com.inkreader.app.domain.model.EInkTheme
import com.inkreader.app.domain.model.Highlight
import com.inkreader.app.domain.model.HighlightColor
import com.inkreader.app.domain.model.PdfFitMode
import com.inkreader.app.domain.model.ReaderFontFamily
import com.inkreader.app.domain.model.ReadingMode
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.domain.model.ReadingStats
import com.inkreader.app.domain.model.ReadingStatus
import com.inkreader.app.domain.model.ReflowableChapter
import com.inkreader.app.domain.model.ScreenOrientationLock
import com.inkreader.app.domain.model.SearchResult
import com.inkreader.app.domain.model.Shelf
import com.inkreader.app.domain.model.TextAlignMode
import com.inkreader.app.domain.model.TextReplacement
import com.inkreader.app.domain.model.TocItem
import com.inkreader.app.domain.model.WatchedFolder
import com.inkreader.app.parser.BookParseException
import com.inkreader.app.parser.BookParser
import com.inkreader.app.parser.BookTextSearcher
import com.inkreader.app.parser.FormatDetector
import com.inkreader.app.parser.FtsQuerySanitizer
import com.inkreader.app.parser.ParsedBook
import com.inkreader.app.parser.azw3.Azw3Parser
import com.inkreader.app.parser.epub.ChapterBlock
import com.inkreader.app.parser.epub.ChapterBlockParser
import com.inkreader.app.parser.epub.EpubParser
import com.inkreader.app.parser.pdf.PdfBookParser
import com.inkreader.app.stylus.InkStroke
import com.inkreader.app.stylus.PageInkCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class BookRepository(
    private val context: Context,
    private val bookDao: BookDao,
    private val parsers: Map<BookFormat, BookParser> = mapOf(
        BookFormat.EPUB to EpubParser(),
        BookFormat.PDF to PdfBookParser(),
        BookFormat.AZW3 to Azw3Parser()
    )
) {
    private val booksRootDir: File
        get() = File(context.filesDir, "books").apply { mkdirs() }

    fun observeLibrary(): Flow<List<Book>> =
        combine(
            bookDao.observeAllBooks(),
            bookDao.observeBookShelfCrossRefs()
        ) { books, refs ->
            val shelfMap = refs.groupBy({ it.bookId }, { it.shelfId })
                .mapValues { it.value.toSet() }
            books.map { it.toDomain(shelfMap[it.id].orEmpty()) }
        }

    fun observeTrash(): Flow<List<Book>> =
        bookDao.observeTrashBooks().map { list -> list.map { it.toDomain() } }

    fun observeShelves(): Flow<List<Shelf>> =
        bookDao.observeShelves().map { list -> list.map { it.toDomain() } }

    fun observeWatchedFolders(): Flow<List<WatchedFolder>> =
        bookDao.observeWatchedFolders().map { list -> list.map { it.toDomain() } }

    fun observeTextReplacements(): Flow<List<TextReplacement>> =
        bookDao.observeTextReplacements().map { list -> list.map { it.toDomain() } }

    fun observeStats(): Flow<ReadingStats> =
        combine(
            bookDao.observeAllBooks(),
            bookDao.observeTrashBooks(),
            bookDao.observeHighlightCount(),
            bookDao.observeBookmarkCount()
        ) { active, trash, hlCount, bmCount ->
            ReadingStats(
                totalBooks = active.size,
                readingCount = active.count { ReadingStatus.fromName(it.readingStatus) == ReadingStatus.READING },
                wantToReadCount = active.count { ReadingStatus.fromName(it.readingStatus) == ReadingStatus.WANT_TO_READ },
                completedCount = active.count { ReadingStatus.fromName(it.readingStatus) == ReadingStatus.COMPLETED },
                favoriteCount = active.count { it.isFavorite },
                trashCount = trash.size,
                totalReadingTimeMs = active.sumOf { it.readingTimeMs } + trash.sumOf { it.readingTimeMs },
                totalHighlights = hlCount,
                totalBookmarks = bmCount,
                localStorageBytes = computeFolderSizeBytes(booksRootDir)
            )
        }

    suspend fun getBook(bookId: String): Book? = withContext(Dispatchers.IO) {
        bookDao.getBookById(bookId)?.toDomain()
    }

    suspend fun getBookByDriveFileId(driveFileId: String): Book? = withContext(Dispatchers.IO) {
        bookDao.getBookByDriveFileId(driveFileId)?.toDomain()
    }

    fun observeBookmarks(bookId: String): Flow<List<Bookmark>> =
        bookDao.observeBookmarks(bookId).map { list -> list.map { it.toDomain() } }

    suspend fun importBook(uri: Uri, skipIfDuplicate: Boolean = false): Result<Book> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (displayName, fileSize) = queryDisplayNameAndSize(uri)
                val safeName = displayName ?: "book_${System.currentTimeMillis()}"
                val fingerprint = if (fileSize >= 0L) "$safeName|$fileSize" else null

                if (skipIfDuplicate && fingerprint != null && bookDao.existsByFingerprint(fingerprint)) {
                    throw DuplicateBookException("Sách đã có trong thư viện: $safeName")
                }

                val bookId = UUID.randomUUID().toString()
                val bookDir = File(booksRootDir, bookId).apply { mkdirs() }
                val tempFile = File(bookDir, "source.tmp")

                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output)
                        }
                    } ?: throw BookParseException.CorruptedFile("Không thể đọc dữ liệu từ file đã chọn")

                    importTempFileIntoLibrary(
                        bookId = bookId,
                        bookDir = bookDir,
                        tempFile = tempFile,
                        safeName = safeName,
                        knownFingerprint = fingerprint,
                        driveFileId = null,
                        driveSourceUrl = null,
                        skipIfDuplicate = skipIfDuplicate
                    )
                } catch (e: Exception) {
                    bookDir.deleteRecursively()
                    throw e
                }
            }
        }

    /**
     * Imports (or reattaches) a book file downloaded from Google Drive into the library.
     * Preserves reading progress, highlights, and bookmarks if matching an existing [driveFileId].
     */
    suspend fun importBookFromDownloadedFile(
        downloadedFile: File,
        displayName: String,
        driveFileId: String?,
        driveSourceUrl: String?,
        skipIfDuplicate: Boolean = false
    ): Result<Book> = withContext(Dispatchers.IO) {
        runCatching {
            if (!downloadedFile.exists() || downloadedFile.length() == 0L) {
                throw BookParseException.CorruptedFile("Tệp tải về rỗng hoặc không tồn tại.")
            }

            val existingDriveBook = driveFileId?.let { bookDao.getBookByDriveFileId(it) }
            if (existingDriveBook != null && existingDriveBook.isDownloadedLocal && File(existingDriveBook.localPath).exists()) {
                if (skipIfDuplicate) {
                    return@runCatching existingDriveBook.toDomain()
                }
            }

            val bookId = existingDriveBook?.id ?: UUID.randomUUID().toString()
            val bookDir = File(booksRootDir, bookId).apply { mkdirs() }
            val tempFile = File(bookDir, "source.tmp")
            downloadedFile.copyTo(tempFile, overwrite = true)

            try {
                if (existingDriveBook != null) {
                    reattachParsedBook(existingDriveBook, bookDir, tempFile, displayName)
                } else {
                    importTempFileIntoLibrary(
                        bookId = bookId,
                        bookDir = bookDir,
                        tempFile = tempFile,
                        safeName = displayName,
                        knownFingerprint = "$displayName|${tempFile.length()}",
                        driveFileId = driveFileId,
                        driveSourceUrl = driveSourceUrl,
                        skipIfDuplicate = skipIfDuplicate
                    )
                }
            } catch (e: Exception) {
                if (existingDriveBook == null) {
                    bookDir.deleteRecursively()
                } else {
                    tempFile.delete()
                }
                throw e
            }
        }
    }

    private suspend fun reattachParsedBook(
        existing: BookEntity,
        bookDir: File,
        tempFile: File,
        displayName: String
    ): Book {
        val headerBytes = readHeaderBytes(tempFile)
        val format = FormatDetector.detect(displayName, headerBytes)
            ?: throw BookParseException.UnsupportedFormat("Định dạng chưa được hỗ trợ. Chỉ nhận EPUB, PDF và AZW3.")
        val sourceFile = File(bookDir, "book.${format.extension}")
        moveReplacing(tempFile, sourceFile)
        val extractedDir = File(bookDir, "content")
        val parser = parsers[format]
            ?: throw BookParseException.UnsupportedFormat("Thiếu parser cho ${format.displayLabel}")
        val parsed = parser.parse(sourceFile, extractedDir, existing.title.ifBlank { displayName.substringBeforeLast('.') })
        saveManifestCache(bookDir, parsed)

        val storageBytes = computeFolderSizeBytes(bookDir)
        bookDao.updateLocalStorageState(
            bookId = existing.id,
            downloaded = true,
            localPath = sourceFile.absolutePath,
            extractedDir = parsed.extractedDir,
            fileSizeBytes = storageBytes
        )
        bookDao.setDeletedAt(existing.id, null)
        return bookDao.getBookById(existing.id)?.toDomain() ?: existing.toDomain()
    }

    private suspend fun importTempFileIntoLibrary(
        bookId: String,
        bookDir: File,
        tempFile: File,
        safeName: String,
        knownFingerprint: String?,
        driveFileId: String?,
        driveSourceUrl: String?,
        skipIfDuplicate: Boolean
    ): Book {
        val actualFingerprint = knownFingerprint ?: "$safeName|${tempFile.length()}"
        if (skipIfDuplicate && bookDao.existsByFingerprint(actualFingerprint)) {
            throw DuplicateBookException("Sách đã có trong thư viện: $safeName")
        }

        val headerBytes = readHeaderBytes(tempFile)
        val format = FormatDetector.detect(safeName, headerBytes)
            ?: throw BookParseException.UnsupportedFormat(
                "Định dạng chưa được hỗ trợ. Chỉ nhận EPUB, PDF và AZW3."
            )

        val sourceFile = File(bookDir, "book.${format.extension}")
        moveReplacing(tempFile, sourceFile)

        val fallbackTitle = safeName.substringBeforeLast('.').ifBlank { "Sách chưa đặt tên" }
        val extractedDir = File(bookDir, "content")
        val parser = parsers[format]
            ?: throw BookParseException.UnsupportedFormat("Thiếu parser cho ${format.displayLabel}")

        val parsed = parser.parse(sourceFile, extractedDir, fallbackTitle)
        saveManifestCache(bookDir, parsed)

        val storageBytes = computeFolderSizeBytes(bookDir)
        val entity = BookEntity(
            id = bookId,
            title = parsed.title,
            author = parsed.author,
            format = parsed.format.extension,
            localPath = sourceFile.absolutePath,
            coverPath = parsed.coverPath,
            extractedDir = parsed.extractedDir,
            totalUnits = parsed.totalUnits,
            currentUnitIndex = 0,
            progressInUnit = 0f,
            overallProgress = 0f,
            addedAt = System.currentTimeMillis(),
            lastReadAt = null,
            readingStatus = ReadingStatus.WANT_TO_READ.name,
            isFavorite = false,
            deletedAt = null,
            readingTimeMs = 0L,
            sourceFingerprint = actualFingerprint,
            driveFileId = driveFileId,
            driveSourceUrl = driveSourceUrl,
            fileSizeBytes = storageBytes,
            isDownloadedLocal = true
        )
        bookDao.upsertBook(entity)
        return entity.toDomain()
    }

    /**
     * Frees device flash space on 32 GB E-Ink devices for Drive-backed books while keeping reading
     * progress, highlights, and bookmarks intact for 1-tap re-download later.
     */
    suspend fun freeLocalStorageForDriveBook(bookId: String): Long = withContext(Dispatchers.IO) {
        val book = bookDao.getBookById(bookId) ?: return@withContext 0L
        if (book.driveFileId.isNullOrBlank()) return@withContext 0L
        val bookDir = File(booksRootDir, bookId)
        val freed = computeFolderSizeBytes(bookDir)
        bookDir.deleteRecursively()
        bookDao.updateLocalStorageState(
            bookId = bookId,
            downloaded = false,
            localPath = "",
            extractedDir = null,
            fileSizeBytes = book.fileSizeBytes.coerceAtLeast(freed)
        )
        freed
    }

    suspend fun clearTempCaches(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        context.cacheDir.listFiles()?.forEach { file ->
            freed += computeFolderSizeBytes(file)
            file.deleteRecursively()
        }
        booksRootDir.listFiles()?.forEach { dir ->
            val tmp = File(dir, "source.tmp")
            if (tmp.exists()) {
                freed += tmp.length()
                tmp.delete()
            }
        }
        freed
    }

    suspend fun loadBookContent(book: Book): Result<BookContent> = withContext(Dispatchers.IO) {
        runCatching {
            if (!book.isDownloadedLocal || book.localPath.isBlank() || !File(book.localPath).exists()) {
                throw IllegalStateException("Sách chưa tải về bộ nhớ máy. Hãy bấm 'Tải lại từ Drive'.")
            }
            val bookDir = File(booksRootDir, book.id)
            val cachedManifest = loadManifestCache(bookDir)
            when (book.format) {
                BookFormat.PDF -> {
                    val toc = cachedManifest?.toc.orEmpty().ifEmpty {
                        (0 until book.totalUnits).map { TocItem("Trang ${it + 1}", it) }
                    }
                    BookContent.Pdf(
                        bookId = book.id,
                        filePath = book.localPath,
                        pageCount = book.totalUnits,
                        toc = toc
                    )
                }

                BookFormat.EPUB, BookFormat.AZW3 -> {
                    val contentDir = book.extractedDir ?: File(bookDir, "content").absolutePath
                    if (cachedManifest != null && cachedManifest.chapters.isNotEmpty()) {
                        BookContent.Reflowable(
                            bookId = book.id,
                            baseDir = contentDir,
                            chapters = cachedManifest.chapters,
                            toc = cachedManifest.toc
                        )
                    } else {
                        val parser = parsers[book.format]
                            ?: throw BookParseException.UnsupportedFormat("Thiếu parser cho ${book.format}")
                        val reparsed = parser.parse(File(book.localPath), File(contentDir), book.title)
                        saveManifestCache(bookDir, reparsed)
                        BookContent.Reflowable(
                            bookId = book.id,
                            baseDir = contentDir,
                            chapters = reparsed.chapters,
                            toc = reparsed.toc
                        )
                    }
                }
            }
        }
    }

    suspend fun saveProgress(
        bookId: String,
        unitIndex: Int,
        progressInUnit: Float,
        totalUnits: Int
    ) = withContext(Dispatchers.IO) {
        val safeTotal = totalUnits.coerceAtLeast(1)
        val safeUnit = unitIndex.coerceIn(0, safeTotal - 1)
        val safeInUnit = progressInUnit.coerceIn(0f, 1f)
        val overall = ((safeUnit + safeInUnit) / safeTotal.toFloat()).coerceIn(0f, 1f)
        bookDao.updateProgress(
            bookId = bookId,
            unitIndex = safeUnit,
            progressInUnit = safeInUnit,
            overallProgress = overall,
            lastReadAt = System.currentTimeMillis()
        )
    }

    suspend fun addReadingTime(bookId: String, deltaMs: Long) = withContext(Dispatchers.IO) {
        if (deltaMs > 0L) bookDao.addReadingTime(bookId, deltaMs)
    }

    suspend fun renameBook(bookId: String, newTitle: String, newAuthor: String) =
        withContext(Dispatchers.IO) {
            val cleanTitle = newTitle.trim()
            val cleanAuthor = newAuthor.trim().ifBlank { "Không rõ tác giả" }
            if (cleanTitle.isNotEmpty()) bookDao.renameBook(bookId, cleanTitle, cleanAuthor)
        }

    suspend fun setReadingStatus(bookId: String, status: ReadingStatus) =
        withContext(Dispatchers.IO) {
            bookDao.updateReadingStatus(bookId, status.name)
        }

    suspend fun setFavorite(bookId: String, favorite: Boolean) =
        withContext(Dispatchers.IO) {
            bookDao.updateFavorite(bookId, favorite)
        }

    suspend fun moveToTrash(bookId: String) = withContext(Dispatchers.IO) {
        bookDao.setDeletedAt(bookId, System.currentTimeMillis())
    }

    suspend fun restoreFromTrash(bookId: String) = withContext(Dispatchers.IO) {
        bookDao.setDeletedAt(bookId, null)
    }

    suspend fun deleteBookPermanently(bookId: String) = withContext(Dispatchers.IO) {
        bookDao.deleteBookFts(bookId)
        bookDao.deleteBookById(bookId)
        File(booksRootDir, bookId).deleteRecursively()
    }

    suspend fun emptyTrash() = withContext(Dispatchers.IO) {
        val trashIds = bookDao.getAllBooksIncludingTrash()
            .filter { it.deletedAt != null }
            .map { it.id }
        trashIds.forEach { bookDao.deleteBookFts(it) }
        bookDao.deleteAllTrashBooks()
        trashIds.forEach { File(booksRootDir, it).deleteRecursively() }
    }

    suspend fun createShelf(name: String): Shelf? = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isEmpty()) return@withContext null
        val entity = ShelfEntity(UUID.randomUUID().toString(), clean, System.currentTimeMillis())
        bookDao.upsertShelf(entity)
        entity.toDomain()
    }

    suspend fun renameShelf(shelfId: String, name: String) = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isNotEmpty()) bookDao.renameShelf(shelfId, clean)
    }

    suspend fun deleteShelf(shelfId: String) = withContext(Dispatchers.IO) {
        bookDao.deleteShelfById(shelfId)
    }

    suspend fun setBookShelves(bookId: String, shelfIds: Set<String>) = withContext(Dispatchers.IO) {
        bookDao.clearBookShelves(bookId)
        shelfIds.forEach { shelfId ->
            bookDao.insertBookShelfCrossRef(BookShelfCrossRef(bookId = bookId, shelfId = shelfId))
        }
    }

    suspend fun addBooksToShelf(bookIds: Collection<String>, shelfId: String) =
        withContext(Dispatchers.IO) {
            bookIds.forEach { bookId ->
                bookDao.insertBookShelfCrossRef(BookShelfCrossRef(bookId = bookId, shelfId = shelfId))
            }
        }

    suspend fun addWatchedFolder(treeUri: Uri): WatchedFolder = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val displayName = docId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Thư mục sách" }
        val entity = WatchedFolderEntity(treeUri.toString(), displayName, null)
        bookDao.upsertWatchedFolder(entity)
        entity.toDomain()
    }

    suspend fun removeWatchedFolder(uriString: String) = withContext(Dispatchers.IO) {
        bookDao.deleteWatchedFolder(uriString)
    }

    suspend fun scanWatchedFolders(): Int = withContext(Dispatchers.IO) {
        val folders = bookDao.getAllWatchedFolders()
        var importedCount = 0
        for (folder in folders) {
            val treeUri = runCatching { Uri.parse(folder.uriString) }.getOrNull() ?: continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue
            val bookUris = collectSupportedBookUris(treeUri, rootDocId, maxDepth = 3)
            for (fileUri in bookUris) {
                val res = importBook(fileUri, skipIfDuplicate = true)
                if (res.isSuccess) importedCount++
            }
            bookDao.updateFolderScannedAt(folder.uriString, System.currentTimeMillis())
        }
        importedCount
    }

    private fun collectSupportedBookUris(
        treeUri: Uri,
        parentDocId: String,
        maxDepth: Int
    ): List<Uri> {
        if (maxDepth < 0) return emptyList()
        val results = mutableListOf<Uri>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1).orEmpty()
                    val mime = cursor.getString(2).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        results += collectSupportedBookUris(treeUri, docId, maxDepth - 1)
                    } else {
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (ext == "epub" || ext == "pdf" || ext == "azw3" || ext == "mobi") {
                            results += DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        }
                    }
                }
            }
        }
        return results
    }

    suspend fun saveTextReplacement(rule: TextReplacement): Long = withContext(Dispatchers.IO) {
        bookDao.upsertTextReplacement(
            TextReplacementEntity(
                id = rule.id,
                sourcePattern = rule.sourcePattern,
                replacementText = rule.replacementText,
                caseSensitive = rule.caseSensitive,
                enabled = rule.enabled,
                createdAt = rule.createdAt
            )
        )
    }

    suspend fun toggleTextReplacement(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        bookDao.setReplacementEnabled(id, enabled)
    }

    suspend fun deleteTextReplacement(id: Long) = withContext(Dispatchers.IO) {
        bookDao.deleteTextReplacementById(id)
    }

    suspend fun addBookmark(bookId: String, unitIndex: Int, progressInUnit: Float, label: String) =
        withContext(Dispatchers.IO) {
            bookDao.insertBookmark(
                BookmarkEntity(
                    bookId = bookId,
                    unitIndex = unitIndex,
                    progressInUnit = progressInUnit,
                    label = label,
                    createdAt = System.currentTimeMillis()
                )
            )
        }

    suspend fun deleteBookmark(bookmarkId: Long) = withContext(Dispatchers.IO) {
        bookDao.deleteBookmarkById(bookmarkId)
    }

    fun observeHighlights(bookId: String): Flow<List<Highlight>> =
        bookDao.observeHighlights(bookId).map { list -> list.map { it.toDomain() } }

    suspend fun addHighlight(
        bookId: String,
        unitIndex: Int,
        progressInUnit: Float,
        selectedText: String,
        note: String,
        color: HighlightColor
    ): Long = withContext(Dispatchers.IO) {
        bookDao.insertHighlight(
            HighlightEntity(
                bookId = bookId,
                unitIndex = unitIndex,
                progressInUnit = progressInUnit.coerceIn(0f, 1f),
                selectedText = selectedText.trim(),
                note = note.trim(),
                colorName = color.name,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateHighlight(highlightId: Long, note: String, color: HighlightColor) =
        withContext(Dispatchers.IO) {
            bookDao.updateHighlight(highlightId, note.trim(), color.name)
        }

    suspend fun deleteHighlight(highlightId: Long) = withContext(Dispatchers.IO) {
        bookDao.deleteHighlightById(highlightId)
    }

    // --- EMR Stylus Page Ink Annotations ---

    fun observePageInk(bookId: String, unitIndex: Int, pageKey: String): Flow<List<InkStroke>> =
        bookDao.observePageInk(bookId, unitIndex, pageKey).map { entity ->
            PageInkCodec.decode(entity?.strokesPayload)
        }

    suspend fun savePageInk(
        bookId: String,
        unitIndex: Int,
        pageKey: String,
        strokes: List<InkStroke>
    ) = withContext(Dispatchers.IO) {
        if (strokes.isEmpty()) {
            bookDao.deletePageInk(bookId, unitIndex, pageKey)
        } else {
            val encoded = PageInkCodec.encode(strokes)
            bookDao.upsertPageInk(
                PageInkAnnotationEntity(
                    bookId = bookId,
                    unitIndex = unitIndex,
                    pageKey = pageKey,
                    strokesPayload = encoded,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun clearPageInk(bookId: String, unitIndex: Int, pageKey: String) =
        withContext(Dispatchers.IO) {
            bookDao.deletePageInk(bookId, unitIndex, pageKey)
        }

    // --- SQLite FTS4 Full-Text Indexing & Instant Offline Search ---

    suspend fun ensureBookIndexedForFts(book: Book, content: BookContent) = withContext(Dispatchers.IO) {
        if (content !is BookContent.Reflowable) return@withContext
        if (bookDao.countBookFts(book.id) > 0) return@withContext
        val baseDir = File(content.baseDir).canonicalFile
        val entries = mutableListOf<BookTextFtsEntity>()
        content.chapters.forEachIndexed { idx, ch ->
            val blocks = runCatching { ChapterBlockParser.parseFile(baseDir, ch.relativePath) }.getOrDefault(emptyList())
            val plain = buildString {
                for (b in blocks) {
                    when (b) {
                        is ChapterBlock.Heading -> append(b.text).append('\n')
                        is ChapterBlock.Paragraph -> append(b.text).append('\n')
                        is ChapterBlock.Image, is ChapterBlock.Divider -> Unit
                    }
                }
            }.trim()
            if (plain.isNotEmpty()) {
                entries += BookTextFtsEntity(
                    bookId = book.id,
                    bookTitle = book.title,
                    unitIndex = idx,
                    unitTitle = ch.title.ifBlank { "Chương ${idx + 1}" },
                    contentText = plain
                )
            }
        }
        if (entries.isNotEmpty()) {
            bookDao.deleteBookFts(book.id)
            bookDao.insertFtsEntries(entries)
        }
    }

    suspend fun searchInBook(content: BookContent, query: String): List<SearchResult> =
        withContext(Dispatchers.IO) {
            when (content) {
                is BookContent.Reflowable -> {
                    val ftsQuery = FtsQuerySanitizer.toMatchQuery(query)
                    if (ftsQuery != null && bookDao.countBookFts(content.bookId) > 0) {
                        val ftsRows = runCatching {
                            bookDao.searchBookFts(content.bookId, ftsQuery, limit = 80)
                        }.getOrDefault(emptyList())
                        if (ftsRows.isNotEmpty()) {
                            return@withContext ftsRows.map { row ->
                                val (snippet, ratio) = FtsQuerySanitizer.extractSnippetAndProgress(
                                    text = row.contentText,
                                    rawQuery = query
                                )
                                SearchResult(
                                    unitIndex = row.unitIndex,
                                    chapterTitle = row.unitTitle,
                                    snippet = snippet,
                                    progressInUnit = ratio
                                )
                            }
                        }
                    }
                    BookTextSearcher.searchReflowable(
                        baseDir = File(content.baseDir),
                        chapters = content.chapters,
                        query = query
                    )
                }
                is BookContent.Pdf -> emptyList()
            }
        }

    /**
     * Builds portable JSON backup (v4 for InkReader, backward-compatible with FoldReader v1-v3).
     */
    suspend fun exportBackupToJson(
        options: BackupOptions = BackupOptions(),
        preferencesStore: ReadingPreferencesStore? = null
    ): Result<Pair<String, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val allBooks = bookDao.getAllBooksIncludingTrash()
            val books = if (options.includeTrash) allBooks else allBooks.filter { it.deletedAt == null }
            val includedIds = books.mapTo(mutableSetOf()) { it.id }

            val shelves = bookDao.getAllShelves()
            val refs = bookDao.getAllBookShelfCrossRefs().filter { it.bookId in includedIds }
            val bookmarks = bookDao.getAllBookmarks().filter { it.bookId in includedIds }
            val highlights = bookDao.getAllHighlights().filter { it.bookId in includedIds }
            val replacements = if (options.includeReplacements) bookDao.getAllTextReplacements() else emptyList()
            val preferences = if (options.includePreferences && preferencesStore != null) {
                preferencesStore.preferencesFlow.first()
            } else null

            val root = JSONObject().apply {
                put("backupVersion", 4)
                put("appName", "InkReader")
                put("appVersion", "0.2.0")
                put("exportedAt", System.currentTimeMillis())
                put("shelves", JSONArray().apply {
                    shelves.forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.id)
                            put("name", s.name)
                            put("createdAt", s.createdAt)
                        })
                    }
                })
                if (options.includeReplacements) {
                    put("replacements", JSONArray().apply {
                        replacements.forEach { r ->
                            put(JSONObject().apply {
                                put("sourcePattern", r.sourcePattern)
                                put("replacementText", r.replacementText)
                                put("caseSensitive", r.caseSensitive)
                                put("enabled", r.enabled)
                                put("createdAt", r.createdAt)
                            })
                        }
                    })
                }
                if (preferences != null) {
                    put("preferences", JSONObject().apply {
                        put("einkTheme", preferences.theme.name)
                        put("fontSizeSp", preferences.fontSizeSp)
                        put("lineHeight", preferences.lineHeight.toDouble())
                        put("fontFamily", preferences.fontFamily.name)
                        put("boldWeightBoost", preferences.boldWeightBoost)
                        put("marginHorizontalDp", preferences.marginHorizontalDp)
                        put("marginVerticalDp", preferences.marginVerticalDp)
                        put("paragraphSpacingDp", preferences.paragraphSpacingDp)
                        put("textAlignMode", preferences.textAlignMode.name)
                        put("autoJoinBrokenLines", preferences.autoJoinBrokenLines)
                        put("readingMode", preferences.readingMode.name)
                        put("twoColumnsInLandscape", preferences.twoColumnsInLandscape)
                        put("fullRefreshEveryPages", preferences.fullRefreshEveryPages)
                        put("pdfFitMode", preferences.pdfFitMode.name)
                        put("autoCropPdfMargins", preferences.autoCropPdfMargins)
                        put("pdfContrastBoost", preferences.pdfContrastBoost.toDouble())
                        put("showFooterStatus", preferences.showFooterStatus)
                        put("immersiveMode", preferences.immersiveMode)
                        put("volumeKeysTurnPage", preferences.volumeKeysTurnPage)
                        put("orientationLock", preferences.orientationLock.name)
                        put("autoOpenLastBook", preferences.autoOpenLastBook)
                    })
                }
                put("books", JSONArray().apply {
                    books.forEach { b ->
                        put(JSONObject().apply {
                            put("id", b.id)
                            put("title", b.title)
                            put("author", b.author)
                            put("sourceFingerprint", b.sourceFingerprint)
                            if (b.driveFileId != null) put("driveFileId", b.driveFileId)
                            put("currentUnitIndex", b.currentUnitIndex)
                            put("progressInUnit", b.progressInUnit.toDouble())
                            put("overallProgress", b.overallProgress.toDouble())
                            put("readingStatus", b.readingStatus)
                            put("isFavorite", b.isFavorite)
                            put("readingTimeMs", b.readingTimeMs)
                            if (b.lastReadAt != null) put("lastReadAt", b.lastReadAt)
                            if (b.deletedAt != null) put("deletedAt", b.deletedAt)
                        })
                    }
                })
                put("bookShelves", JSONArray().apply {
                    refs.forEach { ref ->
                        put(JSONObject().apply {
                            put("bookId", ref.bookId)
                            put("shelfId", ref.shelfId)
                        })
                    }
                })
                put("bookmarks", JSONArray().apply {
                    bookmarks.forEach { bm ->
                        put(JSONObject().apply {
                            put("bookId", bm.bookId)
                            put("unitIndex", bm.unitIndex)
                            put("progressInUnit", bm.progressInUnit.toDouble())
                            put("label", bm.label)
                            put("createdAt", bm.createdAt)
                        })
                    }
                })
                put("highlights", JSONArray().apply {
                    highlights.forEach { hl ->
                        put(JSONObject().apply {
                            put("bookId", hl.bookId)
                            put("unitIndex", hl.unitIndex)
                            put("progressInUnit", hl.progressInUnit.toDouble())
                            put("selectedText", hl.selectedText)
                            put("note", hl.note)
                            put("colorName", hl.colorName)
                            put("createdAt", hl.createdAt)
                        })
                    }
                })
            }
            root.toString(2) to books.size
        }
    }

    suspend fun exportBackup(
        targetUri: Uri,
        options: BackupOptions = BackupOptions(),
        preferencesStore: ReadingPreferencesStore? = null
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val (json, bookCount) = exportBackupToJson(options, preferencesStore).getOrThrow()
            context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("Không thể ghi file sao lưu")
            bookCount
        }
    }

    suspend fun importBackupFromJson(
        rawJson: String,
        preferencesStore: ReadingPreferencesStore? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(rawJson)

            var shelfRestored = 0
            root.optJSONArray("shelves")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    bookDao.upsertShelf(
                        ShelfEntity(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                    shelfRestored++
                }
            }

            var ruleRestored = 0
            val existingRules = bookDao.getAllTextReplacements()
                .map { "${it.sourcePattern}|${it.replacementText}" }
                .toMutableSet()
            root.optJSONArray("replacements")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val src = o.getString("sourcePattern")
                    val dst = o.getString("replacementText")
                    if (existingRules.add("$src|$dst")) {
                        bookDao.upsertTextReplacement(
                            TextReplacementEntity(
                                sourcePattern = src,
                                replacementText = dst,
                                caseSensitive = o.optBoolean("caseSensitive", false),
                                enabled = o.optBoolean("enabled", true),
                                createdAt = o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                        ruleRestored++
                    }
                }
            }

            var prefsRestored = false
            root.optJSONObject("preferences")?.let { p ->
                if (preferencesStore != null) {
                    preferencesStore.update { current ->
                        val mappedTheme = p.optString("einkTheme").let { name ->
                            EInkTheme.entries.firstOrNull { it.name == name }
                        } ?: p.optString("theme").let { foldThemeName ->
                            when (foldThemeName) {
                                "SEPIA", "WARM_NIGHT" -> EInkTheme.WARM_PAPER
                                "AMOLED_DARK", "TWILIGHT" -> EInkTheme.EINK_NIGHT
                                "LIGHT", "EINK", "MINT" -> EInkTheme.PURE_WHITE
                                else -> current.theme
                            }
                        }
                        ReadingPreferences(
                            theme = mappedTheme,
                            fontSizeSp = p.optInt("fontSizeSp", current.fontSizeSp).coerceIn(14, 34),
                            lineHeight = p.optDouble("lineHeight", current.lineHeight.toDouble()).toFloat().coerceIn(1.2f, 2.2f),
                            fontFamily = p.optString("fontFamily").let { name ->
                                ReaderFontFamily.entries.firstOrNull { it.name == name } ?: current.fontFamily
                            },
                            boldWeightBoost = p.optInt("boldWeightBoost", current.boldWeightBoost).coerceIn(0, 2),
                            marginHorizontalDp = p.optInt("marginHorizontalDp", current.marginHorizontalDp).coerceIn(6, 48),
                            marginVerticalDp = p.optInt("marginVerticalDp", current.marginVerticalDp).coerceIn(6, 48),
                            paragraphSpacingDp = p.optInt("paragraphSpacingDp", current.paragraphSpacingDp).coerceIn(2, 28),
                            textAlignMode = p.optString("textAlignMode").let { name ->
                                TextAlignMode.entries.firstOrNull { it.name == name } ?: current.textAlignMode
                            },
                            autoJoinBrokenLines = p.optBoolean("autoJoinBrokenLines", current.autoJoinBrokenLines),
                            readingMode = p.optString("readingMode").let { name ->
                                ReadingMode.entries.firstOrNull { it.name == name } ?: current.readingMode
                            },
                            twoColumnsInLandscape = p.optBoolean("twoColumnsInLandscape", current.twoColumnsInLandscape),
                            fullRefreshEveryPages = p.optInt("fullRefreshEveryPages", current.fullRefreshEveryPages).coerceIn(0, 50),
                            pdfFitMode = p.optString("pdfFitMode").let { name ->
                                PdfFitMode.entries.firstOrNull { it.name == name } ?: current.pdfFitMode
                            },
                            autoCropPdfMargins = p.optBoolean("autoCropPdfMargins", current.autoCropPdfMargins),
                            pdfContrastBoost = p.optDouble("pdfContrastBoost", current.pdfContrastBoost.toDouble()).toFloat().coerceIn(1.0f, 2.2f),
                            showFooterStatus = p.optBoolean("showFooterStatus", current.showFooterStatus),
                            immersiveMode = p.optBoolean("immersiveMode", current.immersiveMode),
                            volumeKeysTurnPage = p.optBoolean("volumeKeysTurnPage", current.volumeKeysTurnPage),
                            orientationLock = p.optString("orientationLock").let { name ->
                                ScreenOrientationLock.entries.firstOrNull { it.name == name } ?: current.orientationLock
                            },
                            autoOpenLastBook = p.optBoolean("autoOpenLastBook", current.autoOpenLastBook)
                        )
                    }
                    prefsRestored = true
                }
            }

            val localBooks = bookDao.getAllBooksIncludingTrash()
            val byId = localBooks.associateBy { it.id }
            val byDriveId = localBooks.filter { !it.driveFileId.isNullOrBlank() }
                .associateBy { it.driveFileId!! }
            val byFingerprint = localBooks.filter { !it.sourceFingerprint.isNullOrBlank() }
                .associateBy { it.sourceFingerprint!! }
            val byTitleAuthor = localBooks.associateBy { "${it.title.lowercase()}|${it.author.lowercase()}" }
            val idMap = mutableMapOf<String, String>()
            var matchedBooks = 0

            root.optJSONArray("books")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val oldId = o.getString("id")
                    val driveId = o.optString("driveFileId").takeIf { it.isNotBlank() }
                    val fp = o.optString("sourceFingerprint").takeIf { it.isNotBlank() }
                    val key = "${o.optString("title").lowercase()}|${o.optString("author").lowercase()}"
                    val target = byId[oldId]
                        ?: driveId?.let { byDriveId[it] }
                        ?: fp?.let { byFingerprint[it] }
                        ?: byTitleAuthor[key]
                    if (target != null) {
                        idMap[oldId] = target.id
                        bookDao.renameBook(target.id, o.optString("title", target.title), o.optString("author", target.author))
                        bookDao.updateProgress(
                            bookId = target.id,
                            unitIndex = o.optInt("currentUnitIndex", target.currentUnitIndex),
                            progressInUnit = o.optDouble("progressInUnit", target.progressInUnit.toDouble()).toFloat(),
                            overallProgress = o.optDouble("overallProgress", target.overallProgress.toDouble()).toFloat(),
                            lastReadAt = o.optLong("lastReadAt", target.lastReadAt ?: System.currentTimeMillis())
                        )
                        bookDao.updateReadingStatus(target.id, o.optString("readingStatus", target.readingStatus))
                        bookDao.updateFavorite(target.id, o.optBoolean("isFavorite", target.isFavorite))
                        val restoredTimeMs = o.optLong("readingTimeMs", 0L)
                        if (restoredTimeMs > 0L) bookDao.restoreReadingTimeIfGreater(target.id, restoredTimeMs)
                        matchedBooks++
                    }
                }
            }

            root.optJSONArray("bookShelves")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val mappedBookId = idMap[o.getString("bookId")] ?: continue
                    bookDao.insertBookShelfCrossRef(BookShelfCrossRef(mappedBookId, o.getString("shelfId")))
                }
            }

            var bookmarkRestored = 0
            val existingBm = bookDao.getAllBookmarks().map { "${it.bookId}|${it.unitIndex}|${it.label}" }.toMutableSet()
            root.optJSONArray("bookmarks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val mappedBookId = idMap[o.getString("bookId")] ?: continue
                    val unit = o.optInt("unitIndex", 0)
                    val label = o.optString("label", "")
                    if (existingBm.add("$mappedBookId|$unit|$label")) {
                        bookDao.insertBookmark(
                            BookmarkEntity(
                                bookId = mappedBookId,
                                unitIndex = unit,
                                progressInUnit = o.optDouble("progressInUnit", 0.0).toFloat(),
                                label = label,
                                createdAt = o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                        bookmarkRestored++
                    }
                }
            }

            var highlightRestored = 0
            val existingHl = bookDao.getAllHighlights().map { "${it.bookId}|${it.unitIndex}|${it.selectedText}" }.toMutableSet()
            root.optJSONArray("highlights")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val mappedBookId = idMap[o.getString("bookId")] ?: continue
                    val unit = o.optInt("unitIndex", 0)
                    val selected = o.optString("selectedText", "")
                    if (existingHl.add("$mappedBookId|$unit|$selected")) {
                        bookDao.insertHighlight(
                            HighlightEntity(
                                bookId = mappedBookId,
                                unitIndex = unit,
                                progressInUnit = o.optDouble("progressInUnit", 0.0).toFloat(),
                                selectedText = selected,
                                note = o.optString("note", ""),
                                colorName = o.optString("colorName", HighlightColor.YELLOW.name),
                                createdAt = o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                        highlightRestored++
                    }
                }
            }

            val prefsNote = if (prefsRestored) ", đã áp dụng cài đặt E-Ink" else ""
            "Khôi phục: $matchedBooks sách, $shelfRestored kệ, $bookmarkRestored dấu, $highlightRestored ghi chú, $ruleRestored quy tắc$prefsNote"
        }
    }

    suspend fun importBackup(
        sourceUri: Uri,
        preferencesStore: ReadingPreferencesStore? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(sourceUri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: throw IllegalStateException("Không đọc được file sao lưu")
            importBackupFromJson(raw, preferencesStore).getOrThrow()
        }
    }

    private fun readHeaderBytes(file: File): ByteArray {
        return file.inputStream().use { input ->
            val buf = ByteArray(128)
            val read = input.read(buf)
            if (read > 0) buf.copyOf(read) else ByteArray(0)
        }
    }

    private fun moveReplacing(src: File, dst: File) {
        if (dst.exists()) dst.delete()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    }

    private fun computeFolderSizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var total = 0L
        file.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String?, Long> {
        var name: String? = null
        var size = -1L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    if (!cursor.isNull(0)) name = cursor.getString(0)
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
        }
        return (name ?: uri.lastPathSegment?.substringAfterLast('/')) to size
    }

    private fun saveManifestCache(bookDir: File, parsed: ParsedBook) {
        val root = JSONObject().apply {
            put("chapters", JSONArray().apply {
                parsed.chapters.forEach { ch ->
                    put(JSONObject().apply {
                        put("index", ch.index)
                        put("title", ch.title)
                        put("href", ch.href)
                        put("relativePath", ch.relativePath)
                    })
                }
            })
            put("toc", JSONArray().apply {
                parsed.toc.forEach { item ->
                    put(JSONObject().apply {
                        put("title", item.title)
                        put("unitIndex", item.unitIndex)
                        if (item.href != null) put("href", item.href)
                    })
                }
            })
        }
        File(bookDir, MANIFEST_CACHE_FILE).writeText(root.toString(), Charsets.UTF_8)
    }

    private fun loadManifestCache(bookDir: File): CachedManifest? {
        val file = File(bookDir, MANIFEST_CACHE_FILE)
        if (!file.exists()) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val chaptersArr = root.optJSONArray("chapters") ?: JSONArray()
            val chapters = buildList {
                for (i in 0 until chaptersArr.length()) {
                    val obj = chaptersArr.getJSONObject(i)
                    add(
                        ReflowableChapter(
                            index = obj.getInt("index"),
                            title = obj.getString("title"),
                            href = obj.getString("href"),
                            relativePath = obj.getString("relativePath")
                        )
                    )
                }
            }
            val tocArr = root.optJSONArray("toc") ?: JSONArray()
            val toc = buildList {
                for (i in 0 until tocArr.length()) {
                    val obj = tocArr.getJSONObject(i)
                    add(
                        TocItem(
                            title = obj.getString("title"),
                            unitIndex = obj.getInt("unitIndex"),
                            href = obj.optString("href").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
            CachedManifest(chapters = chapters, toc = toc)
        }.getOrNull()
    }

    private data class CachedManifest(
        val chapters: List<ReflowableChapter>,
        val toc: List<TocItem>
    )

    private class DuplicateBookException(message: String) : Exception(message)

    private companion object {
        const val MANIFEST_CACHE_FILE = "manifest.json"
    }
}
