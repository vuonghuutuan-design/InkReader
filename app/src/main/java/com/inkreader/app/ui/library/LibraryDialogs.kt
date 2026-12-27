package com.inkreader.app.ui.library

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.inkreader.app.domain.model.BackupOptions
import com.inkreader.app.domain.model.Book
import com.inkreader.app.domain.model.ReadingStats
import com.inkreader.app.domain.model.Shelf
import com.inkreader.app.domain.model.TextReplacement
import com.inkreader.app.domain.model.WatchedFolder
import com.inkreader.app.ui.theme.AppIcons

@Composable
internal fun RenameBookDialog(
    book: Book,
    onDismiss: () -> Unit,
    onSave: (title: String, author: String) -> Unit
) {
    var title by remember(book.id) { mutableStateOf(book.title) }
    var author by remember(book.id) { mutableStateOf(book.author) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Sửa tên sách & tác giả", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tên sách") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("Tác giả") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(enabled = title.isNotBlank(), onClick = { onSave(title, author) }) { Text("Lưu") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

@Composable
internal fun AssignShelvesDialog(
    book: Book,
    shelves: List<Shelf>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
    onCreateShelf: (String) -> Unit
) {
    var selectedIds by remember(book.id) { mutableStateOf(book.shelfIds) }
    var newShelfName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Xếp vào kệ sách", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = newShelfName,
                        onValueChange = { newShelfName = it },
                        placeholder = { Text("Tạo kệ mới...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        enabled = newShelfName.isNotBlank(),
                        onClick = {
                            onCreateShelf(newShelfName)
                            newShelfName = ""
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Tạo kệ")
                    }
                }
                if (shelves.isEmpty()) {
                    Text("Chưa có kệ sách nào.", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                        items(shelves, key = { it.id }) { shelf ->
                            val checked = shelf.id in selectedIds
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedIds = if (checked) selectedIds - shelf.id else selectedIds + shelf.id
                                    }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Text(shelf.name, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(selectedIds) }) { Text("Lưu") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}

@Composable
internal fun ManageShelvesDialog(
    shelves: List<Shelf>,
    shelfCounts: Map<String, Int>,
    onCreateShelf: (String) -> Unit,
    onRenameShelf: (String, String) -> Unit,
    onDeleteShelf: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var editingShelf by remember { mutableStateOf<Shelf?>(null) }
    var editText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Quản lý kệ sách", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("Tên kệ mới...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = newName.isNotBlank(),
                        onClick = {
                            onCreateShelf(newName)
                            newName = ""
                        }
                    ) { Text("Thêm") }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                    items(shelves, key = { it.id }) { shelf ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(shelf.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${shelfCounts[shelf.id] ?: 0} sách",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { editingShelf = shelf; editText = shelf.name }) {
                                Icon(Icons.Default.Edit, contentDescription = "Đổi tên")
                            }
                            IconButton(onClick = { onDeleteShelf(shelf.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Xóa")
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

    editingShelf?.let { shelf ->
        AlertDialog(
            onDismissRequest = { editingShelf = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Đổi tên kệ") },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = editText.isNotBlank(),
                    onClick = {
                        onRenameShelf(shelf.id, editText)
                        editingShelf = null
                    }
                ) { Text("Lưu") }
            },
            dismissButton = {
                TextButton(onClick = { editingShelf = null }) { Text("Hủy") }
            }
        )
    }
}

@Composable
internal fun TrashDialog(
    trashBooks: List<Book>,
    onRestore: (String) -> Unit,
    onDeletePermanently: (String) -> Unit,
    onEmptyTrash: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Thùng rác (${trashBooks.size})", fontWeight = FontWeight.Bold)
                if (trashBooks.isNotEmpty()) {
                    TextButton(onClick = onEmptyTrash) { Text("Xóa sạch") }
                }
            }
        },
        text = {
            if (trashBooks.isEmpty()) {
                Text("Thùng rác trống.", style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(trashBooks, key = { it.id }) { book ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(book.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Text(book.author, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { onRestore(book.id) }) { Text("Khôi phục") }
                            IconButton(onClick = { onDeletePermanently(book.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Xóa vĩnh viễn")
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
internal fun WatchedFoldersDialog(
    folders: List<WatchedFolder>,
    onAddFolder: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onScanNow: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Thư mục tự động quét", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Chọn thư mục cục bộ trên AINOTE Air 2 để tự động phát hiện & thêm EPUB / PDF / AZW3 mới.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onAddFolder, modifier = Modifier.weight(1f)) {
                        Text("Thêm thư mục")
                    }
                    OutlinedButton(
                        onClick = onScanNow,
                        enabled = folders.isNotEmpty(),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Quét")
                    }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                    items(folders, key = { it.uriString }) { folder ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(AppIcons.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(folder.displayName, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { onRemoveFolder(folder.uriString) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Gỡ")
                            }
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
internal fun TextReplacementDialog(
    rules: List<TextReplacement>,
    onAddRule: (source: String, replacement: String, caseSensitive: Boolean) -> Unit,
    onToggleRule: (Long, Boolean) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var src by remember { mutableStateOf("") }
    var dst by remember { mutableStateOf("") }
    var caseSensitive by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Từ điển thay thế chữ", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = src,
                    onValueChange = { src = it },
                    label = { Text("Từ/cụm gốc") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = dst,
                    onValueChange = { dst = it },
                    label = { Text("Thay bằng") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Phân biệt HOA/thường", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = caseSensitive, onCheckedChange = { caseSensitive = it })
                }
                Button(
                    enabled = src.isNotBlank(),
                    onClick = {
                        onAddRule(src, dst, caseSensitive)
                        src = ""
                        dst = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Thêm quy tắc") }

                LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                    items(rules, key = { it.id }) { rule ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = rule.enabled,
                                onCheckedChange = { v -> onToggleRule(rule.id, v) }
                            )
                            Text(
                                text = "${rule.sourcePattern} → ${rule.replacementText}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(onClick = { onDeleteRule(rule.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Xóa")
                            }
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
internal fun BackupAndStorageDialog(
    stats: ReadingStats,
    hasOAuthDrive: Boolean,
    onExportLocal: (BackupOptions) -> Unit,
    onImportLocal: () -> Unit,
    onSyncToDrive: () -> Unit,
    onRestoreFromDrive: () -> Unit,
    onClearCaches: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var includePreferences by remember { mutableStateOf(true) }
    var includeReplacements by remember { mutableStateOf(true) }
    var includeTrash by remember { mutableStateOf(false) }

    val storageSize = Formatter.formatShortFileSize(context, stats.localStorageBytes)
    val options = BackupOptions(
        includePreferences = includePreferences,
        includeReplacements = includeReplacements,
        includeTrash = includeTrash
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Sao lưu & Bộ nhớ thiết bị", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dung lượng sách đang lưu: $storageSize", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                            Text("Gợi ý: Sách tải từ Drive có thể gỡ tệp trên máy khi đọc xong mà vẫn giữ nguyên tiến độ.", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = onClearCaches,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Text("Dọn cache", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                Text("Tùy chọn sao lưu JSON (tương thích cả FoldReader):", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                OptionCheckRow("Kèm cài đặt hiển thị E-Ink", includePreferences) { includePreferences = it }
                OptionCheckRow("Kèm từ điển thay thế chữ", includeReplacements) { includeReplacements = it }
                OptionCheckRow("Kèm sách trong thùng rác", includeTrash) { includeTrash = it }

                if (hasOAuthDrive) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Đồng bộ trực tiếp với Google Drive:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onSyncToDrive, modifier = Modifier.weight(1f)) {
                            Icon(AppIcons.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Đẩy lên Drive", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onRestoreFromDrive,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(AppIcons.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Khôi phục", maxLines = 1)
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onExportLocal(options) },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Xuất file JSON")
                    }
                    OutlinedButton(
                        onClick = onImportLocal,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Nhập JSON")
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
private fun OptionCheckRow(label: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChanged(!checked) }
    ) {
        Checkbox(checked = checked, onCheckedChange = onChanged)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun StatsAndDeviceDialog(
    stats: ReadingStats,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val mins = (stats.totalReadingTimeMs / 60_000L).toInt()
    val timeText = if (mins >= 60) "${mins / 60} giờ ${mins % 60} phút" else "$mins phút"
    val storageSize = Formatter.formatShortFileSize(context, stats.localStorageBytes)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("InkReader v0.1.0 (E-Ink)", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Trình đọc sách EPUB / PDF / AZW3 siêu gọn nhẹ, ưu tiên màn hình E-Ink (tối ưu iFLYTEK AINOTE Air 2 · 8.2\" Carta 1200) và nạp sách trực tiếp từ Google Drive không cần Play Services.",
                    style = MaterialTheme.typography.bodySmall
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("• Tổng số sách: ${stats.totalBooks} (Đang đọc: ${stats.readingCount}, Đã xong: ${stats.completedCount})", style = MaterialTheme.typography.bodySmall)
                Text("• Tổng thời gian đọc: $timeText", style = MaterialTheme.typography.bodySmall)
                Text("• Ghi chú & Dấu trang: ${stats.totalHighlights} ghi chú · ${stats.totalBookmarks} dấu", style = MaterialTheme.typography.bodySmall)
                Text("• Dung lượng thư viện trên máy: $storageSize", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}
