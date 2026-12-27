package com.inkreader.app.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.inkreader.app.domain.model.EInkTheme
import com.inkreader.app.domain.model.PdfFitMode
import com.inkreader.app.domain.model.ReaderFontFamily
import com.inkreader.app.domain.model.ReadingMode
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.domain.model.ScreenOrientationLock
import com.inkreader.app.domain.model.TapZonePreset
import com.inkreader.app.domain.model.TextAlignMode
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DisplaySettingsDialog(
    preferences: ReadingPreferences,
    isReflowable: Boolean,
    onUpdate: ((ReadingPreferences) -> ReadingPreferences) -> Unit,
    onManualRefreshEInk: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Hiển thị & Tối ưu AINOTE Air 2", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. E-Ink Themes
                Text("Nền đọc E-Ink:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    EInkTheme.entries.forEach { theme ->
                        EInkOptionChip(
                            label = theme.label,
                            selected = preferences.theme == theme,
                            onClick = { onUpdate { it.copy(theme = theme) } }
                        )
                    }
                }

                // 2. Anti-ghosting full refresh interval + manual button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Khử bóng ma E-Ink (tự làm mới):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onManualRefreshEInk()
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text("Làm mới ngay", style = MaterialTheme.typography.labelSmall)
                    }
                }
                val refreshChoices = listOf(0 to "Tắt", 1 to "Mỗi trang", 5 to "5 trang", 10 to "10 trang", 20 to "20 trang")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    refreshChoices.forEach { (interval, label) ->
                        EInkOptionChip(
                            label = label,
                            selected = preferences.fullRefreshEveryPages == interval,
                            onClick = { onUpdate { it.copy(fullRefreshEveryPages = interval) } }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (isReflowable) {
                    Text("Phông & Độ đậm nét chữ E-Ink:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ReaderFontFamily.entries.forEach { ff ->
                            EInkOptionChip(
                                label = ff.label,
                                selected = preferences.fontFamily == ff,
                                onClick = { onUpdate { it.copy(fontFamily = ff) } }
                            )
                        }
                    }

                    val weightLabels = listOf(0 to "Mảnh (W400)", 1 to "Chuẩn E-Ink (W500)", 2 to "Đậm rõ (W600)")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        weightLabels.forEach { (level, label) ->
                            EInkOptionChip(
                                label = label,
                                selected = preferences.boldWeightBoost == level,
                                onClick = { onUpdate { it.copy(boldWeightBoost = level) } }
                            )
                        }
                    }

                    LabeledSlider(
                        title = "Bù độ dày nét mực (Embolden): ${"%.2f".format(preferences.emboldenStrokeWidth)} px",
                        value = preferences.emboldenStrokeWidth,
                        range = 0.0f..1.2f,
                        onChange = { v -> onUpdate { it.copy(emboldenStrokeWidth = v) } }
                    )

                    LabeledSlider(
                        title = "Cỡ chữ: ${preferences.fontSizeSp} sp",
                        value = preferences.fontSizeSp.toFloat(),
                        range = 14f..34f,
                        onChange = { v -> onUpdate { it.copy(fontSizeSp = v.roundToInt()) } }
                    )

                    LabeledSlider(
                        title = "Giãn dòng: ${"%.2f".format(preferences.lineHeight)}",
                        value = preferences.lineHeight,
                        range = 1.2f..2.2f,
                        onChange = { v -> onUpdate { it.copy(lineHeight = v) } }
                    )

                    LabeledSlider(
                        title = "Lề ngang: ${preferences.marginHorizontalDp} dp",
                        value = preferences.marginHorizontalDp.toFloat(),
                        range = 6f..48f,
                        onChange = { v -> onUpdate { it.copy(marginHorizontalDp = v.roundToInt()) } }
                    )

                    LabeledSlider(
                        title = "Cách đoạn: ${preferences.paragraphSpacingDp} dp",
                        value = preferences.paragraphSpacingDp.toFloat(),
                        range = 2f..28f,
                        onChange = { v -> onUpdate { it.copy(paragraphSpacingDp = v.roundToInt()) } }
                    )

                    Text("Chế độ đọc & Căn lề:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ReadingMode.entries.forEach { m ->
                            EInkOptionChip(
                                label = m.label,
                                selected = preferences.readingMode == m,
                                onClick = { onUpdate { it.copy(readingMode = m) } }
                            )
                        }
                        TextAlignMode.entries.forEach { align ->
                            EInkOptionChip(
                                label = "Lề ${align.label}",
                                selected = preferences.textAlignMode == align,
                                onClick = { onUpdate { it.copy(textAlignMode = align) } }
                            )
                        }
                    }

                    EInkSwitchRow(
                        title = "Động cơ Bitmap nạp trước X-1/X/X+1 (0ms)",
                        checked = preferences.useBitmapPageEngine,
                        onCheckedChange = { v -> onUpdate { it.copy(useBitmapPageEngine = v) } }
                    )
                    EInkSwitchRow(
                        title = "Tự nối dòng văn bản cũ",
                        checked = preferences.autoJoinBrokenLines,
                        onCheckedChange = { v -> onUpdate { it.copy(autoJoinBrokenLines = v) } }
                    )
                    EInkSwitchRow(
                        title = "Chia 2 cột khi xoay ngang",
                        checked = preferences.twoColumnsInLandscape,
                        onCheckedChange = { v -> onUpdate { it.copy(twoColumnsInLandscape = v) } }
                    )
                } else {
                    Text("Tùy chỉnh PDF trên E-Ink:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PdfFitMode.entries.forEach { fit ->
                            EInkOptionChip(
                                label = fit.label,
                                selected = preferences.pdfFitMode == fit,
                                onClick = { onUpdate { it.copy(pdfFitMode = fit) } }
                            )
                        }
                    }
                    EInkSwitchRow(
                        title = "Tự cắt lề trắng PDF (Fit-to-Width 8.2\")",
                        checked = preferences.autoCropPdfMargins,
                        onCheckedChange = { v -> onUpdate { it.copy(autoCropPdfMargins = v) } }
                    )
                    LabeledSlider(
                        title = "Tăng độ đậm chữ PDF (Contrast): ${"%.2f".format(preferences.pdfContrastBoost)}x",
                        value = preferences.pdfContrastBoost,
                        range = 1.0f..2.2f,
                        onChange = { v -> onUpdate { it.copy(pdfContrastBoost = v) } }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text("Vùng chạm lật trang (ACTION_UP tức thì):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TapZonePreset.entries.forEach { preset ->
                        EInkOptionChip(
                            label = preset.label,
                            selected = preferences.tapZonePreset == preset,
                            onClick = { onUpdate { it.copy(tapZonePreset = preset) } }
                        )
                    }
                }

                Text("Vùng an toàn đáy (tránh Quick Bar AINOTE):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                val safePadChoices = listOf(0 to "0dp", 24 to "24dp", 32 to "32dp (Khuyên dùng)", 40 to "40dp")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    safePadChoices.forEach { (pad, label) ->
                        EInkOptionChip(
                            label = label,
                            selected = preferences.quickBarSafePaddingDp == pad,
                            onClick = { onUpdate { it.copy(quickBarSafePaddingDp = pad) } }
                        )
                    }
                }

                EInkSwitchRow(
                    title = "Bút EMR Stylus (Viết / Đánh dấu / Tẩy đuôi bút & Palm Rejection)",
                    checked = preferences.emrStylusEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(emrStylusEnabled = v) } }
                )
                EInkSwitchRow(
                    title = "Thanh chân trang (Chương · Trang · Pin)",
                    checked = preferences.showFooterStatus,
                    onCheckedChange = { v -> onUpdate { it.copy(showFooterStatus = v) } }
                )
                EInkSwitchRow(
                    title = "Nút Âm lượng lật trang",
                    checked = preferences.volumeKeysTurnPage,
                    onCheckedChange = { v -> onUpdate { it.copy(volumeKeysTurnPage = v) } }
                )
                EInkSwitchRow(
                    title = "Toàn màn hình (Ẩn thanh Android)",
                    checked = preferences.immersiveMode,
                    onCheckedChange = { v -> onUpdate { it.copy(immersiveMode = v) } }
                )
                EInkSwitchRow(
                    title = "Mở tiếp sách đang đọc khi khởi động",
                    checked = preferences.autoOpenLastBook,
                    onCheckedChange = { v -> onUpdate { it.copy(autoOpenLastBook = v) } }
                )

                Text("Xoay màn hình:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScreenOrientationLock.entries.forEach { lock ->
                        EInkOptionChip(
                            label = lock.label,
                            selected = preferences.orientationLock == lock,
                            onClick = { onUpdate { it.copy(orientationLock = lock) } }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Xong") }
        }
    )
}

@Composable
private fun EInkOptionChip(label: String, selected: Boolean, onClick: () -> Unit) {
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
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun LabeledSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun EInkSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
