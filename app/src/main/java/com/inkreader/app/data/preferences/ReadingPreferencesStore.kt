package com.inkreader.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.inkreader.app.domain.model.EInkTheme
import com.inkreader.app.domain.model.PdfFitMode
import com.inkreader.app.domain.model.ReaderFontFamily
import com.inkreader.app.domain.model.ReadingMode
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.domain.model.ScreenOrientationLock
import com.inkreader.app.domain.model.TapZonePreset
import com.inkreader.app.domain.model.TextAlignMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.einkPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "inkreader_preferences"
)

class ReadingPreferencesStore(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val FONT_SIZE_SP = intPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height")
        val FONT_FAMILY = stringPreferencesKey("font_family")
        val BOLD_WEIGHT_BOOST = intPreferencesKey("bold_weight_boost")
        val EMBOLDEN_STROKE_WIDTH = floatPreferencesKey("embolden_stroke_width")
        val MARGIN_HORIZONTAL_DP = intPreferencesKey("margin_horizontal_dp")
        val MARGIN_VERTICAL_DP = intPreferencesKey("margin_vertical_dp")
        val PARAGRAPH_SPACING_DP = intPreferencesKey("paragraph_spacing_dp")
        val TEXT_ALIGN = stringPreferencesKey("text_align_mode")
        val AUTO_JOIN_LINES = booleanPreferencesKey("auto_join_broken_lines")
        val READING_MODE = stringPreferencesKey("reading_mode")
        val USE_BITMAP_PAGE_ENGINE = booleanPreferencesKey("use_bitmap_page_engine")
        val TWO_COLUMNS_LANDSCAPE = booleanPreferencesKey("two_columns_landscape")
        val FULL_REFRESH_EVERY_PAGES = intPreferencesKey("full_refresh_every_pages")
        val PDF_FIT_MODE = stringPreferencesKey("pdf_fit_mode")
        val AUTO_CROP_PDF = booleanPreferencesKey("auto_crop_pdf_margins")
        val PDF_CONTRAST_BOOST = floatPreferencesKey("pdf_contrast_boost")
        val TAP_ZONE_PRESET = stringPreferencesKey("tap_zone_preset")
        val QUICK_BAR_SAFE_PADDING_DP = intPreferencesKey("quick_bar_safe_padding_dp")
        val EMR_STYLUS_ENABLED = booleanPreferencesKey("emr_stylus_enabled")
        val SHOW_FOOTER_STATUS = booleanPreferencesKey("show_footer_status")
        val IMMERSIVE_MODE = booleanPreferencesKey("immersive_mode")
        val VOLUME_KEYS_TURN = booleanPreferencesKey("volume_keys_turn_page")
        val ORIENTATION_LOCK = stringPreferencesKey("orientation_lock")
        val AUTO_OPEN_LAST_BOOK = booleanPreferencesKey("auto_open_last_book")
    }

    val preferencesFlow: Flow<ReadingPreferences> = context.einkPrefsDataStore.data.map { prefs ->
        fromPrefs(prefs)
    }

    suspend fun update(transform: (ReadingPreferences) -> ReadingPreferences) {
        context.einkPrefsDataStore.edit { prefs ->
            val updated = transform(fromPrefs(prefs))
            prefs[Keys.THEME] = updated.theme.name
            prefs[Keys.FONT_SIZE_SP] = updated.fontSizeSp.coerceIn(14, 34)
            prefs[Keys.LINE_HEIGHT] = updated.lineHeight.coerceIn(1.2f, 2.2f)
            prefs[Keys.FONT_FAMILY] = updated.fontFamily.name
            prefs[Keys.BOLD_WEIGHT_BOOST] = updated.boldWeightBoost.coerceIn(0, 2)
            prefs[Keys.EMBOLDEN_STROKE_WIDTH] = updated.emboldenStrokeWidth.coerceIn(0f, 1.2f)
            prefs[Keys.MARGIN_HORIZONTAL_DP] = updated.marginHorizontalDp.coerceIn(6, 48)
            prefs[Keys.MARGIN_VERTICAL_DP] = updated.marginVerticalDp.coerceIn(6, 48)
            prefs[Keys.PARAGRAPH_SPACING_DP] = updated.paragraphSpacingDp.coerceIn(2, 28)
            prefs[Keys.TEXT_ALIGN] = updated.textAlignMode.name
            prefs[Keys.AUTO_JOIN_LINES] = updated.autoJoinBrokenLines
            prefs[Keys.READING_MODE] = updated.readingMode.name
            prefs[Keys.USE_BITMAP_PAGE_ENGINE] = updated.useBitmapPageEngine
            prefs[Keys.TWO_COLUMNS_LANDSCAPE] = updated.twoColumnsInLandscape
            prefs[Keys.FULL_REFRESH_EVERY_PAGES] = updated.fullRefreshEveryPages.coerceIn(0, 50)
            prefs[Keys.PDF_FIT_MODE] = updated.pdfFitMode.name
            prefs[Keys.AUTO_CROP_PDF] = updated.autoCropPdfMargins
            prefs[Keys.PDF_CONTRAST_BOOST] = updated.pdfContrastBoost.coerceIn(1.0f, 2.2f)
            prefs[Keys.TAP_ZONE_PRESET] = updated.tapZonePreset.name
            prefs[Keys.QUICK_BAR_SAFE_PADDING_DP] = updated.quickBarSafePaddingDp.coerceIn(0, 48)
            prefs[Keys.EMR_STYLUS_ENABLED] = updated.emrStylusEnabled
            prefs[Keys.SHOW_FOOTER_STATUS] = updated.showFooterStatus
            prefs[Keys.IMMERSIVE_MODE] = updated.immersiveMode
            prefs[Keys.VOLUME_KEYS_TURN] = updated.volumeKeysTurnPage
            prefs[Keys.ORIENTATION_LOCK] = updated.orientationLock.name
            prefs[Keys.AUTO_OPEN_LAST_BOOK] = updated.autoOpenLastBook
        }
    }

    private fun fromPrefs(prefs: Preferences): ReadingPreferences {
        val theme = prefs[Keys.THEME]?.let { name ->
            EInkTheme.entries.firstOrNull { it.name == name }
        } ?: EInkTheme.PURE_WHITE
        val fontFamily = prefs[Keys.FONT_FAMILY]?.let { name ->
            ReaderFontFamily.entries.firstOrNull { it.name == name }
        } ?: ReaderFontFamily.SERIF
        val pdfFitMode = prefs[Keys.PDF_FIT_MODE]?.let { name ->
            PdfFitMode.entries.firstOrNull { it.name == name }
        } ?: PdfFitMode.FIT_WIDTH
        val orientationLock = prefs[Keys.ORIENTATION_LOCK]?.let { name ->
            ScreenOrientationLock.entries.firstOrNull { it.name == name }
        } ?: ScreenOrientationLock.AUTO
        val readingMode = prefs[Keys.READING_MODE]?.let { name ->
            ReadingMode.entries.firstOrNull { it.name == name }
        } ?: ReadingMode.PAGED
        val textAlign = prefs[Keys.TEXT_ALIGN]?.let { name ->
            TextAlignMode.entries.firstOrNull { it.name == name }
        } ?: TextAlignMode.JUSTIFY
        val tapZonePreset = prefs[Keys.TAP_ZONE_PRESET]?.let { name ->
            TapZonePreset.entries.firstOrNull { it.name == name }
        } ?: TapZonePreset.STANDARD

        return ReadingPreferences(
            theme = theme,
            fontSizeSp = (prefs[Keys.FONT_SIZE_SP] ?: 20).coerceIn(14, 34),
            lineHeight = (prefs[Keys.LINE_HEIGHT] ?: 1.50f).coerceIn(1.2f, 2.2f),
            fontFamily = fontFamily,
            boldWeightBoost = (prefs[Keys.BOLD_WEIGHT_BOOST] ?: 1).coerceIn(0, 2),
            emboldenStrokeWidth = (prefs[Keys.EMBOLDEN_STROKE_WIDTH] ?: 0.35f).coerceIn(0f, 1.2f),
            marginHorizontalDp = (prefs[Keys.MARGIN_HORIZONTAL_DP] ?: 20).coerceIn(6, 48),
            marginVerticalDp = (prefs[Keys.MARGIN_VERTICAL_DP] ?: 16).coerceIn(6, 48),
            paragraphSpacingDp = (prefs[Keys.PARAGRAPH_SPACING_DP] ?: 12).coerceIn(2, 28),
            textAlignMode = textAlign,
            autoJoinBrokenLines = prefs[Keys.AUTO_JOIN_LINES] ?: true,
            readingMode = readingMode,
            useBitmapPageEngine = prefs[Keys.USE_BITMAP_PAGE_ENGINE] ?: true,
            twoColumnsInLandscape = prefs[Keys.TWO_COLUMNS_LANDSCAPE] ?: true,
            fullRefreshEveryPages = (prefs[Keys.FULL_REFRESH_EVERY_PAGES] ?: 10).coerceIn(0, 50),
            pdfFitMode = pdfFitMode,
            autoCropPdfMargins = prefs[Keys.AUTO_CROP_PDF] ?: true,
            pdfContrastBoost = (prefs[Keys.PDF_CONTRAST_BOOST] ?: 1.35f).coerceIn(1.0f, 2.2f),
            tapZonePreset = tapZonePreset,
            quickBarSafePaddingDp = (prefs[Keys.QUICK_BAR_SAFE_PADDING_DP] ?: 32).coerceIn(0, 48),
            emrStylusEnabled = prefs[Keys.EMR_STYLUS_ENABLED] ?: true,
            showFooterStatus = prefs[Keys.SHOW_FOOTER_STATUS] ?: true,
            immersiveMode = prefs[Keys.IMMERSIVE_MODE] ?: true,
            volumeKeysTurnPage = prefs[Keys.VOLUME_KEYS_TURN] ?: true,
            orientationLock = orientationLock,
            autoOpenLastBook = prefs[Keys.AUTO_OPEN_LAST_BOOK] ?: false
        )
    }
}
