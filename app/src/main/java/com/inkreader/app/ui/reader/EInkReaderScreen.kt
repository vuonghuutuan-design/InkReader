package com.inkreader.app.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.BatteryManager
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.inkreader.app.domain.model.BookContent
import com.inkreader.app.domain.model.Bookmark
import com.inkreader.app.domain.model.Highlight
import com.inkreader.app.domain.model.HighlightColor
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.domain.model.SearchResult
import com.inkreader.app.domain.model.TocItem
import com.inkreader.app.stylus.StylusTool
import com.inkreader.app.ui.theme.AppIcons
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun EInkReaderScreen(
    viewModel: ReaderViewModel,
    preferences: ReadingPreferences,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showTocDialog by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showDisplayDialog by remember { mutableStateOf(false) }
    var pendingNewNoteSelection by remember { mutableStateOf<TextSelection?>(null) }
    var showManualPageNoteDialog by remember { mutableStateOf(false) }

    var chapterPage1Based by remember { mutableIntStateOf(1) }
    var chapterTotalPages by remember { mutableIntStateOf(1) }
    var externalPageNavSeq by remember { mutableIntStateOf(0) }
    var externalPageNavDir by remember { mutableIntStateOf(1) }

    // E-Ink anti-ghosting refresh state
    var turnsSinceRefresh by remember { mutableIntStateOf(0) }
    var refreshPulseSeq by remember { mutableIntStateOf(0) }
    var flashColor by remember { mutableStateOf<Color?>(null) }

    val triggerEInkRefresh = {
        turnsSinceRefresh = 0
        refreshPulseSeq += 1
    }

    val onPageTurned: () -> Unit = {
        val interval = preferences.fullRefreshEveryPages
        if (interval > 0) {
            turnsSinceRefresh += 1
            if (turnsSinceRefresh >= interval) {
                triggerEInkRefresh()
            }
        }
    }

    LaunchedEffect(refreshPulseSeq) {
        if (refreshPulseSeq > 0) {
            flashColor = Color.Black
            delay(65L)
            flashColor = Color.White
            delay(65L)
            flashColor = null
        }
    }

    var batteryPct by remember { mutableIntStateOf(readBatteryPercent(context)) }
    var clockLabel by remember { mutableStateOf(formatClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockLabel = formatClock()
            batteryPct = readBatteryPercent(context)
            delay(30_000L)
        }
    }

    val view = LocalView.current
    val anyDialogOpen = showTocDialog || showSearchDialog || showDisplayDialog ||
        pendingNewNoteSelection != null || showManualPageNoteDialog || state.editingHighlight != null
    val shouldHideSystemBars = preferences.immersiveMode && !state.showChrome && !anyDialogOpen

    LaunchedEffect(shouldHideSystemBars, view) {
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (shouldHideSystemBars) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
    }

    DisposableEffect(view) {
        onDispose {
            val window = view.context.findActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, viewModel) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var segmentStartMs = SystemClock.elapsedRealtime()
            try {
                while (true) {
                    delay(15_000L)
                    val now = SystemClock.elapsedRealtime()
                    val delta = now - segmentStartMs
                    if (delta >= 1_000L) {
                        viewModel.recordReadingTime(delta)
                        segmentStartMs = now
                    }
                }
            } finally {
                val delta = SystemClock.elapsedRealtime() - segmentStartMs
                if (delta >= 1_000L) viewModel.recordReadingTime(delta)
            }
        }
    }

    val contentInsets = if (preferences.immersiveMode) {
        WindowInsets.displayCutout.only(WindowInsetsSides.Top)
    } else {
        WindowInsets.displayCutout.union(WindowInsets.statusBars).union(WindowInsets.navigationBars)
    }
    val overlayInsets = WindowInsets.displayCutout.union(WindowInsets.statusBars).union(WindowInsets.navigationBars)

    val bgColor = Color(android.graphics.Color.parseColor(preferences.theme.backgroundHex))
    val fgColor = Color(android.graphics.Color.parseColor(preferences.theme.textHex))
    val borderColor = Color(android.graphics.Color.parseColor(preferences.theme.borderHex))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        when {
            state.isLoading -> {
                Text(
                    text = "Đang mở sách...",
                    color = fgColor,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            state.error != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(state.error.orEmpty(), color = fgColor, fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = onBack, border = BorderStroke(1.dp, borderColor)) {
                        Text("Quay lại thư viện", color = fgColor)
                    }
                }
            }

            state.content != null -> {
                val content = state.content!!
                val totalUnits = (state.book?.totalUnits ?: 1).coerceAtLeast(1)
                val chapterHighlights = remember(state.highlights, state.currentUnitIndex) {
                    state.highlights.filter { it.unitIndex == state.currentUnitIndex }
                }
                val unitTitle = when (content) {
                    is BookContent.Pdf -> "Trang ${state.currentUnitIndex + 1}/$totalUnits"
                    is BookContent.Reflowable -> content.chapters.getOrNull(state.currentUnitIndex)?.title
                        ?: "Chương ${state.currentUnitIndex + 1}"
                }
                val overallPct = (((state.currentUnitIndex + state.progressInUnit) / totalUnits.toFloat()) * 100f)
                    .coerceIn(0f, 100f)

                val safeBottomDp = preferences.quickBarSafePaddingDp.dp

                LaunchedEffect(content, state.currentUnitIndex) {
                    if (content is BookContent.Pdf) {
                        viewModel.setCurrentPageKey("pdf_${state.currentUnitIndex}")
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(contentInsets)
                ) {
                    // Strictly isolated reading canvas (for partial-refresh friendly updates on E-Ink)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        when (content) {
                            is BookContent.Reflowable -> EInkBookView(
                                content = content,
                                chapterIndex = state.currentUnitIndex,
                                initialProgressInChapter = state.progressInUnit,
                                jumpSeq = state.jumpSeq,
                                chapterHighlights = chapterHighlights,
                                preferences = preferences,
                                onProgressChanged = { chIdx, ratio -> viewModel.updateProgress(chIdx, ratio) },
                                onNavigateChapter = { target, startAtEnd ->
                                    viewModel.jumpToUnit(target, if (startAtEnd) 1f else 0f)
                                },
                                onSelectionChanged = viewModel::onTextSelected,
                                onHighlightTapped = viewModel::openHighlightEditorById,
                                onPageTurned = onPageTurned,
                                onCenterTap = viewModel::toggleChrome,
                                textReplacements = state.textReplacements,
                                externalPageNavSeq = externalPageNavSeq,
                                externalPageNavDir = externalPageNavDir,
                                onPageStatusChanged = { p, total ->
                                    chapterPage1Based = p
                                    chapterTotalPages = total
                                },
                                onPageKeyChanged = viewModel::setCurrentPageKey,
                                modifier = Modifier.fillMaxSize()
                            )

                            is BookContent.Pdf -> PdfEInkView(
                                content = content,
                                pageIndex = state.currentUnitIndex,
                                preferences = preferences,
                                onPageChanged = { newPage -> viewModel.updateProgress(newPage, 0f) },
                                onPageTurned = onPageTurned,
                                onCenterTap = viewModel::toggleChrome,
                                externalPageNavSeq = externalPageNavSeq,
                                externalPageNavDir = externalPageNavDir,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Transparent EMR Stylus overlay with Palm Rejection, Eraser flip, Side button & dirty-rect invalidation
                        if (preferences.emrStylusEnabled) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    EmrStylusOverlayView(ctx).apply {
                                        activeTool = state.activeStylusTool
                                        isDarkTheme = preferences.theme.isDark
                                        setPersistedStrokes(state.pageInkStrokes)
                                    }
                                },
                                update = { overlay ->
                                    overlay.activeTool = state.activeStylusTool
                                    overlay.isDarkTheme = preferences.theme.isDark
                                    overlay.setPersistedStrokes(state.pageInkStrokes)
                                    overlay.onStrokesChanged = viewModel::savePageInkStrokes
                                    overlay.onToolToggledBySideButton = viewModel::setStylusTool
                                }
                            )
                        }
                    }

                    if (preferences.showFooterStatus) {
                        HorizontalDivider(thickness = 1.dp, color = borderColor)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bgColor)
                                .padding(horizontal = 14.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = unitTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = fgColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            val stylusMeta = if (preferences.emrStylusEnabled) {
                                "${state.activeStylusTool.label} · "
                            } else ""
                            val pageMeta = if (content is BookContent.Reflowable) {
                                "Tr.$chapterPage1Based/$chapterTotalPages · ${"%.0f".format(overallPct)}%"
                            } else {
                                "Tr.${state.currentUnitIndex + 1}/$totalUnits · ${"%.0f".format(overallPct)}%"
                            }
                            val sysMeta = if (batteryPct in 0..100) "$clockLabel · ${batteryPct}%" else clockLabel
                            Text(
                                text = "$stylusMeta$pageMeta · $sysMeta",
                                style = MaterialTheme.typography.labelSmall,
                                color = fgColor,
                                maxLines = 1
                            )
                        }
                    }

                    // Safe bottom buffer preventing accidental OS Quick Bar gestures on iFLYTEK AINOTE Air 2
                    if (safeBottomDp > 0.dp) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(safeBottomDp)
                                .background(bgColor)
                        )
                    }
                }

                // Zero-animation Top & Bottom E-Ink Chrome Bar (strictly separated from central canvas)
                if (state.showChrome) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.5.dp, borderColor),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .windowInsetsPadding(overlayInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = onBack) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = state.book?.title.orEmpty(),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = unitTitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = triggerEInkRefresh) {
                                    Icon(AppIcons.ContrastRefresh, contentDescription = "Làm mới E-Ink")
                                }
                                IconButton(onClick = { showSearchDialog = true }) {
                                    Icon(Icons.Default.Search, contentDescription = "Tìm trong sách")
                                }
                                IconButton(onClick = viewModel::addCurrentBookmark) {
                                    Icon(AppIcons.BookmarkAdd, contentDescription = "Đánh dấu")
                                }
                                if (content is BookContent.Pdf) {
                                    IconButton(onClick = { showManualPageNoteDialog = true }) {
                                        Icon(AppIcons.NoteAdd, contentDescription = "Ghi chú trang")
                                    }
                                }
                                IconButton(onClick = { showTocDialog = true }) {
                                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Mục lục & ghi chú")
                                }
                                IconButton(onClick = { showDisplayDialog = true }) {
                                    Icon(Icons.Default.Settings, contentDescription = "Cài đặt E-Ink")
                                }
                            }

                            if (preferences.emrStylusEnabled) {
                                HorizontalDivider(thickness = 1.dp, color = borderColor)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "EMR:",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    StylusTool.entries.forEach { tool ->
                                        val selected = state.activeStylusTool == tool
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, borderColor),
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                            modifier = Modifier.clickable { viewModel.setStylusTool(tool) }
                                        ) {
                                            Text(
                                                text = tool.label,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                    if (state.pageInkStrokes.isNotEmpty()) {
                                        Spacer(Modifier.width(4.dp))
                                        OutlinedButton(
                                            onClick = viewModel::undoLastInkStroke,
                                            border = BorderStroke(1.dp, borderColor)
                                        ) {
                                            Text("Hoàn tác (${state.pageInkStrokes.size})", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = viewModel::clearCurrentPageInk,
                                            border = BorderStroke(1.dp, borderColor)
                                        ) {
                                            Text("Xóa mực trang", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.5.dp, borderColor),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .windowInsetsPadding(overlayInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                            .padding(bottom = safeBottomDp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (totalUnits > 1) {
                                Slider(
                                    value = state.currentUnitIndex.toFloat(),
                                    onValueChange = { v -> viewModel.jumpToUnit(v.roundToInt(), 0f) },
                                    valueRange = 0f..(totalUnits - 1).toFloat(),
                                    modifier = Modifier.height(26.dp)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        externalPageNavDir = -1
                                        externalPageNavSeq++
                                    },
                                    border = BorderStroke(1.dp, borderColor)
                                ) { Text("← Trước") }

                                Text(
                                    text = if (content is BookContent.Reflowable) {
                                        "Chương ${state.currentUnitIndex + 1}/$totalUnits · Tr.$chapterPage1Based/$chapterTotalPages"
                                    } else {
                                        "Trang ${state.currentUnitIndex + 1}/$totalUnits"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )

                                OutlinedButton(
                                    onClick = {
                                        externalPageNavDir = 1
                                        externalPageNavSeq++
                                    },
                                    border = BorderStroke(1.dp, borderColor)
                                ) { Text("Sau →") }
                            }
                        }
                    }
                }

                // Touch/Stylus selection quick highlight strip (safely above AINOTE Quick Bar)
                state.activeSelection?.let { selection ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.5.dp, borderColor),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(overlayInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                            .padding(bottom = safeBottomDp + 16.dp, start = 14.dp, end = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HighlightColor.entries.forEach { c ->
                                OutlinedButton(
                                    onClick = { viewModel.saveQuickHighlight(c) },
                                    border = BorderStroke(1.dp, borderColor)
                                ) {
                                    Text(c.einkBadge, fontWeight = FontWeight.Bold)
                                }
                            }
                            Button(onClick = { pendingNewNoteSelection = selection }) {
                                Text("Ghi chú")
                            }
                            IconButton(onClick = viewModel::clearSelection) {
                                Icon(Icons.Default.Close, contentDescription = "Đóng")
                            }
                        }
                    }
                }
            }
        }

        // Full-screen black-white pulse for Carta 1200 anti-ghosting refresh
        flashColor?.let { c ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(c)
            )
        }
    }

    if (showTocDialog && state.content != null) {
        TocBookmarksHighlightsDialog(
            toc = state.content!!.tocItems(),
            bookmarks = state.bookmarks,
            highlights = state.highlights,
            currentUnitIndex = state.currentUnitIndex,
            onSelectToc = { item ->
                viewModel.jumpToUnit(item.unitIndex, 0f)
                showTocDialog = false
                viewModel.setChromeVisible(false)
            },
            onSelectBookmark = { bm ->
                viewModel.jumpToUnit(bm.unitIndex, bm.progressInUnit)
                showTocDialog = false
                viewModel.setChromeVisible(false)
            },
            onDeleteBookmark = viewModel::deleteBookmark,
            onSelectHighlight = { hl ->
                viewModel.jumpToUnit(hl.unitIndex, hl.progressInUnit)
                showTocDialog = false
                viewModel.setChromeVisible(false)
            },
            onEditHighlight = viewModel::openHighlightEditor,
            onDeleteHighlight = viewModel::deleteHighlight,
            onDismiss = { showTocDialog = false }
        )
    }

    if (showSearchDialog && state.content != null) {
        SearchInBookDialog(
            isPdf = state.content is BookContent.Pdf,
            query = state.searchQuery,
            results = state.searchResults,
            isSearching = state.isSearching,
            onQueryChange = viewModel::onSearchQueryChanged,
            onSelectResult = { res ->
                viewModel.jumpToUnit(res.unitIndex, res.progressInUnit)
                showSearchDialog = false
                viewModel.setChromeVisible(false)
            },
            onDismiss = { showSearchDialog = false }
        )
    }

    if (showDisplayDialog) {
        DisplaySettingsDialog(
            preferences = preferences,
            isReflowable = state.content is BookContent.Reflowable,
            onUpdate = viewModel::updatePreferences,
            onManualRefreshEInk = triggerEInkRefresh,
            onDismiss = { showDisplayDialog = false }
        )
    }

    pendingNewNoteSelection?.let { sel ->
        HighlightNoteDialog(
            title = "Ghi chú đoạn văn",
            previewText = sel.text,
            initialNote = "",
            initialColor = HighlightColor.YELLOW,
            showDelete = false,
            onDismiss = {
                pendingNewNoteSelection = null
                viewModel.clearSelection()
            },
            onSave = { note, color ->
                pendingNewNoteSelection = null
                viewModel.saveHighlightWithNote(sel, note, color)
            },
            onDelete = {}
        )
    }

    if (showManualPageNoteDialog) {
        HighlightNoteDialog(
            title = "Ghi chú trang ${state.currentUnitIndex + 1}",
            previewText = "Trang ${state.currentUnitIndex + 1}",
            initialNote = "",
            initialColor = HighlightColor.BLUE,
            showDelete = false,
            onDismiss = { showManualPageNoteDialog = false },
            onSave = { note, color ->
                showManualPageNoteDialog = false
                viewModel.saveManualPageNote(note, color)
            },
            onDelete = {}
        )
    }

    state.editingHighlight?.let { hl ->
        HighlightNoteDialog(
            title = "Sửa ghi chú",
            previewText = hl.selectedText,
            initialNote = hl.note,
            initialColor = hl.color,
            showDelete = true,
            onDismiss = viewModel::dismissHighlightEditor,
            onSave = { note, color -> viewModel.updateEditingHighlight(note, color) },
            onDelete = { viewModel.deleteHighlight(hl.id) }
        )
    }
}

private fun BookContent.tocItems(): List<TocItem> = when (this) {
    is BookContent.Reflowable -> toc
    is BookContent.Pdf -> toc
}

private fun readBatteryPercent(context: Context): Int {
    return runCatching {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    }.getOrDefault(-1)
}

private fun formatClock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun TocBookmarksHighlightsDialog(
    toc: List<TocItem>,
    bookmarks: List<Bookmark>,
    highlights: List<Highlight>,
    currentUnitIndex: Int,
    onSelectToc: (TocItem) -> Unit,
    onSelectBookmark: (Bookmark) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onSelectHighlight: (Highlight) -> Unit,
    onEditHighlight: (Highlight) -> Unit,
    onDeleteHighlight: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Mục lục (${toc.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Dấu (${bookmarks.size})") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Ghi chú (${highlights.size})") })
            }
        },
        text = {
            when (tab) {
                0 -> LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    items(toc) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectToc(item) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = item.title,
                                fontWeight = if (item.unitIndex == currentUnitIndex) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text("${item.unitIndex + 1}", style = MaterialTheme.typography.labelSmall)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                1 -> LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    items(bookmarks, key = { it.id }) { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectBookmark(bm) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(bm.label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Xóa")
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                else -> LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    items(highlights, key = { it.id }) { hl ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectHighlight(hl) }
                                .padding(vertical = 6.dp)
                        ) {
                            Text(
                                text = "${hl.color.einkBadge} ${hl.selectedText}",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Medium
                            )
                            if (hl.note.isNotBlank()) {
                                Text(hl.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row {
                                IconButton(onClick = { onEditHighlight(hl) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "Sửa", modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onDeleteHighlight(hl.id) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "Xóa", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}

@Composable
private fun SearchInBookDialog(
    isPdf: Boolean,
    query: String,
    results: List<SearchResult>,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectResult: (SearchResult) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Tìm trong sách", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isPdf) {
                    Text("File PDF hiển thị theo trang ảnh gốc. Dùng Mục lục hoặc thanh trượt để nhảy nhanh tới trang.", style = MaterialTheme.typography.bodySmall)
                } else {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        placeholder = { Text("Nhập từ khóa (từ 2 ký tự)...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isSearching) {
                        Text("Đang tìm...", style = MaterialTheme.typography.labelSmall)
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(results) { res ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectResult(res) }
                                    .padding(vertical = 6.dp)
                            ) {
                                Text(res.chapterTitle, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Text(res.snippet, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}

@Composable
private fun HighlightNoteDialog(
    title: String,
    previewText: String,
    initialNote: String,
    initialColor: HighlightColor,
    showDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (note: String, color: HighlightColor) -> Unit,
    onDelete: () -> Unit
) {
    var note by remember(initialNote) { mutableStateOf(initialNote) }
    var color by remember(initialColor) { mutableStateOf(initialColor) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = previewText,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
                        .padding(8.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HighlightColor.entries.forEach { c ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(if (color == c) 2.dp else 1.dp, MaterialTheme.colorScheme.outline),
                            color = if (color == c) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.clickable { color = c }
                        ) {
                            Text(
                                text = c.einkBadge,
                                color = if (color == c) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = { Text("Nhập ghi chú của bạn...") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(note, color) }) { Text("Lưu") }
        },
        dismissButton = {
            Row {
                if (showDelete) {
                    TextButton(onClick = onDelete) { Text("Xóa") }
                }
                TextButton(onClick = onDismiss) { Text("Hủy") }
            }
        }
    )
}
