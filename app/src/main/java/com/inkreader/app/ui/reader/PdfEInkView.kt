package com.inkreader.app.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.inkreader.app.domain.model.BookContent
import com.inkreader.app.domain.model.EInkTheme
import com.inkreader.app.domain.model.PdfFitMode
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.parser.pdf.PdfPageRenderer

/**
 * Zero-animation high-contrast PDF renderer designed specifically for 8.2" 1440x1920 Carta 1200 E-Ink.
 * Features monochrome grayscale contrast sharpening ([ReadingPreferences.pdfContrastBoost]),
 * optional white-margin auto-crop, 0ms page flip, zoom/pan, and hardware key navigation.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PdfEInkView(
    content: BookContent.Pdf,
    pageIndex: Int,
    preferences: ReadingPreferences,
    onPageChanged: (Int) -> Unit,
    onPageTurned: () -> Unit,
    onCenterTap: () -> Unit,
    modifier: Modifier = Modifier,
    externalPageNavSeq: Int = 0,
    externalPageNavDir: Int = 0
) {
    val renderer = remember(content.filePath) { PdfPageRenderer(content.filePath) }
    DisposableEffect(renderer) {
        onDispose { renderer.close() }
    }

    val safePage = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
    val isFitWidth = preferences.pdfFitMode == PdfFitMode.FIT_WIDTH
    val scrollState = rememberScrollState()
    LaunchedEffect(safePage, isFitWidth) {
        if (isFitWidth) scrollState.scrollTo(0)
    }

    var scale by remember(safePage, isFitWidth) { mutableFloatStateOf(1f) }
    var offset by remember(safePage, isFitWidth) { mutableStateOf(Offset.Zero) }
    var dragDeltaPx by remember { mutableFloatStateOf(0f) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, 3.5f)
        scale = newScale
        offset = if (newScale > 1.02f) offset + panChange else Offset.Zero
    }

    val latestOnPageChanged by rememberUpdatedState(onPageChanged)
    val latestOnPageTurned by rememberUpdatedState(onPageTurned)

    fun turnNext() {
        val next = safePage + 1
        if (next < renderer.pageCount) {
            latestOnPageChanged(next)
            latestOnPageTurned()
        }
    }

    fun turnPrev() {
        val prev = safePage - 1
        if (prev >= 0) {
            latestOnPageChanged(prev)
            latestOnPageTurned()
        }
    }

    LaunchedEffect(externalPageNavSeq) {
        if (externalPageNavSeq > 0) {
            if (externalPageNavDir > 0) turnNext()
            else if (externalPageNavDir < 0) turnPrev()
        }
    }

    DisposableEffect(preferences.volumeKeysTurnPage, safePage, renderer.pageCount) {
        KeyNavigationBridge.onVolumeKey = if (preferences.volumeKeysTurnPage) {
            { isNext ->
                if (isNext) turnNext() else turnPrev()
                true
            }
        } else {
            null
        }
        onDispose { KeyNavigationBridge.onVolumeKey = null }
    }

    val density = LocalDensity.current
    val bgColor = remember(preferences.theme) {
        Color(android.graphics.Color.parseColor(preferences.theme.backgroundHex))
    }

    // Luminance grayscale + contrast boost ColorMatrix for razor-sharp PDF text on E-Ink
    val pageFilter = remember(preferences.theme, preferences.pdfContrastBoost) {
        buildEInkPdfColorFilter(
            theme = preferences.theme,
            contrast = preferences.pdfContrastBoost.coerceIn(1.0f, 2.2f)
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .transformable(state = transformState, canPan = { scale > 1.02f })
            .pointerInput(safePage, renderer.pageCount, preferences.tapZonePreset) {
                detectTapGestures { tap ->
                    when (TapZoneResolver.resolve(tap.x, tap.y, size.width, size.height, preferences.tapZonePreset)) {
                        TapZoneAction.PREV_PAGE -> turnPrev()
                        TapZoneAction.NEXT_PAGE -> turnNext()
                        TapZoneAction.TOGGLE_MENU -> onCenterTap()
                    }
                }
            }
            .pointerInput(safePage, renderer.pageCount, scale) {
                if (scale > 1.05f) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragDeltaPx = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragDeltaPx += dragAmount },
                    onDragCancel = { dragDeltaPx = 0f },
                    onDragEnd = {
                        val threshold = size.width * 0.14f
                        when {
                            dragDeltaPx < -threshold -> turnNext()
                            dragDeltaPx > threshold -> turnPrev()
                        }
                        dragDeltaPx = 0f
                    }
                )
            }
    ) {
        val totalWidthPx = with(density) { maxWidth.toPx().toInt() }.coerceAtLeast(320)
        var pageBitmap by remember(safePage, totalWidthPx, preferences.autoCropPdfMargins) {
            mutableStateOf(
                renderer.getCachedPage(
                    pageIndex = safePage,
                    targetWidthPx = totalWidthPx,
                    cropMargins = preferences.autoCropPdfMargins
                )
            )
        }

        LaunchedEffect(safePage, totalWidthPx, preferences.autoCropPdfMargins) {
            if (pageBitmap == null) {
                pageBitmap = renderer.renderPage(
                    pageIndex = safePage,
                    targetWidthPx = totalWidthPx,
                    cropMargins = preferences.autoCropPdfMargins
                )
            }
            renderer.prefetchAdjacent(
                currentPage = safePage,
                targetWidthPx = totalWidthPx,
                cropMargins = preferences.autoCropPdfMargins
            )
        }

        val bmp = pageBitmap
        if (bmp == null) {
            Text(
                text = "Đang dựng trang PDF...",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            val scaleMode = if (isFitWidth) ContentScale.FillWidth else ContentScale.Fit
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isFitWidth) Modifier.verticalScroll(scrollState) else Modifier)
                    .padding(horizontal = 2.dp, vertical = 2.dp)
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    ),
                contentAlignment = if (isFitWidth) Alignment.TopCenter else Alignment.Center
            ) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Trang ${safePage + 1}",
                    contentScale = scaleMode,
                    colorFilter = pageFilter,
                    modifier = if (isFitWidth) Modifier.fillMaxWidth() else Modifier.fillMaxSize()
                )
            }
        }
    }
}

private fun buildEInkPdfColorFilter(theme: EInkTheme, contrast: Float): ColorFilter {
    // Rec. 709 luminance weights for pure grayscale conversion, scaled around center 128 for contrast
    val c = contrast.coerceIn(1.0f, 2.2f)
    val lr = 0.2126f * c
    val lg = 0.7152f * c
    val lb = 0.0722f * c
    val shift = 128f * (1f - c)

    return when (theme) {
        EInkTheme.PURE_WHITE -> ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    lr, lg, lb, 0f, shift,
                    lr, lg, lb, 0f, shift,
                    lr, lg, lb, 0f, shift,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        EInkTheme.WARM_PAPER -> ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    lr * 0.97f, lg * 0.97f, lb * 0.97f, 0f, shift,
                    lr * 0.95f, lg * 0.95f, lb * 0.95f, 0f, shift,
                    lr * 0.90f, lg * 0.90f, lb * 0.90f, 0f, shift,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        EInkTheme.EINK_NIGHT -> ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -lr, -lg, -lb, 0f, 245f - shift,
                    -lr, -lg, -lb, 0f, 245f - shift,
                    -lr, -lg, -lb, 0f, 245f - shift,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }
}
