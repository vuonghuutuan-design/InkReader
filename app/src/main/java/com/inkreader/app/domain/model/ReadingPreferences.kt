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

data class ReadingPreferences(
    val theme: EInkTheme = EInkTheme.PURE_WHITE,
    val fontSizeSp: Int = 20,
    val lineHeight: Float = 1.55f,
    val fontFamily: ReaderFontFamily = ReaderFontFamily.SERIF,
    val boldWeightBoost: Int = 1, // 0=Regular, 1=Medium(500), 2=SemiBold(600) for crisp E-Ink ink weight
    val marginHorizontalDp: Int = 20,
    val marginVerticalDp: Int = 16,
    val paragraphSpacingDp: Int = 12,
    val textAlignMode: TextAlignMode = TextAlignMode.JUSTIFY,
    val autoJoinBrokenLines: Boolean = true,
    val readingMode: ReadingMode = ReadingMode.PAGED,
    val twoColumnsInLandscape: Boolean = true,
    val fullRefreshEveryPages: Int = 10, // 0=off, 1, 5, 10, 20 to eliminate E-Ink ghosting
    val pdfFitMode: PdfFitMode = PdfFitMode.FIT_PAGE,
    val autoCropPdfMargins: Boolean = true,
    val pdfContrastBoost: Float = 1.30f, // 1.0f..2.2f contrast & grayscale sharpen for PDF scans
    val showFooterStatus: Boolean = true,
    val immersiveMode: Boolean = true,
    val volumeKeysTurnPage: Boolean = true,
    val orientationLock: ScreenOrientationLock = ScreenOrientationLock.AUTO,
    val autoOpenLastBook: Boolean = false
)
