package com.inkreader.app.ui.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.inkreader.app.domain.model.BackupOptions
import com.inkreader.app.domain.model.Book
import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.domain.model.EInkTheme
import com.inkreader.app.domain.model.LibraryFilter
import com.inkreader.app.domain.model.LibrarySortOption
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.domain.model.ReadingStatus
import com.inkreader.app.ui.theme.AppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    preferences: ReadingPreferences,
    hasOAuthDrive: Boolean,
    onThemeChange: (EInkTheme) -> Unit,
    onOpenDrive: () -> Unit,
    onOpenBook: (String) -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showSortMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var showShelvesDialog by remember { mutableStateOf(false) }
    var showTrashDialog by remember { mutableStateOf(false) }
    var showFoldersDialog by remember { mutableStateOf(false) }
    var showReplacementsDialog by remember { mutableStateOf(false) }
    var showBackupStorageDialog by remember { mutableStateOf(false) }
    var showStatsDialog by remember { mutableStateOf(false) }
    var bookToRename by remember { mutableStateOf<Book?>(null) }
    var bookToAssignShelves by remember { mutableStateOf<Book?>(null) }

    LaunchedEffect(Unit) {
        viewModel.triggerAutoScanIfNeeded()
    }

    val openDocsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importBooks(uris)
    }

    val addFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) viewModel.addWatchedFolder(treeUri)
    }

    var pendingBackupOptions by remember { mutableStateOf(BackupOptions()) }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportBackup(uri, pendingBackupOptions)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importBackup(uri)
    }

    val storageSummary = Formatter.formatShortFileSize(context, state.stats.localStorageBytes)

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "InkReader E-Ink",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${state.allBooksCount} sách · Bộ nhớ sách: $storageSummary",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Button(
                            onClick = onOpenDrive,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(AppIcons.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Google Drive", maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = {
                                openDocsLauncher.launch(
                                    arrayOf(
                                        "application/epub+zip",
                                        "application/pdf",
                                        "application/vnd.amazon.ebook",
                                        "application/x-mobipocket-ebook",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("Tệp", maxLines = 1)
                        }

                        IconButton(onClick = { showSearchBar = !showSearchBar }) {
                            Icon(Icons.Default.Search, contentDescription = "Tìm sách")
                        }

                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Thêm tùy chọn")
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    leadingIcon = { Icon(AppIcons.ContrastRefresh, contentDescription = null) },
                                    text = { Text("Nền E-Ink: ${preferences.theme.label}") },
                                    onClick = {
                                        showOverflowMenu = false
                                        val next = EInkTheme.entries[(preferences.theme.ordinal + 1) % EInkTheme.entries.size]
                                        onThemeChange(next)
                                    }
                                )
                                DropdownMenuItem(
                                    leadingIcon = { Icon(Icons.Default.Check, contentDescription = null) },
                                    text = { Text(if (state.multiSelectMode) "Thoát chọn nhiều" else "Chọn nhiều sách") },
                                    onClick = {
                                        showOverflowMenu = false
                                        viewModel.toggleMultiSelectMode()
                                    }
                                )
                                DropdownMenuItem(
                                    leadingIcon = { Icon(AppIcons.Shelf, contentDescription = null) },
                                    text = { Text("Quản lý kệ sách") },
                                    onClick = {
                                        showOverflowMenu = false
                                        showShelvesDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    leadingIcon = { Icon(AppIcons.Folder, contentDescription = null) },
                                    text = { Text("Thư mục tự động quét") },
                                    onClick = {
                                        showOverflowMenu = false
                                        showFoldersDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    leadingIcon = { Icon(AppIcons.TuneText, contentDescription = null) },
                                    text = { Text("Từ điển thay thế chữ") },
                                    onClick = {
                                        showOverflowMenu = false
                                        showReplacementsDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    leadingIcon = { Icon(AppIcons.CloudUpload, contentDescription = null) },
                                    text = { Text("Sao lưu & Bộ nhớ thiết bị") },
                                    onClick = {
                                        showOverflowMenu = false
                                        showBackupStorageDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                    text = { Text("Thùng rác (${state.trashBooks.size})") },
                                    onClick = {
                                        showOverflowMenu = false
                                        showTrashDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                    text = { Text("Thống kê & Thiết bị") },
                                    onClick = {
                                        showOverflowMenu = false
                                        showStatsDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showSearchBar || state.searchQuery.isNotBlank()) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::onSearchQueryChanged,
                    placeholder = { Text("Tìm tên sách hoặc tác giả...") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = {
                            viewModel.onSearchQueryChanged("")
                            showSearchBar = false
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Xóa tìm")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Status filter & sort bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val statusItems = listOf(
                        LibraryFilter.ALL to "Tất cả",
                        LibraryFilter.READING to "Đang đọc",
                        LibraryFilter.WANT_TO_READ to "Muốn đọc",
                        LibraryFilter.COMPLETED to "Đã xong",
                        LibraryFilter.FAVORITE to "Yêu thích",
                        LibraryFilter.ON_DRIVE to "Từ Drive"
                    )
                    items(statusItems) { (filter, label) ->
                        EInkFilterTag(
                            label = label,
                            selected = state.statusFilter == filter && state.selectedShelfId == null,
                            onClick = {
                                viewModel.onShelfFilterChanged(null)
                                viewModel.onStatusFilterChanged(filter)
                            }
                        )
                    }
                    items(state.shelves, key = { it.id }) { shelf ->
                        EInkFilterTag(
                            label = "${shelf.name} (${state.shelfCounts[shelf.id] ?: 0})",
                            selected = state.selectedShelfId == shelf.id,
                            onClick = { viewModel.onShelfFilterChanged(shelf.id) }
                        )
                    }
                }

                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(AppIcons.Sort, contentDescription = "Sắp xếp")
                    }
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        LibrarySortOption.entries.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(if (opt == state.sortOption) "✓ ${opt.label}" else opt.label) },
                                onClick = {
                                    viewModel.onSortOptionChanged(opt)
                                    showSortMenu = false
                                }
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (state.selectedFormat == null) "✓ Mọi định dạng" else "Mọi định dạng") },
                            onClick = { viewModel.onFormatFilterChanged(null); showSortMenu = false }
                        )
                        BookFormat.entries.forEach { fmt ->
                            DropdownMenuItem(
                                text = { Text(if (state.selectedFormat == fmt) "✓ Chỉ ${fmt.displayLabel}" else "Chỉ ${fmt.displayLabel}") },
                                onClick = { viewModel.onFormatFilterChanged(fmt); showSortMenu = false }
                            )
                        }
                    }
                }
            }

            // Multi-select batch action strip
            if (state.multiSelectMode) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Đã chọn: ${state.selectedBookIds.size}", fontWeight = FontWeight.Bold)
                        Row {
                            TextButton(onClick = viewModel::selectAllVisibleBooks) { Text("Tất cả") }
                            TextButton(
                                enabled = state.selectedBookIds.isNotEmpty(),
                                onClick = { viewModel.batchSetStatus(ReadingStatus.COMPLETED) }
                            ) { Text("Đã xong") }
                            TextButton(
                                enabled = state.selectedBookIds.isNotEmpty(),
                                onClick = viewModel::batchMoveToTrash
                            ) { Text("Xóa") }
                            TextButton(onClick = viewModel::clearSelection) { Text("Đóng") }
                        }
                    }
                }
            }

            // Busy / feedback banner (static high-contrast, zero spinner blink)
            val notice = state.busyLabel ?: state.message
            notice?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        state.undoTrashBookId?.let { id ->
                            TextButton(onClick = { viewModel.restoreFromTrash(id) }) { Text("Hoàn tác") }
                        }
                        if (!state.isBusy) {
                            TextButton(onClick = viewModel::clearMessage) { Text("Đóng") }
                        }
                    }
                }
            }

            // Book list or empty state
            if (state.books.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(AppIcons.BookOpen, contentDescription = null, modifier = Modifier.size(44.dp))
                        Text(
                            text = if (state.allBooksCount == 0) "Thư viện E-Ink đang trống" else "Không có sách khớp bộ lọc",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Bấm 'Google Drive' để tải sách EPUB / PDF / AZW3 từ Drive vào AINOTE Air 2, hoặc bấm '+ Tệp' để nhập từ máy.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onOpenDrive) { Text("Mở Google Drive") }
                            OutlinedButton(
                                onClick = {
                                    openDocsLauncher.launch(
                                        arrayOf(
                                            "application/epub+zip",
                                            "application/pdf",
                                            "application/vnd.amazon.ebook",
                                            "application/x-mobipocket-ebook",
                                            "application/octet-stream",
                                            "*/*"
                                        )
                                    )
                                },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) { Text("Chọn tệp từ máy") }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = preferences.quickBarSafePaddingDp.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.books, key = { it.id }) { book ->
                        EInkBookCard(
                            book = book,
                            multiSelectMode = state.multiSelectMode,
                            selected = book.id in state.selectedBookIds,
                            sizeText = if (book.fileSizeBytes > 0L) Formatter.formatShortFileSize(context, book.fileSizeBytes) else "",
                            onClick = {
                                if (state.multiSelectMode) {
                                    viewModel.toggleBookSelection(book.id)
                                } else if (book.isDownloadedLocal) {
                                    onOpenBook(book.id)
                                } else {
                                    viewModel.redownloadDriveBook(book, onReadyToRead = onOpenBook)
                                }
                            },
                            onLongClick = { viewModel.toggleBookSelection(book.id) },
                            onToggleFavorite = { viewModel.toggleFavorite(book) },
                            onRename = { bookToRename = book },
                            onAssignShelves = { bookToAssignShelves = book },
                            onSetStatus = { status -> viewModel.setReadingStatus(book.id, status) },
                            onFreeStorage = { viewModel.freeLocalStorageForDriveBook(book) },
                            onRedownloadFromDrive = { viewModel.redownloadDriveBook(book, onReadyToRead = null) },
                            onMoveToTrash = { viewModel.moveToTrash(book) }
                        )
                    }
                }
            }
        }
    }

    bookToRename?.let { book ->
        RenameBookDialog(
            book = book,
            onDismiss = { bookToRename = null },
            onSave = { title, author ->
                viewModel.renameBook(book.id, title, author)
                bookToRename = null
            }
        )
    }

    bookToAssignShelves?.let { book ->
        AssignShelvesDialog(
            book = book,
            shelves = state.shelves,
            onDismiss = { bookToAssignShelves = null },
            onSave = { ids ->
                viewModel.setBookShelves(book.id, ids)
                bookToAssignShelves = null
            },
            onCreateShelf = viewModel::createShelf
        )
    }

    if (showShelvesDialog) {
        ManageShelvesDialog(
            shelves = state.shelves,
            shelfCounts = state.shelfCounts,
            onCreateShelf = viewModel::createShelf,
            onRenameShelf = viewModel::renameShelf,
            onDeleteShelf = viewModel::deleteShelf,
            onDismiss = { showShelvesDialog = false }
        )
    }

    if (showTrashDialog) {
        TrashDialog(
            trashBooks = state.trashBooks,
            onRestore = viewModel::restoreFromTrash,
            onDeletePermanently = viewModel::deletePermanently,
            onEmptyTrash = viewModel::emptyTrash,
            onDismiss = { showTrashDialog = false }
        )
    }

    if (showFoldersDialog) {
        WatchedFoldersDialog(
            folders = state.watchedFolders,
            onAddFolder = { addFolderLauncher.launch(null) },
            onRemoveFolder = viewModel::removeWatchedFolder,
            onScanNow = viewModel::scanWatchedFoldersNow,
            onDismiss = { showFoldersDialog = false }
        )
    }

    if (showReplacementsDialog) {
        TextReplacementDialog(
            rules = state.textReplacements,
            onAddRule = viewModel::saveTextReplacement,
            onToggleRule = viewModel::toggleTextReplacement,
            onDeleteRule = viewModel::deleteTextReplacement,
            onDismiss = { showReplacementsDialog = false }
        )
    }

    if (showBackupStorageDialog) {
        BackupAndStorageDialog(
            stats = state.stats,
            hasOAuthDrive = hasOAuthDrive,
            onExportLocal = { opts ->
                pendingBackupOptions = opts
                showBackupStorageDialog = false
                exportBackupLauncher.launch("inkreader-backup.json")
            },
            onImportLocal = {
                showBackupStorageDialog = false
                importBackupLauncher.launch(arrayOf("application/json", "*/*"))
            },
            onSyncToDrive = {
                showBackupStorageDialog = false
                viewModel.exportBackupToDrive()
            },
            onRestoreFromDrive = {
                showBackupStorageDialog = false
                viewModel.restoreBackupFromDrive()
            },
            onClearCaches = {
                viewModel.clearTempCaches()
                showBackupStorageDialog = false
            },
            onDismiss = { showBackupStorageDialog = false }
        )
    }

    if (showStatsDialog) {
        StatsAndDeviceDialog(stats = state.stats, onDismiss = { showStatsDialog = false })
    }
}

@Composable
private fun EInkFilterTag(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun EInkBookCard(
    book: Book,
    multiSelectMode: Boolean,
    selected: Boolean,
    sizeText: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: () -> Unit,
    onAssignShelves: () -> Unit,
    onSetStatus: (ReadingStatus) -> Unit,
    onFreeStorage: () -> Unit,
    onRedownloadFromDrive: () -> Unit,
    onMoveToTrash: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    val grayscaleFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    }
    val coverBitmap by produceState<Bitmap?>(initialValue = null, book.coverPath, book.isDownloadedLocal) {
        value = withContext(Dispatchers.IO) {
            val p = book.coverPath
            if (p != null && book.isDownloadedLocal && File(p).exists()) {
                runCatching { BitmapFactory.decodeFile(p) }.getOrNull()
            } else null
        }
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (multiSelectMode) {
                Checkbox(checked = selected, onCheckedChange = { onLongClick() })
                Spacer(Modifier.width(4.dp))
            }

            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(74.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap!!.asImageBitmap(),
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        colorFilter = grayscaleFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = book.format.displayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = book.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val pct = (book.overallProgress * 100f).toInt().coerceIn(0, 100)
                // Crisp E-Ink solid-bar progress track (zero shimmer / animation)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(book.overallProgress.coerceIn(0f, 1f))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }

                val badges = buildList {
                    add(book.format.displayLabel)
                    add("$pct%")
                    add(book.readingStatus.label)
                    if (sizeText.isNotBlank()) add(sizeText)
                    if (!book.driveFileId.isNullOrBlank()) {
                        add(if (book.isDownloadedLocal) "Drive" else "Chưa tải trên máy")
                    }
                }.joinToString(" · ")
                Text(
                    text = badges,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (book.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Yêu thích"
                )
            }

            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Tùy chọn sách")
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    if (!book.isDownloadedLocal && !book.driveFileId.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { Text("Tải lại từ Drive") },
                            onClick = { showMenu = false; onRedownloadFromDrive() }
                        )
                    } else if (book.isDownloadedLocal && !book.driveFileId.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { Text("Gỡ tệp khỏi máy (tiết kiệm MB)") },
                            onClick = { showMenu = false; onFreeStorage() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Sửa tên / tác giả") },
                        onClick = { showMenu = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("Xếp vào kệ sách") },
                        onClick = { showMenu = false; onAssignShelves() }
                    )
                    ReadingStatus.entries.forEach { st ->
                        DropdownMenuItem(
                            text = { Text(if (book.readingStatus == st) "✓ ${st.label}" else st.label) },
                            onClick = { showMenu = false; onSetStatus(st) }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Chuyển vào thùng rác") },
                        onClick = { showMenu = false; onMoveToTrash() }
                    )
                }
            }
        }
    }
}
