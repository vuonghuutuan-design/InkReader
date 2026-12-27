package com.inkreader.app.ui.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkreader.app.domain.model.BookContent
import com.inkreader.app.domain.model.Highlight
import com.inkreader.app.domain.model.ReaderFontFamily
import com.inkreader.app.domain.model.ReadingMode
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.domain.model.TextAlignMode
import com.inkreader.app.domain.model.TextReplacement
import com.inkreader.app.parser.LineJoiner
import com.inkreader.app.parser.TextReplacer
import com.inkreader.app.parser.epub.ChapterBlock
import com.inkreader.app.parser.epub.ChapterBlockParser
import com.inkreader.app.parser.epub.SpanStyleType
import com.inkreader.app.parser.epub.TextSpan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Zero-animation Native Compose book renderer tailored specifically for monochrome Carta 1200 E-Ink.
 * Features crisp ink weight boost ([ReadingPreferences.boldWeightBoost]), instant 0ms page flip,
 * underline-clear E-Ink highlights, and optional 2-column landscape reading.
 */
@Composable
fun EInkBookView(
    content: BookContent.Reflowable,
    chapterIndex: Int,
    initialProgressInChapter: Float,
    jumpSeq: Long,
    chapterHighlights: List<Highlight>,
    preferences: ReadingPreferences,
    onProgressChanged: (chapterIndex: Int, progressInChapter: Float) -> Unit,
    onNavigateChapter: (targetChapterIndex: Int, startAtEnd: Boolean) -> Unit,
    onSelectionChanged: (text: String, progressInChapter: Float) -> Unit,
    onHighlightTapped: (Long) -> Unit,
    onPageTurned: () -> Unit,
    onCenterTap: () -> Unit,
    modifier: Modifier = Modifier,
    textReplacements: List<TextReplacement> = emptyList(),
    externalPageNavSeq: Int = 0,
    externalPageNavDir: Int = 0,
    onPageStatusChanged: (page1Based: Int, totalPages: Int) -> Unit = { _, _ -> },
    onPageKeyChanged: (String) -> Unit = {}
) {
    val safeChapterIndex = chapterIndex.coerceIn(0, (content.chapters.size - 1).coerceAtLeast(0))
    val chapter = content.chapters.getOrNull(safeChapterIndex) ?: return
    val baseDir = remember(content.baseDir) { File(content.baseDir).canonicalFile }

    val loadState by produceState<EInkChapterLoadState>(
        initialValue = EInkChapterLoadState.Loading,
        baseDir.path,
        chapter.relativePath
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val chapterFile = File(baseDir, chapter.relativePath).canonicalFile
                val basePrefix = baseDir.path + File.separator
                if (!chapterFile.path.startsWith(basePrefix) || !chapterFile.exists() || chapterFile.isDirectory) {
                    EInkChapterLoadState.Error("Không tìm thấy tệp chương: ${chapter.relativePath}")
                } else {
                    val blocks = ChapterBlockParser.parseFile(baseDir, chapter.relativePath)
                    if (blocks.isEmpty()) {
                        EInkChapterLoadState.Ready(
                            listOf(
                                ChapterBlock.Paragraph(
                                    text = "(Chương này không có nội dung văn bản)",
                                    spans = emptyList(),
                                    startChar = 0,
                                    endChar = 1
                                )
                            )
                        )
                    } else {
                        EInkChapterLoadState.Ready(blocks)
                    }
                }
            }.getOrElse { err ->
                EInkChapterLoadState.Error(err.message ?: "Không đọc được chương")
            }
        }
    }

    val bgColor = remember(preferences.theme) {
        Color(android.graphics.Color.parseColor(preferences.theme.backgroundHex))
    }
    val fgColor = remember(preferences.theme) {
        Color(android.graphics.Color.parseColor(preferences.theme.textHex))
    }
    val borderColor = remember(preferences.theme) {
        Color(android.graphics.Color.parseColor(preferences.theme.borderHex))
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        when (val state = loadState) {
            is EInkChapterLoadState.Loading -> {
                Text(
                    text = "Đang tải chương...",
                    color = fgColor,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            is EInkChapterLoadState.Error -> {
                Text(
                    text = state.message,
                    color = fgColor,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }

            is EInkChapterLoadState.Ready -> {
                val density = LocalDensity.current
                val coroutineScope = rememberCoroutineScope()

                val totalWidthPx = with(density) { maxWidth.toPx().toInt() }.coerceAtLeast(160)
                val totalHeightPx = with(density) { maxHeight.toPx().toInt() }.coerceAtLeast(120)
                val useDualPage = preferences.readingMode == ReadingMode.PAGED &&
                    preferences.twoColumnsInLandscape &&
                    totalWidthPx > totalHeightPx * 1.15f &&
                    maxWidth >= 700.dp

                val marginX = preferences.marginHorizontalDp.dp
                val marginY = preferences.marginVerticalDp.dp
                val marginXPx = with(density) { marginX.toPx().toInt() }
                val marginYPx = with(density) { marginY.toPx().toInt() }
                val centerGapDp = 28.dp
                val centerGapPx = with(density) { centerGapDp.toPx().toInt() }

                val pageWidthPx = if (useDualPage) {
                    ((totalWidthPx - marginXPx * 2 - centerGapPx) / 2).coerceAtLeast(120)
                } else {
                    (totalWidthPx - marginXPx * 2).coerceAtLeast(120)
                }
                val pageHeightPx = (totalHeightPx - marginYPx * 2).coerceAtLeast(120)

                val fontFamily = remember(preferences.fontFamily) {
                    when (preferences.fontFamily) {
                        ReaderFontFamily.SERIF -> FontFamily.Serif
                        ReaderFontFamily.SANS -> FontFamily.SansSerif
                        ReaderFontFamily.MONO -> FontFamily.Monospace
                    }
                }
                val bodyFontWeight = remember(preferences.boldWeightBoost) {
                    when (preferences.boldWeightBoost) {
                        1 -> FontWeight.Medium
                        2 -> FontWeight.SemiBold
                        else -> FontWeight.Normal
                    }
                }
                val resolvedAlign = remember(preferences.textAlignMode) {
                    when (preferences.textAlignMode) {
                        TextAlignMode.LEFT -> TextAlign.Start
                        TextAlignMode.JUSTIFY -> TextAlign.Justify
                    }
                }
                val bodyStyle = remember(
                    fontFamily,
                    bodyFontWeight,
                    preferences.fontSizeSp,
                    preferences.lineHeight,
                    fgColor,
                    resolvedAlign
                ) {
                    TextStyle(
                        fontFamily = fontFamily,
                        fontWeight = bodyFontWeight,
                        fontSize = preferences.fontSizeSp.sp,
                        lineHeight = (preferences.fontSizeSp * preferences.lineHeight).sp,
                        color = fgColor,
                        textAlign = resolvedAlign
                    )
                }
                val textMeasurer = rememberTextMeasurer(cacheSize = 64)
                val blockSpacingPx = with(density) { preferences.paragraphSpacingDp.dp.toPx().toInt() }

                val displayBlocks = remember(state.blocks, textReplacements, preferences.autoJoinBrokenLines) {
                    val hasActiveRule = textReplacements.any { it.enabled && it.sourcePattern.isNotEmpty() }
                    val needsJoin = preferences.autoJoinBrokenLines && state.blocks.any {
                        it is ChapterBlock.Paragraph && (it.text.contains('\n') || it.text.contains('\r'))
                    }
                    if (!hasActiveRule && !needsJoin) {
                        state.blocks
                    } else {
                        var offset = 0
                        state.blocks.map { block ->
                            when (block) {
                                is ChapterBlock.Heading -> {
                                    val replaced = if (hasActiveRule) TextReplacer.apply(block.text, textReplacements) else block.text
                                    val len = replaced.length.coerceAtLeast(1)
                                    block.copy(text = replaced, startChar = offset, endChar = offset + len)
                                        .also { offset += len + 1 }
                                }
                                is ChapterBlock.Paragraph -> {
                                    val baseText = if (preferences.autoJoinBrokenLines &&
                                        (block.text.contains('\n') || block.text.contains('\r'))
                                    ) {
                                        LineJoiner.joinBrokenLines(block.text)
                                    } else block.text
                                    val baseSpans = if (baseText.length != block.text.length) emptyList() else block.spans
                                    val (replacedText, replacedSpans) = if (hasActiveRule) {
                                        TextReplacer.applyWithSpans(baseText, baseSpans, textReplacements)
                                    } else baseText to baseSpans
                                    val len = replacedText.length.coerceAtLeast(1)
                                    block.copy(text = replacedText, spans = replacedSpans, startChar = offset, endChar = offset + len)
                                        .also { offset += len + 1 }
                                }
                                is ChapterBlock.Image -> block.copy(startChar = offset, endChar = offset + 1).also { offset += 2 }
                                is ChapterBlock.Divider -> block.copy(startChar = offset, endChar = offset + 1).also { offset += 2 }
                            }
                        }
                    }
                }

                val latestOnPageStatus by rememberUpdatedState(onPageStatusChanged)
                val latestOnProgress by rememberUpdatedState(onProgressChanged)
                val latestOnChapter by rememberUpdatedState(onNavigateChapter)
                val latestOnSelection by rememberUpdatedState(onSelectionChanged)
                val latestOnHighlightTap by rememberUpdatedState(onHighlightTapped)
                val latestOnPageTurned by rememberUpdatedState(onPageTurned)
                val latestOnCenterTap by rememberUpdatedState(onCenterTap)
                val latestOnPageKey by rememberUpdatedState(onPageKeyChanged)

                val totalChars = remember(displayBlocks) {
                    (displayBlocks.lastOrNull()?.endChar ?: 1).coerceAtLeast(1)
                }

                if (preferences.readingMode == ReadingMode.VERTICAL_SCROLL) {
                    val listState = rememberLazyListState()
                    val scrollInitialized = remember(safeChapterIndex) { mutableStateOf(false) }

                    LaunchedEffect(safeChapterIndex, displayBlocks.size) {
                        if (!scrollInitialized.value && displayBlocks.isNotEmpty()) {
                            scrollInitialized.value = true
                            val targetIdx = (initialProgressInChapter * (displayBlocks.size - 1))
                                .toInt().coerceIn(0, displayBlocks.lastIndex)
                            listState.scrollToItem(targetIdx)
                        }
                    }
                    LaunchedEffect(jumpSeq) {
                        if (jumpSeq > 0L && displayBlocks.isNotEmpty()) {
                            val targetIdx = (initialProgressInChapter * (displayBlocks.size - 1))
                                .toInt().coerceIn(0, displayBlocks.lastIndex)
                            listState.scrollToItem(targetIdx)
                        }
                    }
                    LaunchedEffect(externalPageNavSeq) {
                        if (externalPageNavSeq > 0 && externalPageNavDir != 0) {
                            val delta = if (externalPageNavDir > 0) (totalHeightPx * 0.78f) else -(totalHeightPx * 0.78f)
                            listState.scrollBy(delta)
                            latestOnPageTurned()
                        }
                    }
                    LaunchedEffect(listState, safeChapterIndex, displayBlocks) {
                        snapshotFlow {
                            val total = displayBlocks.size.coerceAtLeast(1)
                            listState.firstVisibleItemIndex.coerceIn(0, total - 1)
                        }.distinctUntilChanged().collect { firstIdx ->
                            val total = displayBlocks.size.coerceAtLeast(1)
                            val ratio = if (total <= 1) 0f else firstIdx.toFloat() / (total - 1).toFloat()
                            latestOnProgress(safeChapterIndex, ratio.coerceIn(0f, 1f))
                            latestOnPageStatus(firstIdx + 1, total)
                        }
                    }
                    DisposableEffect(preferences.volumeKeysTurnPage, listState) {
                        KeyNavigationBridge.onVolumeKey = if (preferences.volumeKeysTurnPage) {
                            { isNext ->
                                coroutineScope.launch {
                                    val delta = if (isNext) (totalHeightPx * 0.78f) else -(totalHeightPx * 0.78f)
                                    listState.scrollBy(delta)
                                    latestOnPageTurned()
                                }
                                true
                            }
                        } else null
                        onDispose { KeyNavigationBridge.onVolumeKey = null }
                    }

                    val grayscaleFilter = remember {
                        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                    }

                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = marginX, vertical = marginY),
                        verticalArrangement = Arrangement.spacedBy(preferences.paragraphSpacingDp.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) { detectTapGestures(onTap = { latestOnCenterTap() }) }
                    ) {
                        itemsIndexed(displayBlocks) { _, block ->
                            when (block) {
                                is ChapterBlock.Divider -> HorizontalDivider(color = borderColor, modifier = Modifier.padding(vertical = 8.dp))
                                is ChapterBlock.Image -> {
                                    val bitmap by produceState<Bitmap?>(null, baseDir.path, block.relativePath, pageWidthPx) {
                                        value = withContext(Dispatchers.IO) { EpubImageCache.load(baseDir, block.relativePath, pageWidthPx) }
                                    }
                                    if (bitmap != null) {
                                        Image(
                                            bitmap = bitmap!!.asImageBitmap(),
                                            contentDescription = block.alt,
                                            contentScale = ContentScale.Fit,
                                            colorFilter = grayscaleFilter,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(with(density) { (pageHeightPx * 0.55f).toDp() })
                                                .padding(vertical = 4.dp)
                                        )
                                    }
                                }
                                is ChapterBlock.Heading -> {
                                    val scale = when (block.level) {
                                        1 -> 1.40f
                                        2 -> 1.24f
                                        else -> 1.12f
                                    }
                                    Text(
                                        text = block.text,
                                        style = bodyStyle.copy(
                                            fontSize = (bodyStyle.fontSize.value * scale).sp,
                                            lineHeight = (bodyStyle.fontSize.value * scale * 1.28f).sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Start
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                is ChapterBlock.Paragraph -> {
                                    val displayText = if (block.isListItem) "• ${block.text}" else block.text
                                    val shift = if (block.isListItem) 2 else 0
                                    val shiftedSpans = if (shift == 0) block.spans else block.spans.map { it.copy(start = it.start + shift, end = it.end + shift) }
                                    val (annotated, primaryHl) = buildEInkStyledText(
                                        raw = displayText,
                                        spans = shiftedSpans,
                                        isQuote = block.isQuote,
                                        highlights = chapterHighlights,
                                        fgColor = fgColor,
                                        isDark = preferences.theme.isDark
                                    )
                                    Text(
                                        text = annotated,
                                        style = if (block.isQuote) bodyStyle.copy(fontStyle = FontStyle.Italic, textAlign = TextAlign.Start) else bodyStyle,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = if (block.isQuote) 12.dp else if (block.isListItem) 10.dp else 0.dp)
                                            .pointerInput(block.startChar, primaryHl) {
                                                detectTapGestures(
                                                    onTap = { if (primaryHl != null) latestOnHighlightTap(primaryHl) else latestOnCenterTap() },
                                                    onLongPress = {
                                                        if (annotated.text.isNotBlank()) {
                                                            if (primaryHl != null) latestOnHighlightTap(primaryHl)
                                                            else {
                                                                val ratio = (block.startChar.toFloat() / totalChars.toFloat()).coerceIn(0f, 1f)
                                                                latestOnSelection(annotated.text.take(400), ratio)
                                                            }
                                                        }
                                                    }
                                                )
                                            }
                                    )
                                }
                            }
                        }
                    }
                } else if (preferences.useBitmapPageEngine && !useDualPage) {
                    val engineState by produceState<EInkPageBitmapEngine?>(
                        initialValue = null,
                        displayBlocks,
                        chapterHighlights,
                        totalWidthPx,
                        totalHeightPx,
                        preferences.theme,
                        preferences.fontFamily,
                        preferences.fontSizeSp,
                        preferences.lineHeight,
                        preferences.boldWeightBoost,
                        preferences.emboldenStrokeWidth,
                        preferences.marginHorizontalDp,
                        preferences.marginVerticalDp,
                        preferences.paragraphSpacingDp,
                        preferences.textAlignMode,
                        baseDir.path
                    ) {
                        val built = EInkPageBitmapEngine.build(
                            blocks = displayBlocks,
                            highlights = chapterHighlights,
                            preferences = preferences,
                            canvasWidthPx = totalWidthPx,
                            canvasHeightPx = totalHeightPx,
                            density = density.density,
                            scaledDensity = density.density * density.fontScale,
                            baseDir = baseDir
                        )
                        value = built
                        awaitDispose { built.clear() }
                    }

                    val engine = engineState
                    if (engine == null) {
                        Text(
                            text = "Đang chuẩn bị trang E-Ink...",
                            color = fgColor,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    } else {
                        var currentPageIndex by remember(safeChapterIndex) {
                            mutableIntStateOf(engine.findPageForRatio(totalChars, initialProgressInChapter))
                        }
                        var anchorChar by remember(safeChapterIndex) {
                            mutableIntStateOf((initialProgressInChapter * totalChars).toInt().coerceIn(0, totalChars))
                        }

                        LaunchedEffect(engine) {
                            currentPageIndex = engine.findPageForChar(anchorChar)
                        }

                        LaunchedEffect(jumpSeq, engine) {
                            if (jumpSeq > 0L) {
                                val targetChar = (initialProgressInChapter * totalChars).toInt().coerceIn(0, totalChars)
                                anchorChar = targetChar
                                currentPageIndex = engine.findPageForChar(targetChar)
                            }
                        }

                        val safePageIndex = currentPageIndex.coerceIn(0, (engine.pageCount - 1).coerceAtLeast(0))
                        var currentBitmap by remember(engine, safePageIndex) {
                            mutableStateOf(engine.getCached(safePageIndex))
                        }

                        LaunchedEffect(engine, safePageIndex) {
                            latestOnPageStatus(safePageIndex + 1, engine.pageCount.coerceAtLeast(1))
                            latestOnPageKey("ch_${safeChapterIndex}_p_${safePageIndex}")
                            if (currentBitmap == null) {
                                currentBitmap = engine.renderPage(safePageIndex)
                            }
                            engine.prefetchAdjacent(safePageIndex, this)
                        }

                        fun goToBitmapPage(newIndex: Int) {
                            val clamped = newIndex.coerceIn(0, (engine.pageCount - 1).coerceAtLeast(0))
                            if (clamped != currentPageIndex) {
                                currentPageIndex = clamped
                                val spec = engine.pageSpecs.getOrNull(clamped)
                                if (spec != null) {
                                    anchorChar = spec.startChar
                                    val ratio = if (engine.pageCount <= 1) 0f else clamped.toFloat() / (engine.pageCount - 1).toFloat()
                                    latestOnProgress(safeChapterIndex, ratio.coerceIn(0f, 1f))
                                }
                                latestOnPageTurned()
                            }
                        }

                        fun turnNextBitmap() {
                            if (safePageIndex + 1 < engine.pageCount) {
                                goToBitmapPage(safePageIndex + 1)
                            } else if (safeChapterIndex + 1 < content.chapters.size) {
                                latestOnChapter(safeChapterIndex + 1, false)
                                latestOnPageTurned()
                            }
                        }

                        fun turnPrevBitmap() {
                            if (safePageIndex > 0) {
                                goToBitmapPage(safePageIndex - 1)
                            } else if (safeChapterIndex > 0) {
                                latestOnChapter(safeChapterIndex - 1, true)
                                latestOnPageTurned()
                            }
                        }

                        LaunchedEffect(externalPageNavSeq) {
                            if (externalPageNavSeq > 0) {
                                if (externalPageNavDir > 0) turnNextBitmap()
                                else if (externalPageNavDir < 0) turnPrevBitmap()
                            }
                        }

                        DisposableEffect(preferences.volumeKeysTurnPage, safePageIndex, engine.pageCount, safeChapterIndex) {
                            KeyNavigationBridge.onVolumeKey = if (preferences.volumeKeysTurnPage) {
                                { isNext ->
                                    if (isNext) turnNextBitmap() else turnPrevBitmap()
                                    true
                                }
                            } else null
                            onDispose { KeyNavigationBridge.onVolumeKey = null }
                        }

                        val bgColorInt = remember(preferences.theme) {
                            android.graphics.Color.parseColor(preferences.theme.backgroundHex)
                        }

                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                EInkBitmapPageView(ctx).apply {
                                    backgroundColorInt = bgColorInt
                                    tapZonePreset = preferences.tapZonePreset
                                }
                            },
                            update = { view ->
                                view.backgroundColorInt = bgColorInt
                                view.tapZonePreset = preferences.tapZonePreset
                                view.pageBitmap = currentBitmap
                                view.onTapAction = { action ->
                                    when (action) {
                                        TapZoneAction.PREV_PAGE -> turnPrevBitmap()
                                        TapZoneAction.NEXT_PAGE -> turnNextBitmap()
                                        TapZoneAction.TOGGLE_MENU -> latestOnCenterTap()
                                    }
                                }
                                view.onLongPressAt = { lx, ly ->
                                    val hit = engine.hitTestTextAt(safePageIndex, lx, ly)
                                    if (hit != null) {
                                        if (hit.primaryHighlightId != null) {
                                            latestOnHighlightTap(hit.primaryHighlightId)
                                        } else {
                                            val ratio = (hit.charOffset.toFloat() / totalChars.toFloat()).coerceIn(0f, 1f)
                                            latestOnSelection(hit.text, ratio)
                                        }
                                    }
                                }
                            }
                        )
                    }
                } else {
                    val pages = remember(
                        displayBlocks,
                        pageWidthPx,
                        pageHeightPx,
                        bodyStyle,
                        chapterHighlights,
                        blockSpacingPx,
                        preferences.paragraphSpacingDp,
                        preferences.theme
                    ) {
                        paginateBlocks(
                            blocks = displayBlocks,
                            textMeasurer = textMeasurer,
                            bodyStyle = bodyStyle,
                            fgColor = fgColor,
                            isDark = preferences.theme.isDark,
                            highlights = chapterHighlights,
                            pageWidthPx = pageWidthPx,
                            pageHeightPx = pageHeightPx,
                            blockSpacingPx = blockSpacingPx,
                            paragraphSpacingDp = preferences.paragraphSpacingDp
                        )
                    }

                    var currentPageIndex by remember(safeChapterIndex) {
                        mutableIntStateOf(findPageForRatio(pages, totalChars, initialProgressInChapter))
                    }
                    var anchorChar by remember(safeChapterIndex) {
                        mutableIntStateOf((initialProgressInChapter * totalChars).toInt().coerceIn(0, totalChars))
                    }

                    LaunchedEffect(pages) {
                        val mapped = findPageForChar(pages, anchorChar)
                        currentPageIndex = if (useDualPage) (mapped / 2) * 2 else mapped
                    }

                    LaunchedEffect(jumpSeq) {
                        if (jumpSeq > 0L) {
                            val targetChar = (initialProgressInChapter * totalChars).toInt().coerceIn(0, totalChars)
                            anchorChar = targetChar
                            val mapped = findPageForChar(pages, targetChar)
                            currentPageIndex = if (useDualPage) (mapped / 2) * 2 else mapped
                        }
                    }

                    val step = if (useDualPage) 2 else 1
                    val leftIndex = if (useDualPage) {
                        ((currentPageIndex / 2) * 2).coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                    } else {
                        currentPageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                    }
                    val rightIndex = if (useDualPage && leftIndex + 1 < pages.size) leftIndex + 1 else null

                    LaunchedEffect(leftIndex, pages.size) {
                        latestOnPageStatus(leftIndex + 1, pages.size.coerceAtLeast(1))
                        latestOnPageKey("ch_${safeChapterIndex}_p_${leftIndex}")
                    }

                    fun goToPage(newIndex: Int) {
                        val clamped = newIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                        val aligned = if (useDualPage) (clamped / 2) * 2 else clamped
                        if (aligned != currentPageIndex) {
                            currentPageIndex = aligned
                            val page = pages.getOrNull(aligned)
                            if (page != null) {
                                anchorChar = page.startChar
                                val ratio = if (pages.size <= 1) 0f else aligned.toFloat() / (pages.size - 1).toFloat()
                                latestOnProgress(safeChapterIndex, ratio.coerceIn(0f, 1f))
                            }
                            latestOnPageTurned()
                        }
                    }

                    fun turnNext() {
                        if (leftIndex + step < pages.size) {
                            goToPage(leftIndex + step)
                        } else if (safeChapterIndex + 1 < content.chapters.size) {
                            latestOnChapter(safeChapterIndex + 1, false)
                            latestOnPageTurned()
                        }
                    }

                    fun turnPrev() {
                        if (leftIndex > 0) {
                            goToPage(leftIndex - step)
                        } else if (safeChapterIndex > 0) {
                            latestOnChapter(safeChapterIndex - 1, true)
                            latestOnPageTurned()
                        }
                    }

                    LaunchedEffect(externalPageNavSeq) {
                        if (externalPageNavSeq > 0) {
                            if (externalPageNavDir > 0) turnNext()
                            else if (externalPageNavDir < 0) turnPrev()
                        }
                    }

                    DisposableEffect(preferences.volumeKeysTurnPage, leftIndex, step, pages.size, safeChapterIndex) {
                        KeyNavigationBridge.onVolumeKey = if (preferences.volumeKeysTurnPage) {
                            { isNext ->
                                if (isNext) turnNext() else turnPrev()
                                true
                            }
                        } else null
                        onDispose { KeyNavigationBridge.onVolumeKey = null }
                    }

                    var dragDeltaPx by remember { mutableFloatStateOf(0f) }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(leftIndex, step, pages.size, safeChapterIndex, content.chapters.size, preferences.tapZonePreset) {
                                detectTapGestures { tap ->
                                    when (TapZoneResolver.resolve(tap.x, tap.y, size.width, size.height, preferences.tapZonePreset)) {
                                        TapZoneAction.PREV_PAGE -> turnPrev()
                                        TapZoneAction.NEXT_PAGE -> turnNext()
                                        TapZoneAction.TOGGLE_MENU -> latestOnCenterTap()
                                    }
                                }
                            }
                            .pointerInput(leftIndex, step, pages.size, safeChapterIndex, content.chapters.size) {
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
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = marginX, vertical = marginY)
                        ) {
                            val handleRootTap: (Float, Long?) -> Unit = { rootX, hlId ->
                                val ratioX = rootX / totalWidthPx.toFloat().coerceAtLeast(1f)
                                when {
                                    ratioX < 0.28f -> turnPrev()
                                    ratioX > 0.72f -> turnNext()
                                    hlId != null -> latestOnHighlightTap(hlId)
                                    else -> latestOnCenterTap()
                                }
                            }

                            val colWidthDp = with(density) { pageWidthPx.toDp() }
                            val rightStartXPx = marginXPx + pageWidthPx + centerGapPx

                            EInkPageColumn(
                                page = pages.getOrNull(leftIndex),
                                baseDir = baseDir,
                                columnStartXPx = marginXPx,
                                pageWidthPx = pageWidthPx,
                                pageHeightPx = pageHeightPx,
                                borderColor = borderColor,
                                onTapText = handleRootTap,
                                onLongPressText = { text, charOffset ->
                                    val ratio = (charOffset.toFloat() / totalChars.toFloat()).coerceIn(0f, 1f)
                                    latestOnSelection(text, ratio)
                                },
                                onHighlightTap = { hlId -> latestOnHighlightTap(hlId) },
                                modifier = if (useDualPage) {
                                    Modifier.width(colWidthDp).fillMaxHeight()
                                } else {
                                    Modifier.weight(1f).fillMaxHeight()
                                }
                            )

                            if (useDualPage) {
                                Spacer(Modifier.width(centerGapDp))
                                EInkPageColumn(
                                    page = rightIndex?.let { pages.getOrNull(it) },
                                    baseDir = baseDir,
                                    columnStartXPx = rightStartXPx,
                                    pageWidthPx = pageWidthPx,
                                    pageHeightPx = pageHeightPx,
                                    borderColor = borderColor,
                                    onTapText = handleRootTap,
                                    onLongPressText = { text, charOffset ->
                                        val ratio = (charOffset.toFloat() / totalChars.toFloat()).coerceIn(0f, 1f)
                                        latestOnSelection(text, ratio)
                                    },
                                    onHighlightTap = { hlId -> latestOnHighlightTap(hlId) },
                                    modifier = Modifier.width(colWidthDp).fillMaxHeight()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EInkPageColumn(
    page: EInkReaderPage?,
    baseDir: File,
    columnStartXPx: Int,
    pageWidthPx: Int,
    pageHeightPx: Int,
    borderColor: Color,
    onTapText: (rootX: Float, highlightId: Long?) -> Unit,
    onLongPressText: (text: String, charOffset: Int) -> Unit,
    onHighlightTap: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val grayscaleFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    }
    Column(modifier = modifier) {
        page?.slices?.forEach { slice ->
            when (slice) {
                is EInkPageSlice.Text -> {
                    val plain = slice.annotated.text
                    val startIndentDp = if (slice.isQuote) 12.dp else if (slice.isListItem) 10.dp else 0.dp
                    val startIndentPx = with(density) { startIndentDp.toPx() }
                    Text(
                        text = slice.annotated,
                        style = slice.style,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = startIndentDp, bottom = slice.bottomGapDp.dp)
                            .pointerInput(slice.startChar, slice.primaryHighlightId, columnStartXPx) {
                                detectTapGestures(
                                    onTap = { local ->
                                        onTapText(columnStartXPx + startIndentPx + local.x, slice.primaryHighlightId)
                                    },
                                    onLongPress = {
                                        if (plain.isNotBlank()) {
                                            if (slice.primaryHighlightId != null) {
                                                onHighlightTap(slice.primaryHighlightId)
                                            } else {
                                                onLongPressText(plain.take(400), slice.startChar)
                                            }
                                        }
                                    }
                                )
                            }
                    )
                }

                is EInkPageSlice.Divider -> {
                    HorizontalDivider(color = borderColor, modifier = Modifier.padding(vertical = 10.dp))
                }

                is EInkPageSlice.Image -> {
                    val bitmap by produceState<Bitmap?>(null, baseDir.path, slice.relativePath, pageWidthPx) {
                        value = withContext(Dispatchers.IO) {
                            EpubImageCache.load(baseDir, slice.relativePath, pageWidthPx)
                        }
                    }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap!!.asImageBitmap(),
                            contentDescription = slice.alt,
                            contentScale = ContentScale.Fit,
                            colorFilter = grayscaleFilter,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(with(density) { (pageHeightPx * 0.55f).toDp() })
                                .padding(vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

private sealed interface EInkChapterLoadState {
    data object Loading : EInkChapterLoadState
    data class Ready(val blocks: List<ChapterBlock>) : EInkChapterLoadState
    data class Error(val message: String) : EInkChapterLoadState
}

private data class EInkReaderPage(
    val slices: List<EInkPageSlice>,
    val startChar: Int,
    val endChar: Int
)

private sealed interface EInkPageSlice {
    val startChar: Int

    data class Text(
        val annotated: AnnotatedString,
        val style: TextStyle,
        val bottomGapDp: Int,
        val isQuote: Boolean,
        val isListItem: Boolean,
        val primaryHighlightId: Long?,
        override val startChar: Int
    ) : EInkPageSlice

    data class Image(
        val relativePath: String,
        val alt: String,
        override val startChar: Int
    ) : EInkPageSlice

    data class Divider(
        override val startChar: Int
    ) : EInkPageSlice
}

private fun paginateBlocks(
    blocks: List<ChapterBlock>,
    textMeasurer: TextMeasurer,
    bodyStyle: TextStyle,
    fgColor: Color,
    isDark: Boolean,
    highlights: List<Highlight>,
    pageWidthPx: Int,
    pageHeightPx: Int,
    blockSpacingPx: Int,
    paragraphSpacingDp: Int
): List<EInkReaderPage> {
    val pages = mutableListOf<EInkReaderPage>()
    val currentSlices = mutableListOf<EInkPageSlice>()
    var usedHeight = 0
    var pageStartChar = blocks.firstOrNull()?.startChar ?: 0
    var pageEndChar = pageStartChar

    fun flushPage() {
        if (currentSlices.isNotEmpty()) {
            pages += EInkReaderPage(currentSlices.toList(), pageStartChar, pageEndChar)
            currentSlices.clear()
        }
        usedHeight = 0
    }

    for (block in blocks) {
        when (block) {
            is ChapterBlock.Divider -> {
                val needed = blockSpacingPx * 2 + 4
                if (currentSlices.isNotEmpty() && usedHeight + needed > pageHeightPx) {
                    flushPage()
                    pageStartChar = block.startChar
                }
                if (currentSlices.isEmpty()) pageStartChar = block.startChar
                currentSlices += EInkPageSlice.Divider(block.startChar)
                usedHeight += needed
                pageEndChar = block.endChar
            }

            is ChapterBlock.Image -> {
                val estHeight = (pageHeightPx * 0.56f).toInt().coerceAtLeast(160)
                if (currentSlices.isNotEmpty() && usedHeight + estHeight > pageHeightPx) flushPage()
                if (currentSlices.isEmpty()) pageStartChar = block.startChar
                currentSlices += EInkPageSlice.Image(block.relativePath, block.alt, block.startChar)
                usedHeight += estHeight + blockSpacingPx
                pageEndChar = block.endChar
            }

            is ChapterBlock.Heading -> {
                val scale = when (block.level) {
                    1 -> 1.40f
                    2 -> 1.24f
                    else -> 1.12f
                }
                val headingStyle = bodyStyle.copy(
                    fontSize = (bodyStyle.fontSize.value * scale).sp,
                    lineHeight = (bodyStyle.fontSize.value * scale * 1.28f).sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Start
                )
                val (annotated, primaryHl) = buildEInkStyledText(
                    raw = block.text,
                    spans = emptyList(),
                    isQuote = false,
                    highlights = highlights,
                    fgColor = fgColor,
                    isDark = isDark
                )
                val layout = textMeasurer.measure(
                    text = annotated,
                    style = headingStyle,
                    constraints = Constraints(maxWidth = pageWidthPx)
                )
                val needed = layout.size.height + blockSpacingPx
                if (currentSlices.isNotEmpty() && usedHeight + needed > pageHeightPx) flushPage()
                if (currentSlices.isEmpty()) pageStartChar = block.startChar
                currentSlices += EInkPageSlice.Text(
                    annotated = annotated,
                    style = headingStyle,
                    bottomGapDp = paragraphSpacingDp.coerceAtLeast(6),
                    isQuote = false,
                    isListItem = false,
                    primaryHighlightId = primaryHl,
                    startChar = block.startChar
                )
                usedHeight += needed
                pageEndChar = block.endChar
            }

            is ChapterBlock.Paragraph -> {
                val displayText = if (block.isListItem) "• ${block.text}" else block.text
                val shift = if (block.isListItem) 2 else 0
                val shiftedSpans = if (shift == 0) block.spans else block.spans.map { it.copy(start = it.start + shift, end = it.end + shift) }
                val paraStyle = if (block.isQuote) bodyStyle.copy(fontStyle = FontStyle.Italic, textAlign = TextAlign.Start) else bodyStyle

                var remainingStart = 0
                val totalLen = displayText.length
                while (remainingStart < totalLen) {
                    val subText = displayText.substring(remainingStart)
                    val subSpans = shiftedSpans.mapNotNull { sp ->
                        val s = (sp.start - remainingStart).coerceAtLeast(0)
                        val e = (sp.end - remainingStart).coerceAtMost(subText.length)
                        if (e > s) TextSpan(s, e, sp.type) else null
                    }
                    val (annotated, primaryHl) = buildEInkStyledText(
                        raw = subText,
                        spans = subSpans,
                        isQuote = block.isQuote,
                        highlights = highlights,
                        fgColor = fgColor,
                        isDark = isDark
                    )
                    val maxW = if (block.isQuote || block.isListItem) (pageWidthPx - 24).coerceAtLeast(100) else pageWidthPx
                    val layout = textMeasurer.measure(
                        text = annotated,
                        style = paraStyle,
                        constraints = Constraints(maxWidth = maxW)
                    )
                    val available = pageHeightPx - usedHeight
                    val fullH = layout.size.height

                    if (fullH <= available) {
                        if (currentSlices.isEmpty()) pageStartChar = block.startChar + remainingStart
                        currentSlices += EInkPageSlice.Text(
                            annotated = annotated,
                            style = paraStyle,
                            bottomGapDp = paragraphSpacingDp,
                            isQuote = block.isQuote,
                            isListItem = block.isListItem,
                            primaryHighlightId = primaryHl,
                            startChar = block.startChar + remainingStart
                        )
                        usedHeight += fullH + blockSpacingPx
                        pageEndChar = block.endChar
                        break
                    }

                    var lastFitLine = -1
                    for (line in 0 until layout.lineCount) {
                        if (layout.getLineBottom(line) <= available) lastFitLine = line else break
                    }

                    if (lastFitLine >= 0) {
                        val splitEnd = layout.getLineEnd(lastFitLine, visibleEnd = true).coerceIn(1, subText.length)
                        if (currentSlices.isEmpty()) pageStartChar = block.startChar + remainingStart
                        currentSlices += EInkPageSlice.Text(
                            annotated = annotated.subSequence(0, splitEnd),
                            style = paraStyle,
                            bottomGapDp = 0,
                            isQuote = block.isQuote,
                            isListItem = block.isListItem,
                            primaryHighlightId = primaryHl,
                            startChar = block.startChar + remainingStart
                        )
                        pageEndChar = block.startChar + remainingStart + splitEnd
                        flushPage()
                        remainingStart += splitEnd
                        while (remainingStart < totalLen && displayText[remainingStart].isWhitespace()) remainingStart++
                    } else if (currentSlices.isNotEmpty()) {
                        flushPage()
                    } else {
                        val splitEnd = layout.getLineEnd(0, visibleEnd = true).coerceIn(1, subText.length)
                        pageStartChar = block.startChar + remainingStart
                        currentSlices += EInkPageSlice.Text(
                            annotated = annotated.subSequence(0, splitEnd),
                            style = paraStyle,
                            bottomGapDp = 0,
                            isQuote = block.isQuote,
                            isListItem = block.isListItem,
                            primaryHighlightId = primaryHl,
                            startChar = block.startChar + remainingStart
                        )
                        pageEndChar = block.startChar + remainingStart + splitEnd
                        flushPage()
                        remainingStart += splitEnd
                    }
                }
            }
        }
    }

    flushPage()
    if (pages.isEmpty()) pages += EInkReaderPage(emptyList(), 0, 1)
    return pages
}

private fun buildEInkStyledText(
    raw: String,
    spans: List<TextSpan>,
    isQuote: Boolean,
    highlights: List<Highlight>,
    fgColor: Color,
    isDark: Boolean
): Pair<AnnotatedString, Long?> {
    var matchedHighlightId: Long? = null
    val hlBg = if (isDark) Color(0xFF333333) else Color(0xFFE0E0E0)
    val annotated = buildAnnotatedString {
        append(raw)
        if (isQuote) {
            addStyle(SpanStyle(color = fgColor), 0, raw.length)
        }
        for (sp in spans) {
            val s = sp.start.coerceIn(0, raw.length)
            val e = sp.end.coerceIn(s, raw.length)
            if (e > s) {
                when (sp.type) {
                    SpanStyleType.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s, e)
                    SpanStyleType.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s, e)
                }
            }
        }
        for (hl in highlights) {
            val needle = hl.selectedText.trim()
            if (needle.length < 2) continue
            val idx = raw.indexOf(needle, ignoreCase = false).takeIf { it >= 0 }
                ?: raw.indexOf(needle, ignoreCase = true)
            if (idx >= 0) {
                val end = (idx + needle.length).coerceAtMost(raw.length)
                addStyle(
                    SpanStyle(
                        background = hlBg,
                        color = fgColor,
                        textDecoration = TextDecoration.Underline
                    ),
                    idx,
                    end
                )
                if (matchedHighlightId == null) matchedHighlightId = hl.id
            }
        }
    }
    return annotated to matchedHighlightId
}

private fun findPageForRatio(pages: List<EInkReaderPage>, totalChars: Int, ratio: Float): Int {
    if (pages.isEmpty()) return 0
    if (ratio >= 0.99f) return pages.size - 1
    if (ratio <= 0.01f) return 0
    val targetChar = (ratio.coerceIn(0f, 1f) * totalChars).toInt()
    return findPageForChar(pages, targetChar)
}

private fun findPageForChar(pages: List<EInkReaderPage>, charOffset: Int): Int {
    if (pages.isEmpty()) return 0
    val idx = pages.indexOfFirst { charOffset <= it.endChar }
    return if (idx >= 0) idx else pages.lastIndex
}

internal object EpubImageCache {
    private val cache = object : LruCache<String, Bitmap>(max(8 * 1024, (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt())) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun load(baseDir: File, relativePath: String, maxWidthPx: Int): Bitmap? {
        val key = "${baseDir.path}/$relativePath@$maxWidthPx"
        cache.get(key)?.let { if (!it.isRecycled) return it }

        val candidate = runCatching { File(baseDir, relativePath).canonicalFile }.getOrNull() ?: return null
        val prefix = baseDir.path + File.separator
        if (!candidate.path.startsWith(prefix) || !candidate.exists() || candidate.isDirectory) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(candidate.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidthPx.coerceAtLeast(320)) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = runCatching { BitmapFactory.decodeFile(candidate.absolutePath, decodeOpts) }.getOrNull() ?: return null
        cache.put(key, bmp)
        return bmp
    }
}
