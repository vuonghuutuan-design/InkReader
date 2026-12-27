package com.inkreader.app.drive

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.inkreader.app.data.preferences.ReadingPreferencesStore
import com.inkreader.app.data.repository.BookRepository
import com.inkreader.app.domain.model.BackupOptions
import com.inkreader.app.domain.model.Book
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class DriveBreadcrumb(
    val folderId: String?,
    val title: String
)

data class DriveUiState(
    val config: DriveConnectionConfig = DriveConnectionConfig(),
    val linkInput: String = "",
    val searchQuery: String = "",
    val breadcrumbs: List<DriveBreadcrumb> = emptyList(),
    val items: List<DriveRemoteItem> = emptyList(),
    val nextPageToken: String? = null,
    val selectedIds: Set<String> = emptySet(),
    val downloadedByDriveId: Map<String, Book> = emptyMap(),
    val isLoading: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgressLabel: String? = null,
    val error: String? = null,
    val message: String? = null
)

class DriveViewModel(
    private val appContext: Context,
    private val repository: BookRepository,
    private val driveStore: DrivePreferencesStore,
    private val preferencesStore: ReadingPreferencesStore
) : ViewModel() {

    private val mutableState = MutableStateFlow(DriveUiState())

    val uiState: StateFlow<DriveUiState> = combine(
        mutableState,
        driveStore.configFlow,
        repository.observeLibrary()
    ) { cur, cfg, localBooks ->
        val byDrive = localBooks.mapNotNull { b ->
            b.driveFileId?.let { id -> id to b }
        }.toMap()
        cur.copy(
            config = cfg,
            downloadedByDriveId = byDrive
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DriveUiState()
    )

    init {
        viewModelScope.launch {
            val cfg = driveStore.currentConfig()
            when {
                cfg.isOAuthConnected -> openRootMyDrive()
                cfg.pinnedFolders.isNotEmpty() -> openPinnedFolder(cfg.pinnedFolders.first())
            }
        }
    }

    fun onLinkInputChange(value: String) {
        mutableState.update { it.copy(linkInput = value, error = null) }
    }

    fun onSearchQueryChange(value: String) {
        mutableState.update { it.copy(searchQuery = value) }
    }

    fun clearMessage() {
        mutableState.update { it.copy(message = null, error = null) }
    }

    fun toggleSelect(fileId: String) {
        mutableState.update { cur ->
            val next = cur.selectedIds.toMutableSet()
            if (!next.add(fileId)) next.remove(fileId)
            cur.copy(selectedIds = next)
        }
    }

    fun selectAllNotDownloaded() {
        val cur = uiState.value
        val candidates = cur.items
            .filter { !it.isFolder && cur.downloadedByDriveId[it.id]?.isDownloadedLocal != true }
            .mapTo(mutableSetOf()) { it.id }
        mutableState.update { it.copy(selectedIds = candidates) }
    }

    fun clearSelection() {
        mutableState.update { it.copy(selectedIds = emptySet()) }
    }

    fun openRootMyDrive() {
        val crumbs = listOf(DriveBreadcrumb(folderId = null, title = "My Drive"))
        loadFolder(folderId = null, breadcrumbs = crumbs, search = "")
    }

    fun openPinnedFolder(folder: PinnedDriveFolder) {
        val crumbs = listOf(DriveBreadcrumb(folderId = folder.folderId, title = folder.name))
        loadFolder(folderId = folder.folderId, breadcrumbs = crumbs, search = "")
    }

    fun unpinFolder(folderId: String) {
        viewModelScope.launch {
            driveStore.unpinFolder(folderId)
        }
    }

    fun openSubfolder(item: DriveRemoteItem) {
        if (!item.isFolder) return
        val nextCrumbs = mutableState.value.breadcrumbs + DriveBreadcrumb(item.id, item.name)
        loadFolder(folderId = item.id, breadcrumbs = nextCrumbs, search = "")
    }

    fun navigateUpBreadcrumb(targetIndex: Int? = null) {
        val crumbs = mutableState.value.breadcrumbs
        if (crumbs.size <= 1) return
        val nextCrumbs = if (targetIndex == null) {
            crumbs.dropLast(1)
        } else {
            crumbs.take((targetIndex + 1).coerceIn(1, crumbs.size))
        }
        val target = nextCrumbs.last()
        loadFolder(folderId = target.folderId, breadcrumbs = nextCrumbs, search = "")
    }

    fun refreshCurrent() {
        val cur = mutableState.value
        val currentFolder = cur.breadcrumbs.lastOrNull()
        loadFolder(
            folderId = currentFolder?.folderId,
            breadcrumbs = cur.breadcrumbs,
            search = cur.searchQuery
        )
    }

    fun executeSearch() {
        val cur = mutableState.value
        val currentFolder = cur.breadcrumbs.lastOrNull()
        loadFolder(
            folderId = currentFolder?.folderId,
            breadcrumbs = cur.breadcrumbs,
            search = cur.searchQuery
        )
    }

    fun openOrImportDriveLink(onSingleBookImported: ((Book) -> Unit)? = null) {
        val raw = mutableState.value.linkInput.trim()
        val parsed = DriveLinkParser.parseDriveUrl(raw)
        if (parsed == null) {
            mutableState.update {
                it.copy(error = "Link/ID Google Drive không hợp lệ. Dán URL thư mục hoặc tệp drive.google.com.")
            }
            return
        }

        viewModelScope.launch {
            when (parsed.kind) {
                DriveRefKind.FOLDER -> {
                    openAndPinFolderById(parsed.id, raw)
                }
                DriveRefKind.FILE -> {
                    val info = GoogleDriveClient.resolveSingleFileInfo(parsed.id, driveStore)
                    downloadAndImportSingleItem(info, onImported = onSingleBookImported)
                }
                DriveRefKind.UNKNOWN -> {
                    // Try listing as folder first; if unavailable, attempt direct file download
                    mutableState.update { it.copy(isLoading = true, error = null) }
                    val res = GoogleDriveClient.listItems(parsed.id, "", null, driveStore)
                    if (res.isSuccess && res.getOrNull()?.items?.isNotEmpty() == true) {
                        val listing = res.getOrThrow()
                        driveStore.pinFolder(
                            PinnedDriveFolder(
                                folderId = parsed.id,
                                name = listing.folderTitle,
                                url = raw
                            )
                        )
                        mutableState.update {
                            it.copy(
                                isLoading = false,
                                linkInput = "",
                                breadcrumbs = listOf(DriveBreadcrumb(parsed.id, listing.folderTitle)),
                                items = listing.items,
                                nextPageToken = listing.nextPageToken,
                                selectedIds = emptySet()
                            )
                        }
                    } else {
                        val info = GoogleDriveClient.resolveSingleFileInfo(parsed.id, driveStore)
                        downloadAndImportSingleItem(info, onImported = onSingleBookImported)
                    }
                }
            }
        }
    }

    private suspend fun openAndPinFolderById(folderId: String, originalUrl: String) {
        mutableState.update { it.copy(isLoading = true, error = null) }
        val res = GoogleDriveClient.listItems(folderId, "", null, driveStore)
        res.onSuccess { listing ->
            driveStore.pinFolder(
                PinnedDriveFolder(
                    folderId = folderId,
                    name = listing.folderTitle,
                    url = originalUrl
                )
            )
            mutableState.update {
                it.copy(
                    isLoading = false,
                    linkInput = "",
                    breadcrumbs = listOf(DriveBreadcrumb(folderId, listing.folderTitle)),
                    items = listing.items,
                    nextPageToken = listing.nextPageToken,
                    selectedIds = emptySet(),
                    message = "Đã mở & ghim thư mục: ${listing.folderTitle} (${listing.items.size} mục)"
                )
            }
        }.onFailure { err ->
            mutableState.update { it.copy(isLoading = false, error = err.message ?: "Không mở được thư mục Drive") }
        }
    }

    fun loadMorePage() {
        val cur = mutableState.value
        val token = cur.nextPageToken ?: return
        val folderId = cur.breadcrumbs.lastOrNull()?.folderId
        viewModelScope.launch {
            mutableState.update { it.copy(isLoading = true, error = null) }
            GoogleDriveClient.listItems(folderId, cur.searchQuery, token, driveStore)
                .onSuccess { listing ->
                    mutableState.update { state ->
                        val merged = (state.items + listing.items).distinctBy { it.id }
                        state.copy(
                            isLoading = false,
                            items = merged,
                            nextPageToken = listing.nextPageToken
                        )
                    }
                }
                .onFailure { err ->
                    mutableState.update { it.copy(isLoading = false, error = err.message) }
                }
        }
    }

    private fun loadFolder(
        folderId: String?,
        breadcrumbs: List<DriveBreadcrumb>,
        search: String
    ) {
        viewModelScope.launch {
            mutableState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    breadcrumbs = breadcrumbs,
                    selectedIds = emptySet()
                )
            }
            GoogleDriveClient.listItems(folderId, search, null, driveStore)
                .onSuccess { listing ->
                    val updatedCrumbs = if (breadcrumbs.isEmpty()) {
                        listOf(DriveBreadcrumb(folderId, listing.folderTitle))
                    } else if (breadcrumbs.size == 1 && folderId != null && listing.folderTitle != "Thư mục Drive") {
                        listOf(DriveBreadcrumb(folderId, listing.folderTitle))
                    } else {
                        breadcrumbs
                    }
                    mutableState.update {
                        it.copy(
                            isLoading = false,
                            breadcrumbs = updatedCrumbs,
                            items = listing.items,
                            nextPageToken = listing.nextPageToken
                        )
                    }
                }
                .onFailure { err ->
                    mutableState.update { it.copy(isLoading = false, error = err.message ?: "Không tải được danh sách Google Drive") }
                }
        }
    }

    fun downloadSelectedBooks() {
        val cur = uiState.value
        val targets = cur.items.filter { !it.isFolder && it.id in cur.selectedIds }
        if (targets.isEmpty()) return

        viewModelScope.launch {
            mutableState.update { it.copy(isDownloading = true, error = null, message = null) }
            var successCount = 0
            val failures = mutableListOf<String>()
            val dlDir = File(appContext.cacheDir, "drive_dl").apply { mkdirs() }

            for ((index, item) in targets.withIndex()) {
                val safeTmp = File(dlDir, "dl_${item.id}.bin")
                mutableState.update {
                    it.copy(downloadProgressLabel = "Đang tải ${index + 1}/${targets.size}: ${item.name}")
                }
                val dlRes = GoogleDriveClient.downloadFile(
                    fileId = item.id,
                    preferredName = item.name,
                    destFile = safeTmp,
                    store = driveStore
                ) { copied, total ->
                    val pct = if (total > 0L) " (${(copied * 100L / total).toInt()}%)" else " (${copied / 1024} KB)"
                    mutableState.update {
                        it.copy(downloadProgressLabel = "Đang tải ${index + 1}/${targets.size}: ${item.name}$pct")
                    }
                }

                if (dlRes.isSuccess) {
                    val (file, resolvedName) = dlRes.getOrThrow()
                    val imported = repository.importBookFromDownloadedFile(
                        downloadedFile = file,
                        displayName = resolvedName,
                        driveFileId = item.id,
                        driveSourceUrl = item.webUrl.ifBlank { "https://drive.google.com/file/d/${item.id}/view" },
                        skipIfDuplicate = false
                    )
                    safeTmp.delete()
                    if (imported.isSuccess) {
                        successCount++
                    } else {
                        failures += "${item.name}: ${imported.exceptionOrNull()?.message}"
                    }
                } else {
                    safeTmp.delete()
                    failures += "${item.name}: ${dlRes.exceptionOrNull()?.message}"
                }
            }

            dlDir.deleteRecursively()
            mutableState.update {
                it.copy(
                    isDownloading = false,
                    downloadProgressLabel = null,
                    selectedIds = emptySet(),
                    message = if (successCount > 0) "Đã tải xong $successCount/${targets.size} sách vào thiết bị." else null,
                    error = if (failures.isNotEmpty()) failures.first() else null
                )
            }
        }
    }

    fun downloadAndImportSingleItem(
        item: DriveRemoteItem,
        onImported: ((Book) -> Unit)? = null
    ) {
        viewModelScope.launch {
            mutableState.update {
                it.copy(
                    isDownloading = true,
                    downloadProgressLabel = "Đang tải: ${item.name}",
                    error = null
                )
            }
            val dlDir = File(appContext.cacheDir, "drive_dl").apply { mkdirs() }
            val safeTmp = File(dlDir, "dl_${item.id}.bin")
            val dlRes = GoogleDriveClient.downloadFile(
                fileId = item.id,
                preferredName = item.name,
                destFile = safeTmp,
                store = driveStore
            ) { copied, total ->
                val pct = if (total > 0L) " (${(copied * 100L / total).toInt()}%)" else " (${copied / 1024} KB)"
                mutableState.update { it.copy(downloadProgressLabel = "Đang tải: ${item.name}$pct") }
            }

            if (dlRes.isFailure) {
                safeTmp.delete()
                mutableState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgressLabel = null,
                        error = dlRes.exceptionOrNull()?.message ?: "Không tải được tệp"
                    )
                }
                return@launch
            }

            val (file, resolvedName) = dlRes.getOrThrow()
            val importRes = repository.importBookFromDownloadedFile(
                downloadedFile = file,
                displayName = resolvedName,
                driveFileId = item.id,
                driveSourceUrl = item.webUrl.ifBlank { "https://drive.google.com/file/d/${item.id}/view" },
                skipIfDuplicate = false
            )
            safeTmp.delete()

            importRes.onSuccess { book ->
                mutableState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgressLabel = null,
                        linkInput = "",
                        message = "Đã thêm vào máy: ${book.title}"
                    )
                }
                onImported?.invoke(book)
            }.onFailure { err ->
                mutableState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgressLabel = null,
                        error = err.message ?: "Tệp tải về không hợp lệ"
                    )
                }
            }
        }
    }

    fun saveCredentialsAndToken(
        driveApiKey: String,
        oauthClientId: String,
        oauthClientSecret: String,
        manualAccessToken: String
    ) {
        viewModelScope.launch {
            driveStore.saveCredentials(driveApiKey, oauthClientId, oauthClientSecret)
            if (manualAccessToken.isNotBlank()) {
                driveStore.saveTokens(
                    accessToken = manualAccessToken,
                    refreshToken = null,
                    expiresAtMs = 0L,
                    email = "Access Token thủ công"
                )
            }
            mutableState.update { it.copy(message = "Đã lưu cấu hình kết nối Google Drive.") }
            if (manualAccessToken.isNotBlank()) {
                openRootMyDrive()
            }
        }
    }

    fun startOAuthPkceSignIn(
        oauthClientId: String,
        oauthClientSecret: String,
        launchBrowser: (String) -> Unit
    ) {
        viewModelScope.launch {
            val cfg = driveStore.currentConfig()
            driveStore.saveCredentials(cfg.driveApiKey, oauthClientId, oauthClientSecret)
            mutableState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    downloadProgressLabel = "Đang mở trình duyệt đăng nhập Google..."
                )
            }
            GoogleDriveOAuthHelper.runPkceLoopbackSignIn(oauthClientId, oauthClientSecret, launchBrowser)
                .onSuccess { auth ->
                    driveStore.saveTokens(
                        accessToken = auth.accessToken,
                        refreshToken = auth.refreshToken,
                        expiresAtMs = auth.expiresAtMs,
                        email = auth.email.ifBlank { "Tài khoản Google" }
                    )
                    DriveSyncScheduler.schedulePeriodicBackupSync(appContext)
                    mutableState.update {
                        it.copy(
                            isLoading = false,
                            downloadProgressLabel = null,
                            message = "Đã đăng nhập Google Drive: ${auth.email.ifBlank { "Thành công" }} (đã bật đồng bộ nền WorkManager)"
                        )
                    }
                    openRootMyDrive()
                }
                .onFailure { err ->
                    mutableState.update {
                        it.copy(
                            isLoading = false,
                            downloadProgressLabel = null,
                            error = err.message ?: "Đăng nhập Google Drive thất bại"
                        )
                    }
                }
        }
    }

    fun signOutOAuth() {
        viewModelScope.launch {
            driveStore.signOutOAuth()
            val cfg = driveStore.currentConfig()
            if (cfg.pinnedFolders.isNotEmpty()) {
                openPinnedFolder(cfg.pinnedFolders.first())
            } else {
                mutableState.update {
                    it.copy(breadcrumbs = emptyList(), items = emptyList(), message = "Đã ngắt đăng nhập Google Drive.")
                }
            }
        }
    }

    fun enqueueBackgroundDownloadSelected() {
        val cur = uiState.value
        val targets = cur.items.filter { !it.isFolder && it.id in cur.selectedIds }
        if (targets.isEmpty()) return
        targets.forEach { item ->
            DriveSyncScheduler.enqueueBookDownload(
                context = appContext,
                fileId = item.id,
                fileName = item.name,
                webUrl = item.webUrl
            )
        }
        mutableState.update {
            it.copy(
                selectedIds = emptySet(),
                message = "Đã xếp hàng tải nền ${targets.size} sách qua WorkManager (an toàn khi tắt màn hình E-Ink)."
            )
        }
    }

    fun scheduleBackgroundBackupSync() {
        DriveSyncScheduler.enqueueImmediateBackupSync(appContext)
        mutableState.update {
            it.copy(message = "Đã lên lịch đồng bộ tiến độ nền lên Google Drive (WorkManager).")
        }
    }

    fun backupLibraryToDrive() {
        viewModelScope.launch {
            mutableState.update { it.copy(isLoading = true, error = null) }
            val jsonRes = repository.exportBackupToJson(BackupOptions(), preferencesStore)
            if (jsonRes.isFailure) {
                mutableState.update { it.copy(isLoading = false, error = jsonRes.exceptionOrNull()?.message) }
                return@launch
            }
            val (json, count) = jsonRes.getOrThrow()
            GoogleDriveClient.uploadBackupJson(json, driveStore)
                .onSuccess {
                    mutableState.update {
                        it.copy(isLoading = false, message = "Đã đồng bộ tiến độ $count sách lên thư mục 'InkReader Backup' trên Drive.")
                    }
                }
                .onFailure { err ->
                    mutableState.update { it.copy(isLoading = false, error = err.message) }
                }
        }
    }

    fun restoreLibraryFromDrive() {
        viewModelScope.launch {
            mutableState.update { it.copy(isLoading = true, error = null) }
            val dl = GoogleDriveClient.downloadBackupJsonFromDrive(driveStore)
            if (dl.isFailure) {
                mutableState.update { it.copy(isLoading = false, error = dl.exceptionOrNull()?.message) }
                return@launch
            }
            repository.importBackupFromJson(dl.getOrThrow(), preferencesStore)
                .onSuccess { summary ->
                    mutableState.update { it.copy(isLoading = false, message = summary) }
                }
                .onFailure { err ->
                    mutableState.update { it.copy(isLoading = false, error = err.message) }
                }
        }
    }

    companion object {
        fun factory(
            context: Context,
            repository: BookRepository,
            driveStore: DrivePreferencesStore,
            preferencesStore: ReadingPreferencesStore
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DriveViewModel(context.applicationContext, repository, driveStore, preferencesStore) as T
            }
        }
    }
}
