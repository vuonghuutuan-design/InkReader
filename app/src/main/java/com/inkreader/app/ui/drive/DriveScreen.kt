package com.inkreader.app.ui.drive

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.inkreader.app.drive.DriveRemoteItem
import com.inkreader.app.drive.DriveUiState
import com.inkreader.app.drive.DriveViewModel
import com.inkreader.app.ui.theme.AppIcons

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DriveScreen(
    viewModel: DriveViewModel,
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showSettingsDialog by remember { mutableStateOf(false) }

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
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                        }
                        Column {
                            Text(
                                text = "Google Drive · Nạp sách",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (state.config.isOAuthConnected) {
                                    "Đã kết nối: ${state.config.connectedEmail.ifBlank { "OAuth" }}"
                                } else {
                                    "Hỗ trợ link chia sẻ (không cần Play Services) & OAuth"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row {
                        IconButton(onClick = viewModel::refreshCurrent, enabled = !state.isLoading && !state.isDownloading) {
                            Icon(Icons.Default.Refresh, contentDescription = "Làm mới")
                        }
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Cài đặt kết nối Drive")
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
            // Link folder / single file bar (works immediately without OAuth or Google Play Services)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.linkInput,
                    onValueChange = viewModel::onLinkInputChange,
                    placeholder = { Text("Dán link thư mục hoặc link tệp Drive...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { viewModel.openOrImportDriveLink() },
                    enabled = state.linkInput.isNotBlank() && !state.isLoading && !state.isDownloading,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Mở / Tải")
                }
            }

            // Quick switches: My Drive + pinned Drive book folders
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.config.isOAuthConnected) {
                    item(key = "my_drive") {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            color = if (state.breadcrumbs.firstOrNull()?.folderId == null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            modifier = Modifier.clickable { viewModel.openRootMyDrive() }
                        ) {
                            Text(
                                text = "My Drive",
                                color = if (state.breadcrumbs.firstOrNull()?.folderId == null) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                } else {
                    item(key = "connect_oauth_chip") {
                        OutlinedButton(
                            onClick = { showSettingsDialog = true },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(AppIcons.LinkIcon, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Đăng nhập Drive cá nhân")
                        }
                    }
                }

                items(state.config.pinnedFolders, key = { it.folderId }) { folder ->
                    val isActive = state.breadcrumbs.firstOrNull()?.folderId == folder.folderId
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable { viewModel.openPinnedFolder(folder) }
                                .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp)
                        ) {
                            Icon(
                                AppIcons.Folder,
                                contentDescription = null,
                                tint = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = folder.name,
                                color = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { viewModel.unpinFolder(folder.folderId) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Gỡ ghim",
                                    tint = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Search inside Drive folder / My Drive
            if (state.breadcrumbs.isNotEmpty() || state.config.isOAuthConnected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::onSearchQueryChange,
                        placeholder = { Text("Tìm tên sách EPUB / PDF / AZW3...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = viewModel::executeSearch,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = "Tìm", modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Breadcrumbs
            if (state.breadcrumbs.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    state.breadcrumbs.forEachIndexed { index, crumb ->
                        Text(
                            text = if (index < state.breadcrumbs.lastIndex) "${crumb.title} /" else crumb.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (index == state.breadcrumbs.lastIndex) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .clickable(enabled = index < state.breadcrumbs.lastIndex) {
                                    viewModel.navigateUpBreadcrumb(index)
                                }
                                .padding(vertical = 2.dp, horizontal = 2.dp)
                        )
                    }
                }
            }

            // Batch download action strip
            if (state.items.any { !it.isFolder }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = viewModel::selectAllNotDownloaded,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Chọn sách chưa tải", style = MaterialTheme.typography.labelMedium)
                        }
                        if (state.selectedIds.isNotEmpty()) {
                            TextButton(onClick = viewModel::clearSelection) {
                                Text("Bỏ chọn (${state.selectedIds.size})")
                            }
                        }
                    }
                    if (state.selectedIds.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = viewModel::enqueueBackgroundDownloadSelected,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("Tải nền", style = MaterialTheme.typography.labelMedium)
                            }
                            Button(
                                onClick = viewModel::downloadSelectedBooks,
                                enabled = !state.isDownloading,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(AppIcons.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Tải ${state.selectedIds.size} sách")
                            }
                        }
                    }
                }
            }

            // Status / Download / Error banner (static monochrome E-Ink box, no spinner flicker)
            val statusBanner = state.downloadProgressLabel
                ?: if (state.isLoading) "Đang tải danh sách Google Drive..." else state.message
            statusBanner?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        if (!state.isLoading && !state.isDownloading) {
                            TextButton(onClick = viewModel::clearMessage) { Text("Đóng") }
                        }
                    }
                }
            }

            state.error?.let { err ->
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Lỗi: $err", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        TextButton(onClick = viewModel::clearMessage) { Text("Đóng") }
                    }
                }
            }

            // Listing or Empty guide
            if (state.items.isEmpty() && !state.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Kho sách Google Drive cho AINOTE Air 2",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "• Cách nhanh nhất: Dán đường dẫn Thư mục Google Drive (bật 'Bất kỳ ai có đường liên kết') hoặc Link Tệp sách ở ô trên.\n" +
                                "• Hoặc vào Cài đặt Drive (góc phải) để kết nối tài khoản cá nhân (OAuth PKCE / Token) không cần Google Play Services.\n" +
                                "• Hỗ trợ tải hàng loạt EPUB, PDF, AZW3/MOBI và đồng bộ tiến độ đọc.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(state.items, key = { it.id }) { item ->
                        DriveItemRow(
                            item = item,
                            localBook = state.downloadedByDriveId[item.id],
                            isSelected = item.id in state.selectedIds,
                            isDownloading = state.isDownloading,
                            formattedSize = if (item.sizeBytes > 0L) Formatter.formatShortFileSize(context, item.sizeBytes) else "",
                            onToggleSelect = { viewModel.toggleSelect(item.id) },
                            onOpenFolder = { viewModel.openSubfolder(item) },
                            onDownload = { viewModel.downloadAndImportSingleItem(item) },
                            onReadLocal = { localId -> onOpenBook(localId) }
                        )
                    }
                    if (state.nextPageToken != null) {
                        item(key = "load_more") {
                            OutlinedButton(
                                onClick = viewModel::loadMorePage,
                                enabled = !state.isLoading,
                                modifier = Modifier.fillMaxWidth(),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text("Tải thêm sách trên Drive")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettingsDialog) {
        DriveConnectionSettingsDialog(
            state = state,
            onDismiss = { showSettingsDialog = false },
            onSave = { apiKey, clientId, secret, token ->
                viewModel.saveCredentialsAndToken(apiKey, clientId, secret, token)
                showSettingsDialog = false
            },
            onSignInOAuth = { clientId, secret ->
                showSettingsDialog = false
                viewModel.startOAuthPkceSignIn(clientId, secret) { authUrl ->
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            },
            onSignOut = {
                viewModel.signOutOAuth()
                showSettingsDialog = false
            },
            onBackupToDrive = {
                viewModel.backupLibraryToDrive()
                showSettingsDialog = false
            },
            onRestoreFromDrive = {
                viewModel.restoreLibraryFromDrive()
                showSettingsDialog = false
            }
        )
    }
}

@Composable
private fun DriveItemRow(
    item: DriveRemoteItem,
    localBook: com.inkreader.app.domain.model.Book?,
    isSelected: Boolean,
    isDownloading: Boolean,
    formattedSize: String,
    onToggleSelect: () -> Unit,
    onOpenFolder: () -> Unit,
    onDownload: () -> Unit,
    onReadLocal: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    when {
                        item.isFolder -> onOpenFolder()
                        localBook?.isDownloadedLocal == true -> onReadLocal(localBook.id)
                        else -> onToggleSelect()
                    }
                }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!item.isFolder) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    enabled = !isDownloading
                )
            } else {
                Icon(
                    imageVector = AppIcons.Folder,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildList {
                    if (item.isFolder) add("Thư mục")
                    else add(item.extension.uppercase().ifBlank { "EBOOK" })
                    if (formattedSize.isNotBlank()) add(formattedSize)
                    if (localBook != null) {
                        if (localBook.isDownloadedLocal) {
                            add("Đã có trên máy (${(localBook.overallProgress * 100).toInt()}%)")
                        } else {
                            add("Đã gỡ tệp · Còn tiến độ ${(localBook.overallProgress * 100).toInt()}%")
                        }
                    }
                }.joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (item.isFolder) {
                Text(
                    text = "Mở ›",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            } else if (localBook?.isDownloadedLocal == true) {
                OutlinedButton(
                    onClick = { onReadLocal(localBook.id) },
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Đọc ngay")
                }
            } else {
                Button(
                    onClick = onDownload,
                    enabled = !isDownloading,
                    shape = RoundedCornerShape(6.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(if (localBook != null) "Tải lại" else "Tải về")
                }
            }
        }
    }
}

@Composable
private fun DriveConnectionSettingsDialog(
    state: DriveUiState,
    onDismiss: () -> Unit,
    onSave: (apiKey: String, clientId: String, clientSecret: String, token: String) -> Unit,
    onSignInOAuth: (clientId: String, clientSecret: String) -> Unit,
    onSignOut: () -> Unit,
    onBackupToDrive: () -> Unit,
    onRestoreFromDrive: () -> Unit
) {
    var apiKey by remember { mutableStateOf(state.config.driveApiKey) }
    var clientId by remember { mutableStateOf(state.config.oauthClientId) }
    var clientSecret by remember { mutableStateOf(state.config.oauthClientSecret) }
    var manualToken by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Kết nối Google Drive (Không cần GMS)", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.config.isOAuthConnected) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Đang kết nối: ${state.config.connectedEmail.ifBlank { "Google Drive" }}",
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onBackupToDrive,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Đẩy Backup", style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = onRestoreFromDrive,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Khôi phục", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            TextButton(onClick = onSignOut) { Text("Ngắt kết nối tài khoản") }
                        }
                    }
                }

                Text(
                    "1. Đăng nhập tài khoản cá nhân (OAuth PKCE):",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Tạo OAuth Client ID (loại Desktop app trên Google Cloud Console) rồi bấm Đăng nhập qua trình duyệt máy:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = clientId,
                    onValueChange = { clientId = it },
                    label = { Text("OAuth Client ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clientSecret,
                    onValueChange = { clientSecret = it },
                    label = { Text("Client Secret (nếu dùng Desktop Client)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onSignInOAuth(clientId, clientSecret) },
                    enabled = clientId.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Đăng nhập Google Drive (Trình duyệt)")
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                Text(
                    "2. Hoặc dán Access Token nhanh / API Key:",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = manualToken,
                    onValueChange = { manualToken = it },
                    label = { Text("OAuth Access Token (tùy chọn)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("Google Drive API Key (cho thư mục công khai)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(apiKey, clientId, clientSecret, manualToken) }) {
                Text("Lưu")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}
