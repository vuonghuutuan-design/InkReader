package com.inkreader.app.domain.model

enum class EInkTheme(
    val label: String,
    val backgroundHex: String,
    val textHex: String,
    val secondaryTextHex: String,
    val borderHex: String,
    val isDark: Boolean = false
) {
    PURE_WHITE(
        label = "Trắng E-Ink (Khuyên dùng)",
        backgroundHex = "#FFFFFF",
        textHex = "#000000",
        secondaryTextHex = "#333333",
        borderHex = "#1A1A1A",
        isDark = false
    ),
    WARM_PAPER(
        label = "Giấy E-Ink ấm",
        backgroundHex = "#F8F4EA",
        textHex = "#111111",
        secondaryTextHex = "#3F3A32",
        borderHex = "#2A241D",
        isDark = false
    ),
    EINK_NIGHT(
        label = "Chế độ Đêm E-Ink",
        backgroundHex = "#000000",
        textHex = "#F5F5F5",
        secondaryTextHex = "#BBBBBB",
        borderHex = "#DDDDDD",
        isDark = true
    )
}

enum class ReaderFontFamily(val label: String) {
    SERIF("Có chân (Serif)"),
    SANS("Không chân (Sans)"),
    MONO("Đều chữ (Mono)")
}

enum class PdfFitMode(val label: String) {
    FIT_PAGE("Vừa trang"),
    FIT_WIDTH("Vừa ngang")
}

enum class ScreenOrientationLock(val label: String) {
    AUTO("Tự động"),
    PORTRAIT("Khóa dọc"),
    LANDSCAPE("Khóa ngang")
}

enum class ReadingMode(val label: String) {
    PAGED("Lật trang (E-Ink)"),
    VERTICAL_SCROLL("Cuộn dọc")
}

enum class TextAlignMode(val label: String) {
    LEFT("Trái"),
    JUSTIFY("Đều")
}

enum class TapZonePreset(val label: String) {
    STANDARD("Trái: Lùi · Phải: Tiến"),
    RIGHT_HAND_NEXT("1 tay phải (Trái/Phải đều Tiến)"),
    TOP_BOTTOM("Trên: Lùi · Dưới: Tiến")
}

data class ReadingPreferences(
    val theme: EInkTheme = EInkTheme.PURE_WHITE,
    val fontSizeSp: Int = 20,
    val lineHeight: Float = 1.50f,
    val fontFamily: ReaderFontFamily = ReaderFontFamily.SERIF,
    val boldWeightBoost: Int = 1, // 0=Regular, 1=Medium(500), 2=SemiBold(600) for crisp E-Ink ink weight
    val emboldenStrokeWidth: Float = 0.35f, // 0.0f..1.2f paint stroke compensation for E-Ink thin-stroke drop-off
    val marginHorizontalDp: Int = 20,
    val marginVerticalDp: Int = 16,
    val paragraphSpacingDp: Int = 12,
    val textAlignMode: TextAlignMode = TextAlignMode.JUSTIFY,
    val autoJoinBrokenLines: Boolean = true,
    val readingMode: ReadingMode = ReadingMode.PAGED,
    val useBitmapPageEngine: Boolean = true, // Off-thread X-1/X/X+1 Bitmap Canvas engine for zero-latency E-Ink turns
    val twoColumnsInLandscape: Boolean = true,
    val fullRefreshEveryPages: Int = 10, // 0=off, 1, 5, 10, 20 to eliminate E-Ink ghosting
    val pdfFitMode: PdfFitMode = PdfFitMode.FIT_WIDTH, // Auto-crop Fit-to-Width fills 8.2" AINOTE Air 2 cleanly
    val autoCropPdfMargins: Boolean = true,
    val pdfContrastBoost: Float = 1.35f, // 1.0f..2.2f contrast & grayscale sharpen for PDF scans
    val tapZonePreset: TapZonePreset = TapZonePreset.STANDARD,
    val quickBarSafePaddingDp: Int = 32, // Safe bottom margin (0/24/32/40dp) preventing AINOTE OS Quick Bar conflicts
    val emrStylusEnabled: Boolean = true, // Native Wacom EMR Stylus overlay + Palm Rejection + Eraser flip
    val showFooterStatus: Boolean = true,
    val immersiveMode: Boolean = true,
    val volumeKeysTurnPage: Boolean = true,
    val orientationLock: ScreenOrientationLock = ScreenOrientationLock.AUTO,
    val autoOpenLastBook: Boolean = false
)
