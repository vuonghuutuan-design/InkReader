package com.inkreader.app.ui.library

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.inkreader.app.data.preferences.ReadingPreferencesStore
import com.inkreader.app.data.repository.BookRepository
import com.inkreader.app.domain.model.BackupOptions
import com.inkreader.app.domain.model.Book
import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.domain.model.EInkTheme
import com.inkreader.app.domain.model.LibraryFilter
import com.inkreader.app.domain.model.LibrarySortOption
import com.inkreader.app.domain.model.ReadingStats
import com.inkreader.app.domain.model.ReadingStatus
import com.inkreader.app.domain.model.Shelf
import com.inkreader.app.domain.model.TextReplacement
import com.inkreader.app.domain.model.WatchedFolder
import com.inkreader.app.drive.DrivePreferencesStore
import com.inkreader.app.drive.GoogleDriveClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class LibraryUiState(
    val allBooksCount: Int = 0,
    val books: List<Book> = emptyList(),
    val shelfCounts: Map<String, Int> = emptyMap(),
    val trashBooks: List<Book> = emptyList(),
    val shelves: List<Shelf> = emptyList(),
    val watchedFolders: List<WatchedFolder> = emptyList(),
    val textReplacements: List<TextReplacement> = emptyList(),
    val stats: ReadingStats = ReadingStats(0, 0, 0, 0, 0, 0, 0L, 0, 0, 0L),
    val searchQuery: String = "",
    val statusFilter: LibraryFilter = LibraryFilter.ALL,
    val selectedShelfId: String? = null,
    val selectedFormat: BookFormat? = null,
    val sortOption: LibrarySortOption = LibrarySortOption.RECENT,
    val multiSelectMode: Boolean = false,
    val selectedBookIds: Set<String> = emptySet(),
    val isBusy: Boolean = false,
    val busyLabel: String? = null,
    val message: String? = null,
    val undoTrashBookId: String? = null
)

private data class FilterState(
    val searchQuery: String = "",
    val statusFilter: LibraryFilter = LibraryFilter.ALL,
    val selectedShelfId: String? = null,
    val selectedFormat: BookFormat? = null,
    val sortOption: LibrarySortOption = LibrarySortOption.RECENT
)

private data class SelectionState(
    val multiSelectMode: Boolean = false,
    val selectedBookIds: Set<String> = emptySet()
)

private data class FeedbackState(
    val isBusy: Boolean = false,
    val busyLabel: String? = null,
    val message: String? = null,
    val undoTrashBookId: String? = null
)

class LibraryViewModel(
    private val appContext: Context,
    private val repository: BookRepository,
    private val preferencesStore: ReadingPreferencesStore,
    private val driveStore: DrivePreferencesStore
) : ViewModel() {

    private val filterState = MutableStateFlow(FilterState())
    private val selectionState = MutableStateFlow(SelectionState())
    private val feedbackState = MutableStateFlow(FeedbackState())
    private var didAutoScan = false

    private val dataFlow = combine(
        repository.observeLibrary(),
        repository.observeTrash(),
        repository.observeShelves(),
        repository.observeWatchedFolders(),
        repository.observeTextReplacements(),
        repository.observeStats()
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        LibraryDataSnapshot(
            activeBooks = values[0] as List<Book>,
            trashBooks = values[1] as List<Book>,
            shelves = values[2] as List<Shelf>,
            watchedFolders = values[3] as List<WatchedFolder>,
            textReplacements = values[4] as List<TextReplacement>,
            stats = values[5] as ReadingStats
        )
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        dataFlow,
        filterState,
        selectionState,
        feedbackState
    ) { data, filter, selection, feedback ->
        val validShelfId = filter.selectedShelfId?.takeIf { id ->
            data.shelves.any { it.id == id }
        }
        val query = filter.searchQuery.trim()
        val filtered = data.activeBooks.filter { book ->
            val matchFormat = filter.selectedFormat == null || book.format == filter.selectedFormat
            val matchShelf = validShelfId == null || validShelfId in book.shelfIds
            val matchStatus = when (filter.statusFilter) {
                LibraryFilter.ALL -> true
                LibraryFilter.READING -> book.readingStatus == ReadingStatus.READING
                LibraryFilter.WANT_TO_READ -> book.readingStatus == ReadingStatus.WANT_TO_READ
                LibraryFilter.COMPLETED -> book.readingStatus == ReadingStatus.COMPLETED
                LibraryFilter.FAVORITE -> book.isFavorite
                LibraryFilter.ON_DRIVE -> !book.driveFileId.isNullOrBlank()
            }
            val matchQuery = query.isEmpty() ||
                book.title.contains(query, ignoreCase = true) ||
                book.author.contains(query, ignoreCase = true)
            matchFormat && matchShelf && matchStatus && matchQuery
        }

        val sorted = when (filter.sortOption) {
            LibrarySortOption.RECENT -> filtered.sortedByDescending { it.lastReadAt ?: it.addedAt }
            LibrarySortOption.TITLE -> filtered.sortedBy { it.title.lowercase() }
            LibrarySortOption.AUTHOR -> filtered.sortedBy { it.author.lowercase() }
            LibrarySortOption.PROGRESS -> filtered.sortedByDescending { it.overallProgress }
            LibrarySortOption.SIZE -> filtered.sortedByDescending { it.fileSizeBytes }
        }

        val activeIds = data.activeBooks.mapTo(mutableSetOf()) { it.id }
        val cleanSelection = selection.selectedBookIds.intersect(activeIds)
        val shelfCounts = buildMap<String, Int> {
            for (book in data.activeBooks) {
                for (sid in book.shelfIds) {
                    put(sid, (get(sid) ?: 0) + 1)
                }
            }
        }

        LibraryUiState(
            allBooksCount = data.activeBooks.size,
            books = sorted,
            shelfCounts = shelfCounts,
            trashBooks = data.trashBooks,
            shelves = data.shelves,
            watchedFolders = data.watchedFolders,
            textReplacements = data.textReplacements,
            stats = data.stats,
            searchQuery = filter.searchQuery,
            statusFilter = filter.statusFilter,
            selectedShelfId = validShelfId,
            selectedFormat = filter.selectedFormat,
            sortOption = filter.sortOption,
            multiSelectMode = selection.multiSelectMode,
            selectedBookIds = cleanSelection,
            isBusy = feedback.isBusy,
            busyLabel = feedback.busyLabel,
            message = feedback.message,
            undoTrashBookId = feedback.undoTrashBookId
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState()
    )

    fun onSearchQueryChanged(query: String) {
        filterState.update { it.copy(searchQuery = query) }
    }

    fun onStatusFilterChanged(filter: LibraryFilter) {
        filterState.update { it.copy(statusFilter = filter) }
    }

    fun onShelfFilterChanged(shelfId: String?) {
        filterState.update { it.copy(selectedShelfId = shelfId) }
    }

    fun onFormatFilterChanged(format: BookFormat?) {
        filterState.update { it.copy(selectedFormat = format) }
    }

    fun onSortOptionChanged(sortOption: LibrarySortOption) {
        filterState.update { it.copy(sortOption = sortOption) }
    }

    fun importBooks(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            feedbackState.update { it.copy(isBusy = true, busyLabel = "Đang nhập ${uris.size} sách...", message = null) }
            var ok = 0
            var lastTitle = ""
            var lastErr: String? = null
            for (uri in uris) {
                val res = repository.importBook(uri, skipIfDuplicate = false)
                res.onSuccess { b ->
                    ok++
                    lastTitle = b.title
                }.onFailure { err ->
                    lastErr = err.message
                }
            }
            val msg = when {
                ok == 1 && uris.size == 1 -> "Đã thêm: $lastTitle"
                ok > 0 -> "Đã thêm $ok/${uris.size} sách."
                else -> lastErr ?: "Không thể nhập tệp đã chọn"
            }
            feedbackState.update { it.copy(isBusy = false, busyLabel = null, message = msg) }
        }
    }

    suspend fun importAndGetBook(uri: Uri): Book? {
        feedbackState.update { it.copy(isBusy = true, busyLabel = "Đang mở sách...", message = null) }
        val res = repository.importBook(uri, skipIfDuplicate = false)
        feedbackState.update { it.copy(isBusy = false, busyLabel = null) }
        return res.onFailure { err ->
            feedbackState.update { it.copy(message = err.message ?: "Không mở được tệp sách") }
        }.getOrNull()
    }

    fun redownloadDriveBook(book: Book, onReadyToRead: ((String) -> Unit)? = null) {
        val driveId = book.driveFileId ?: return
        viewModelScope.launch {
            feedbackState.update { it.copy(isBusy = true, busyLabel = "Đang tải lại từ Drive: ${book.title}...") }
            val dlDir = File(appContext.cacheDir, "drive_dl").apply { mkdirs() }
            val tmp = File(dlDir, "re_${book.id}.bin")
            val dlRes = GoogleDriveClient.downloadFile(
                fileId = driveId,
                preferredName = "${book.title}.${book.format.extension}",
                destFile = tmp,
                store = driveStore
            )
            if (dlRes.isFailure) {
                tmp.delete()
                feedbackState.update {
                    it.copy(
                        isBusy = false,
                        busyLabel = null,
                        message = dlRes.exceptionOrNull()?.message ?: "Không tải lại được từ Drive"
                    )
                }
                return@launch
            }
            val (file, resolvedName) = dlRes.getOrThrow()
            repository.importBookFromDownloadedFile(
                downloadedFile = file,
                displayName = resolvedName,
                driveFileId = driveId,
                driveSourceUrl = book.driveSourceUrl
            ).onSuccess { restored ->
                tmp.delete()
                feedbackState.update { it.copy(isBusy = false, busyLabel = null, message = "Đã tải lại: ${restored.title}") }
                onReadyToRead?.invoke(restored.id)
            }.onFailure { err ->
                tmp.delete()
                feedbackState.update { it.copy(isBusy = false, busyLabel = null, message = err.message) }
            }
        }
    }

    fun freeLocalStorageForDriveBook(book: Book) {
        viewModelScope.launch {
            val freed = repository.freeLocalStorageForDriveBook(book.id)
            val mb = "%.1f MB".format(freed / (1024f * 1024f))
            feedbackState.update {
                it.copy(message = "Đã gỡ tệp '${book.title}' khỏi máy (giải phóng $mb, giữ nguyên tiến độ & ghi chú).")
            }
        }
    }

    fun clearTempCaches() {
        viewModelScope.launch {
            val freed = repository.clearTempCaches()
            val kb = (freed / 1024L).coerceAtLeast(0L)
            feedbackState.update { it.copy(message = "Đã dọn bộ nhớ tạm ($kb KB).") }
        }
    }

    fun renameBook(bookId: String, newTitle: String, newAuthor: String) {
        viewModelScope.launch {
            repository.renameBook(bookId, newTitle, newAuthor)
            feedbackState.update { it.copy(message = "Đã cập nhật thông tin sách.") }
        }
    }

    fun setReadingStatus(bookId: String, status: ReadingStatus) {
        viewModelScope.launch { repository.setReadingStatus(bookId, status) }
    }

    fun toggleFavorite(book: Book) {
        viewModelScope.launch { repository.setFavorite(book.id, !book.isFavorite) }
    }

    fun moveToTrash(book: Book) {
        viewModelScope.launch {
            repository.moveToTrash(book.id)
            feedbackState.update {
                it.copy(message = "Đã chuyển '${book.title}' vào thùng rác.", undoTrashBookId = book.id)
            }
        }
    }

    fun restoreFromTrash(bookId: String) {
        viewModelScope.launch {
            repository.restoreFromTrash(bookId)
            feedbackState.update { it.copy(message = "Đã khôi phục sách.", undoTrashBookId = null) }
        }
    }

    fun deletePermanently(bookId: String) {
        viewModelScope.launch { repository.deleteBookPermanently(bookId) }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            repository.emptyTrash()
            feedbackState.update { it.copy(message = "Đã dọn sạch thùng rác.") }
        }
    }

    fun toggleMultiSelectMode() {
        selectionState.update { cur ->
            if (cur.multiSelectMode) SelectionState() else cur.copy(multiSelectMode = true)
        }
    }

    fun toggleBookSelection(bookId: String) {
        selectionState.update { cur ->
            val next = cur.selectedBookIds.toMutableSet()
            if (!next.add(bookId)) next.remove(bookId)
            cur.copy(multiSelectMode = true, selectedBookIds = next)
        }
    }

    fun selectAllVisibleBooks() {
        val visibleIds = uiState.value.books.mapTo(mutableSetOf()) { it.id }
        selectionState.update { cur -> cur.copy(multiSelectMode = true, selectedBookIds = visibleIds) }
    }

    fun clearSelection() {
        selectionState.value = SelectionState()
    }

    fun batchSetStatus(status: ReadingStatus) {
        val ids = selectionState.value.selectedBookIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { repository.setReadingStatus(it, status) }
            clearSelection()
            feedbackState.update { it.copy(message = "Đã cập nhật trạng thái cho ${ids.size} sách.") }
        }
    }

    fun batchAssignToShelf(shelfId: String) {
        val ids = selectionState.value.selectedBookIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.addBooksToShelf(ids, shelfId)
            clearSelection()
            feedbackState.update { it.copy(message = "Đã thêm ${ids.size} sách vào kệ.") }
        }
    }

    fun batchMoveToTrash() {
        val ids = selectionState.value.selectedBookIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { repository.moveToTrash(it) }
            clearSelection()
            feedbackState.update { it.copy(message = "Đã chuyển ${ids.size} sách vào thùng rác.") }
        }
    }

    fun createShelf(name: String) {
        viewModelScope.launch { repository.createShelf(name) }
    }

    fun renameShelf(shelfId: String, name: String) {
        viewModelScope.launch { repository.renameShelf(shelfId, name) }
    }

    fun deleteShelf(shelfId: String) {
        viewModelScope.launch {
            repository.deleteShelf(shelfId)
            filterState.update { cur ->
                if (cur.selectedShelfId == shelfId) cur.copy(selectedShelfId = null) else cur
            }
        }
    }

    fun setBookShelves(bookId: String, shelfIds: Set<String>) {
        viewModelScope.launch { repository.setBookShelves(bookId, shelfIds) }
    }

    fun addWatchedFolder(treeUri: Uri) {
        viewModelScope.launch {
            val folder = repository.addWatchedFolder(treeUri)
            feedbackState.update { it.copy(isBusy = true, busyLabel = "Đang quét ${folder.displayName}...") }
            val added = repository.scanWatchedFolders()
            feedbackState.update {
                it.copy(
                    isBusy = false,
                    busyLabel = null,
                    message = "Đã thêm '${folder.displayName}' (+$added sách mới)."
                )
            }
        }
    }

    fun removeWatchedFolder(uriString: String) {
        viewModelScope.launch { repository.removeWatchedFolder(uriString) }
    }

    fun triggerAutoScanIfNeeded() {
        if (didAutoScan) return
        didAutoScan = true
        viewModelScope.launch {
            if (repository.observeWatchedFolders().first().isNotEmpty()) {
                val added = repository.scanWatchedFolders()
                if (added > 0) {
                    feedbackState.update { it.copy(message = "Tự động thêm $added sách mới từ thư mục.") }
                }
            }
        }
    }

    fun scanWatchedFoldersNow() {
        viewModelScope.launch {
            feedbackState.update { it.copy(isBusy = true, busyLabel = "Đang quét thư mục tự động...") }
            val added = repository.scanWatchedFolders()
            feedbackState.update {
                it.copy(
                    isBusy = false,
                    busyLabel = null,
                    message = if (added > 0) "Đã thêm $added sách mới." else "Không có sách mới."
                )
            }
        }
    }

    fun saveTextReplacement(source: String, replacement: String, caseSensitive: Boolean) {
        if (source.isBlank()) return
        viewModelScope.launch {
            repository.saveTextReplacement(
                TextReplacement(
                    sourcePattern = source.trim(),
                    replacementText = replacement,
                    caseSensitive = caseSensitive,
                    enabled = true
                )
            )
        }
    }

    fun toggleTextReplacement(id: Long, enabled: Boolean) {
        viewModelScope.launch { repository.toggleTextReplacement(id, enabled) }
    }

    fun deleteTextReplacement(id: Long) {
        viewModelScope.launch { repository.deleteTextReplacement(id) }
    }

    fun exportBackup(targetUri: Uri, options: BackupOptions = BackupOptions()) {
        viewModelScope.launch {
            repository.exportBackup(targetUri, options, preferencesStore)
                .onSuccess { count ->
                    feedbackState.update { it.copy(message = "Đã xuất sao lưu $count sách thành công.") }
                }
                .onFailure { err ->
                    feedbackState.update { it.copy(message = "Xuất sao lưu thất bại: ${err.message}") }
                }
        }
    }

    fun importBackup(sourceUri: Uri) {
        viewModelScope.launch {
            repository.importBackup(sourceUri, preferencesStore)
                .onSuccess { summary -> feedbackState.update { it.copy(message = summary) } }
                .onFailure { err ->
                    feedbackState.update { it.copy(message = "Khôi phục thất bại: ${err.message}") }
                }
        }
    }

    fun exportBackupToDrive() {
        viewModelScope.launch {
            feedbackState.update { it.copy(isBusy = true, busyLabel = "Đang đồng bộ sao lưu lên Drive...") }
            val jsonRes = repository.exportBackupToJson(BackupOptions(), preferencesStore)
            if (jsonRes.isFailure) {
                feedbackState.update { it.copy(isBusy = false, busyLabel = null, message = jsonRes.exceptionOrNull()?.message) }
                return@launch
            }
            val (json, count) = jsonRes.getOrThrow()
            GoogleDriveClient.uploadBackupJson(json, driveStore)
                .onSuccess {
                    feedbackState.update {
                        it.copy(
                            isBusy = false,
                            busyLabel = null,
                            message = "Đã đồng bộ $count sách lên 'InkReader Backup' trên Google Drive."
                        )
                    }
                }
                .onFailure { err ->
                    feedbackState.update { it.copy(isBusy = false, busyLabel = null, message = err.message) }
                }
        }
    }

    fun restoreBackupFromDrive() {
        viewModelScope.launch {
            feedbackState.update { it.copy(isBusy = true, busyLabel = "Đang tải sao lưu từ Drive...") }
            val dl = GoogleDriveClient.downloadBackupJsonFromDrive(driveStore)
            if (dl.isFailure) {
                feedbackState.update { it.copy(isBusy = false, busyLabel = null, message = dl.exceptionOrNull()?.message) }
                return@launch
            }
            repository.importBackupFromJson(dl.getOrThrow(), preferencesStore)
                .onSuccess { summary ->
                    feedbackState.update { it.copy(isBusy = false, busyLabel = null, message = summary) }
                }
                .onFailure { err ->
                    feedbackState.update { it.copy(isBusy = false, busyLabel = null, message = err.message) }
                }
        }
    }

    fun updateTheme(theme: EInkTheme) {
        viewModelScope.launch {
            preferencesStore.update { it.copy(theme = theme) }
        }
    }

    fun clearMessage() {
        feedbackState.update { it.copy(message = null, undoTrashBookId = null) }
    }

    private data class LibraryDataSnapshot(
        val activeBooks: List<Book>,
        val trashBooks: List<Book>,
        val shelves: List<Shelf>,
        val watchedFolders: List<WatchedFolder>,
        val textReplacements: List<TextReplacement>,
        val stats: ReadingStats
    )

    companion object {
        fun factory(
            context: Context,
            repository: BookRepository,
            preferencesStore: ReadingPreferencesStore,
            driveStore: DrivePreferencesStore
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return LibraryViewModel(context.applicationContext, repository, preferencesStore, driveStore) as T
            }
        }
    }
}
