package com.inkreader.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.inkreader.app.data.preferences.ReadingPreferencesStore
import com.inkreader.app.data.repository.BookRepository
import com.inkreader.app.domain.model.Book
import com.inkreader.app.domain.model.BookContent
import com.inkreader.app.domain.model.Bookmark
import com.inkreader.app.domain.model.Highlight
import com.inkreader.app.domain.model.HighlightColor
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.domain.model.SearchResult
import com.inkreader.app.domain.model.TextReplacement
import com.inkreader.app.stylus.InkStroke
import com.inkreader.app.stylus.StylusTool
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TextSelection(
    val text: String,
    val progressInUnit: Float
)

data class ReaderUiState(
    val isLoading: Boolean = true,
    val book: Book? = null,
    val content: BookContent? = null,
    val currentUnitIndex: Int = 0,
    val progressInUnit: Float = 0f,
    val jumpSeq: Long = 0L,
    val bookmarks: List<Bookmark> = emptyList(),
    val highlights: List<Highlight> = emptyList(),
    val activeSelection: TextSelection? = null,
    val editingHighlight: Highlight? = null,
    val searchQuery: String = "",
    val searchResults: List<SearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val showChrome: Boolean = false,
    val error: String? = null,
    val textReplacements: List<TextReplacement> = emptyList(),
    val activeStylusTool: StylusTool = StylusTool.PEN,
    val pageInkStrokes: List<InkStroke> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModel(
    private val bookId: String,
    private val repository: BookRepository,
    private val preferencesStore: ReadingPreferencesStore
) : ViewModel() {

    private val isLoading = MutableStateFlow(true)
    private val bookFlow = MutableStateFlow<Book?>(null)
    private val contentFlow = MutableStateFlow<BookContent?>(null)
    private val currentUnitIndex = MutableStateFlow(0)
    private val progressInUnit = MutableStateFlow(0f)
    private val jumpSeq = MutableStateFlow(0L)
    private val activeSelection = MutableStateFlow<TextSelection?>(null)
    private val editingHighlight = MutableStateFlow<Highlight?>(null)
    private val searchQuery = MutableStateFlow("")
    private val searchResults = MutableStateFlow<List<SearchResult>>(emptyList())
    private val isSearching = MutableStateFlow(false)
    private val showChrome = MutableStateFlow(false)
    private val errorFlow = MutableStateFlow<String?>(null)
    private val activeStylusTool = MutableStateFlow(StylusTool.PEN)
    private val currentPageKey = MutableStateFlow("ch_0_p_0")

    private var searchJob: Job? = null

    private val pageInkFlow = combine(currentUnitIndex, currentPageKey) { unit, key ->
        unit to key
    }.flatMapLatest { (unit, key) ->
        repository.observePageInk(bookId, unit, key)
    }

    private val stylusFlow = combine(activeStylusTool, pageInkFlow) { tool, strokes ->
        tool to strokes
    }

    private val baseFlow = combine(
        isLoading,
        bookFlow,
        contentFlow,
        currentUnitIndex,
        progressInUnit
    ) { loading, book, content, unit, prog ->
        BaseSnapshot(loading, book, content, unit, prog)
    }

    private val annotationsFlow = combine(
        jumpSeq,
        repository.observeBookmarks(bookId),
        repository.observeHighlights(bookId),
        activeSelection,
        editingHighlight
    ) { seq, bookmarks, highlights, sel, edit ->
        AnnotationSnapshot(seq, bookmarks, highlights, sel, edit)
    }

    private val searchFlow = combine(
        searchQuery,
        searchResults,
        isSearching,
        showChrome,
        errorFlow
    ) { q, res, busy, chrome, err ->
        SearchSnapshot(q, res, busy, chrome, err)
    }

    val uiState: StateFlow<ReaderUiState> = combine(
        baseFlow,
        annotationsFlow,
        searchFlow,
        repository.observeTextReplacements(),
        stylusFlow
    ) { base, ann, search, replacements, stylus ->
        ReaderUiState(
            isLoading = base.isLoading,
            book = base.book,
            content = base.content,
            currentUnitIndex = base.unit,
            progressInUnit = base.prog,
            jumpSeq = ann.jumpSeq,
            bookmarks = ann.bookmarks,
            highlights = ann.highlights,
            activeSelection = ann.activeSelection,
            editingHighlight = ann.editingHighlight,
            searchQuery = search.query,
            searchResults = search.results,
            isSearching = search.isSearching,
            showChrome = search.showChrome,
            error = search.error,
            textReplacements = replacements,
            activeStylusTool = stylus.first,
            pageInkStrokes = stylus.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ReaderUiState()
    )

    init {
        viewModelScope.launch {
            val book = repository.getBook(bookId)
            if (book == null) {
                errorFlow.value = "Không tìm thấy sách trong thư viện."
                isLoading.value = false
                return@launch
            }
            bookFlow.value = book
            currentUnitIndex.value = book.currentUnitIndex.coerceIn(0, (book.totalUnits - 1).coerceAtLeast(0))
            progressInUnit.value = book.progressInUnit.coerceIn(0f, 1f)

            repository.loadBookContent(book)
                .onSuccess { loaded ->
                    contentFlow.value = loaded
                    isLoading.value = false
                    // Warm SQLite FTS4 full-text index in background for instant offline search
                    launch {
                        runCatching { repository.ensureBookIndexedForFts(book, loaded) }
                    }
                }
                .onFailure { err ->
                    errorFlow.value = err.message ?: "Không mở được nội dung sách."
                    isLoading.value = false
                }
        }
    }

    fun setCurrentPageKey(pageKey: String) {
        if (pageKey.isNotBlank() && currentPageKey.value != pageKey) {
            currentPageKey.value = pageKey
        }
    }

    fun setStylusTool(tool: StylusTool) {
        activeStylusTool.value = tool
    }

    fun savePageInkStrokes(strokes: List<InkStroke>) {
        val unit = currentUnitIndex.value
        val key = currentPageKey.value
        viewModelScope.launch {
            repository.savePageInk(bookId, unit, key, strokes)
        }
    }

    fun undoLastInkStroke() {
        val current = uiState.value.pageInkStrokes
        if (current.isEmpty()) return
        savePageInkStrokes(current.dropLast(1))
    }

    fun clearCurrentPageInk() {
        val unit = currentUnitIndex.value
        val key = currentPageKey.value
        viewModelScope.launch {
            repository.clearPageInk(bookId, unit, key)
        }
    }

    fun toggleChrome() {
        showChrome.value = !showChrome.value
    }

    fun setChromeVisible(visible: Boolean) {
        showChrome.value = visible
    }

    fun jumpToUnit(unitIndex: Int, progress: Float = 0f) {
        val total = bookFlow.value?.totalUnits ?: 1
        val clampedUnit = unitIndex.coerceIn(0, (total - 1).coerceAtLeast(0))
        val clampedProgress = progress.coerceIn(0f, 1f)
        currentUnitIndex.value = clampedUnit
        progressInUnit.value = clampedProgress
        jumpSeq.value = jumpSeq.value + 1L
        activeSelection.value = null
        persistProgress(clampedUnit, clampedProgress, total)
    }

    fun updateProgress(unitIndex: Int, progress: Float) {
        val total = bookFlow.value?.totalUnits ?: 1
        val clampedUnit = unitIndex.coerceIn(0, (total - 1).coerceAtLeast(0))
        val clampedProgress = progress.coerceIn(0f, 1f)
        currentUnitIndex.value = clampedUnit
        progressInUnit.value = clampedProgress
        persistProgress(clampedUnit, clampedProgress, total)
    }

    fun onTextSelected(text: String, progress: Float) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        activeSelection.value = TextSelection(clean, progress.coerceIn(0f, 1f))
        showChrome.value = false
    }

    fun clearSelection() {
        activeSelection.value = null
    }

    fun saveQuickHighlight(color: HighlightColor) {
        val sel = activeSelection.value ?: return
        activeSelection.value = null
        viewModelScope.launch {
            repository.addHighlight(
                bookId = bookId,
                unitIndex = currentUnitIndex.value,
                progressInUnit = sel.progressInUnit,
                selectedText = sel.text,
                note = "",
                color = color
            )
        }
    }

    fun saveHighlightWithNote(selection: TextSelection, note: String, color: HighlightColor) {
        activeSelection.value = null
        viewModelScope.launch {
            repository.addHighlight(
                bookId = bookId,
                unitIndex = currentUnitIndex.value,
                progressInUnit = selection.progressInUnit,
                selectedText = selection.text,
                note = note,
                color = color
            )
        }
    }

    fun saveManualPageNote(note: String, color: HighlightColor) {
        val unit = currentUnitIndex.value
        viewModelScope.launch {
            repository.addHighlight(
                bookId = bookId,
                unitIndex = unit,
                progressInUnit = progressInUnit.value,
                selectedText = "Trang ${unit + 1}",
                note = note,
                color = color
            )
        }
    }

    fun openHighlightEditor(highlight: Highlight) {
        editingHighlight.value = highlight
    }

    fun openHighlightEditorById(highlightId: Long) {
        editingHighlight.value = uiState.value.highlights.firstOrNull { it.id == highlightId }
    }

    fun dismissHighlightEditor() {
        editingHighlight.value = null
    }

    fun updateEditingHighlight(note: String, color: HighlightColor) {
        val target = editingHighlight.value ?: return
        editingHighlight.value = null
        viewModelScope.launch {
            repository.updateHighlight(target.id, note, color)
        }
    }

    fun deleteHighlight(highlightId: Long) {
        if (editingHighlight.value?.id == highlightId) editingHighlight.value = null
        viewModelScope.launch {
            repository.deleteHighlight(highlightId)
        }
    }

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
        searchJob?.cancel()
        val content = contentFlow.value
        if (content == null || query.trim().length < 2) {
            searchResults.value = emptyList()
            isSearching.value = false
            return
        }
        searchJob = viewModelScope.launch {
            isSearching.value = true
            delay(180)
            searchResults.value = repository.searchInBook(content, query)
            isSearching.value = false
        }
    }

    fun addCurrentBookmark() {
        val content = contentFlow.value ?: return
        val unit = currentUnitIndex.value
        val label = when (content) {
            is BookContent.Reflowable -> content.chapters.getOrNull(unit)?.title ?: "Chương ${unit + 1}"
            is BookContent.Pdf -> "Trang ${unit + 1}"
        }
        viewModelScope.launch {
            repository.addBookmark(bookId, unit, progressInUnit.value, label)
        }
    }

    fun deleteBookmark(bookmarkId: Long) {
        viewModelScope.launch { repository.deleteBookmark(bookmarkId) }
    }

    fun updatePreferences(transform: (ReadingPreferences) -> ReadingPreferences) {
        viewModelScope.launch { preferencesStore.update(transform) }
    }

    fun recordReadingTime(deltaMs: Long) {
        if (deltaMs < 1_000L) return
        viewModelScope.launch { repository.addReadingTime(bookId, deltaMs) }
    }

    private fun persistProgress(unitIndex: Int, progress: Float, totalUnits: Int) {
        viewModelScope.launch {
            repository.saveProgress(bookId, unitIndex, progress, totalUnits)
        }
    }

    private data class BaseSnapshot(
        val isLoading: Boolean,
        val book: Book?,
        val content: BookContent?,
        val unit: Int,
        val prog: Float
    )

    private data class AnnotationSnapshot(
        val jumpSeq: Long,
        val bookmarks: List<Bookmark>,
        val highlights: List<Highlight>,
        val activeSelection: TextSelection?,
        val editingHighlight: Highlight?
    )

    private data class SearchSnapshot(
        val query: String,
        val results: List<SearchResult>,
        val isSearching: Boolean,
        val showChrome: Boolean,
        val error: String?
    )

    companion object {
        fun factory(
            bookId: String,
            repository: BookRepository,
            preferencesStore: ReadingPreferencesStore
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ReaderViewModel(bookId, repository, preferencesStore) as T
            }
        }
    }
}
