package com.inkreader.app.ui.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.util.LruCache
import com.inkreader.app.domain.model.Highlight
import com.inkreader.app.domain.model.ReaderFontFamily
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.domain.model.TextAlignMode
import com.inkreader.app.parser.epub.ChapterBlock
import com.inkreader.app.parser.epub.SpanStyleType
import com.inkreader.app.parser.epub.TextSpan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Off-thread E-Ink page pagination & Bitmap pre-rendering engine tailored for iFLYTEK AINOTE Air 2.
 *
 * Key optimizations:
 * - Paginates chapters using native Android [StaticLayout] + [TextPaint] on [Dispatchers.Default].
 * - Applies true E-Ink Paint Stroke Embolden ([Paint.Style.FILL_AND_STROKE]) and grayscale anti-aliasing
 *   to compensate for Carta 1200 thin-stroke drop-off.
 * - Renders pages into compact [Bitmap.Config.RGB_565] buffers (50% RAM of ARGB_8888) stored in an [LruCache].
 * - Pre-renders pages `X-1`, `X`, and `X+1` off the UI thread so page turns swap a ready [Bitmap] onto
 *   [EInkBitmapPageView] with zero layout reflow and zero Compose recomposition latency.
 */
class EInkPageBitmapEngine(
    val pageSpecs: List<BitmapPageSpec>,
    private val config: BitmapRenderConfig,
    private val baseDir: File
) {
    val pageCount: Int get() = pageSpecs.size

    private val renderMutex = Mutex()
    private val bitmapCache = object : LruCache<Int, Bitmap>(computeCacheBudgetKb()) {
        override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private var prefetchJob: Job? = null

    fun getCached(pageIndex: Int): Bitmap? {
        val bmp = bitmapCache.get(pageIndex)
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    suspend fun renderPage(pageIndex: Int): Bitmap? = withContext(Dispatchers.Default) {
        if (pageIndex !in pageSpecs.indices) return@withContext null
        getCached(pageIndex)?.let { return@withContext it }

        renderMutex.withLock {
            getCached(pageIndex)?.let { return@withContext it }
            val spec = pageSpecs[pageIndex]
            val bmp = drawPageToBitmap(spec, config, baseDir)
            bitmapCache.put(pageIndex, bmp)
            bmp
        }
    }

    /**
     * Triggers off-thread pre-rendering of adjacent pages (`X+1` first, then `X-1`) into RAM cache.
     */
    fun prefetchAdjacent(currentPageIndex: Int, scope: CoroutineScope) {
        prefetchJob?.cancel()
        val targets = PagePrefetchPlanner.adjacentOnly(currentPageIndex, pageSpecs.size)
        if (targets.isEmpty()) return
        prefetchJob = scope.launch(Dispatchers.Default) {
            for (idx in targets) {
                if (getCached(idx) == null) {
                    renderPage(idx)
                }
            }
        }
    }

    /**
     * Maps a long-press coordinate `(x, y)` on the Bitmap Canvas back to the paragraph text and char offset
     * so users can still highlight & annotate with zero layout overhead during normal reading.
     */
    fun hitTestTextAt(pageIndex: Int, x: Float, y: Float): HitTestResult? {
        val spec = pageSpecs.getOrNull(pageIndex) ?: return null
        val contentY = (y - config.marginYPx).toInt()
        for (item in spec.items) {
            if (item is BitmapPageItem.TextBlock && contentY in item.topPx..item.bottomPx) {
                val plain = item.text.toString().trim()
                if (plain.isNotEmpty()) {
                    return HitTestResult(
                        text = plain.take(400),
                        charOffset = item.startChar,
                        primaryHighlightId = item.primaryHighlightId
                    )
                }
            }
        }
        // Fallback: first text item on the page if user long-pressed slightly in padding
        val first = spec.items.filterIsInstance<BitmapPageItem.TextBlock>().firstOrNull() ?: return null
        val plain = first.text.toString().trim()
        if (plain.isEmpty()) return null
        return HitTestResult(plain.take(400), first.startChar, first.primaryHighlightId)
    }

    fun findPageForChar(targetChar: Int): Int {
        if (pageSpecs.isEmpty()) return 0
        val idx = pageSpecs.indexOfFirst { targetChar in it.startChar..it.endChar }
        if (idx >= 0) return idx
        return pageSpecs.indexOfLast { it.startChar <= targetChar }.coerceAtLeast(0)
    }

    fun findPageForRatio(totalChars: Int, ratio: Float): Int {
        if (pageSpecs.isEmpty()) return 0
        val targetChar = (ratio.coerceIn(0f, 1f) * totalChars).toInt()
        return findPageForChar(targetChar)
    }

    fun clear() {
        prefetchJob?.cancel()
        bitmapCache.evictAll()
    }

    data class HitTestResult(
        val text: String,
        val charOffset: Int,
        val primaryHighlightId: Long?
    )

    companion object {
        private fun computeCacheBudgetKb(): Int {
            val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
            // Keep ~16-24 MB for 4GB RAM AINOTE Air 2 -> caches 5-7 full RGB_565 pages comfortably
            return (maxKb / 8).coerceIn(12 * 1024, 28 * 1024)
        }

        suspend fun build(
            blocks: List<ChapterBlock>,
            highlights: List<Highlight>,
            preferences: ReadingPreferences,
            canvasWidthPx: Int,
            canvasHeightPx: Int,
            density: Float,
            scaledDensity: Float,
            baseDir: File
        ): EInkPageBitmapEngine = withContext(Dispatchers.Default) {
            val marginXPx = (preferences.marginHorizontalDp * density).roundToInt().coerceAtLeast(8)
            val marginYPx = (preferences.marginVerticalDp * density).roundToInt().coerceAtLeast(8)
            val contentWidthPx = (canvasWidthPx - marginXPx * 2).coerceAtLeast(120)
            val contentHeightPx = (canvasHeightPx - marginYPx * 2).coerceAtLeast(120)
            val paragraphGapPx = (preferences.paragraphSpacingDp * density).roundToInt().coerceAtLeast(2)

            val config = BitmapRenderConfig(
                canvasWidthPx = canvasWidthPx.coerceAtLeast(160),
                canvasHeightPx = canvasHeightPx.coerceAtLeast(160),
                marginXPx = marginXPx,
                marginYPx = marginYPx,
                contentWidthPx = contentWidthPx,
                contentHeightPx = contentHeightPx,
                paragraphGapPx = paragraphGapPx,
                bgColor = Color.parseColor(preferences.theme.backgroundHex),
                fgColor = Color.parseColor(preferences.theme.textHex),
                borderColor = Color.parseColor(preferences.theme.borderHex),
                isDark = preferences.theme.isDark,
                fontFamily = preferences.fontFamily,
                fontSizePx = preferences.fontSizeSp * scaledDensity,
                lineMultiplier = preferences.lineHeight.coerceIn(1.2f, 2.2f),
                boldWeightBoost = preferences.boldWeightBoost,
                emboldenStrokePx = (preferences.emboldenStrokeWidth * density).coerceIn(0f, 3.0f),
                justify = preferences.textAlignMode == TextAlignMode.JUSTIFY,
                density = density
            )

            val specs = paginateBlocks(blocks, highlights, config)
            EInkPageBitmapEngine(specs, config, baseDir)
        }

        private fun createTextPaint(
            config: BitmapRenderConfig,
            sizeScale: Float = 1f,
            forceBold: Boolean = false,
            italic: Boolean = false
        ): TextPaint {
            val baseFamily = when (config.fontFamily) {
                ReaderFontFamily.SERIF -> Typeface.SERIF
                ReaderFontFamily.SANS -> Typeface.SANS_SERIF
                ReaderFontFamily.MONO -> Typeface.MONOSPACE
            }
            val typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val weight = when {
                    forceBold -> 700
                    config.boldWeightBoost >= 2 -> 600
                    config.boldWeightBoost == 1 -> 500
                    else -> 400
                }
                Typeface.create(baseFamily, weight, italic)
            } else {
                val style = when {
                    (forceBold || config.boldWeightBoost >= 2) && italic -> Typeface.BOLD_ITALIC
                    forceBold || config.boldWeightBoost >= 2 -> Typeface.BOLD
                    italic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
                Typeface.create(baseFamily, style)
            }

            return TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = config.fgColor
                textSize = config.fontSizePx * sizeScale
                this.typeface = typeface
                // Grayscale anti-aliasing (no RGB subpixel color fringing on monochrome E-Ink)
                isSubpixelText = false
                if (config.emboldenStrokePx > 0.05f) {
                    style = Paint.Style.FILL_AND_STROKE
                    strokeWidth = config.emboldenStrokePx
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                } else {
                    style = Paint.Style.FILL
                }
            }
        }

        private fun buildStaticLayout(
            text: CharSequence,
            paint: TextPaint,
            widthPx: Int,
            lineMultiplier: Float,
            justify: Boolean
        ): StaticLayout {
            val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(40))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, lineMultiplier)
                .setIncludePad(false)
            if (justify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
            }
            return builder.build()
        }

        private fun paginateBlocks(
            blocks: List<ChapterBlock>,
            highlights: List<Highlight>,
            config: BitmapRenderConfig
        ): List<BitmapPageSpec> {
            val pages = mutableListOf<BitmapPageSpec>()
            val currentItems = mutableListOf<BitmapPageItem>()
            var usedY = 0
            var pageStartChar = blocks.firstOrNull()?.startChar ?: 0
            var pageEndChar = pageStartChar

            fun flushPage() {
                if (currentItems.isNotEmpty()) {
                    pages += BitmapPageSpec(
                        items = currentItems.toList(),
                        startChar = pageStartChar,
                        endChar = pageEndChar
                    )
                    currentItems.clear()
                }
                usedY = 0
            }

            val bodyPaint = createTextPaint(config)
            val quotePaint = createTextPaint(config, italic = true)

            for (block in blocks) {
                when (block) {
                    is ChapterBlock.Divider -> {
                        val h = (20f * config.density).roundToInt()
                        if (currentItems.isNotEmpty() && usedY + h > config.contentHeightPx) {
                            flushPage()
                            pageStartChar = block.startChar
                        }
                        if (currentItems.isEmpty()) pageStartChar = block.startChar
                        currentItems += BitmapPageItem.Divider(
                            topPx = usedY,
                            bottomPx = usedY + h,
                            startChar = block.startChar
                        )
                        usedY += h
                        pageEndChar = block.endChar
                    }

                    is ChapterBlock.Image -> {
                        val imgH = (config.contentHeightPx * 0.55f).roundToInt().coerceAtLeast(100)
                        val pad = (8f * config.density).roundToInt()
                        if (currentItems.isNotEmpty() && usedY + imgH + pad > config.contentHeightPx) {
                            flushPage()
                            pageStartChar = block.startChar
                        }
                        if (currentItems.isEmpty()) pageStartChar = block.startChar
                        currentItems += BitmapPageItem.Image(
                            relativePath = block.relativePath,
                            topPx = usedY,
                            bottomPx = usedY + imgH,
                            startChar = block.startChar
                        )
                        usedY += imgH + pad
                        pageEndChar = block.endChar
                    }

                    is ChapterBlock.Heading -> {
                        val scale = when (block.level) {
                            1 -> 1.40f
                            2 -> 1.24f
                            else -> 1.12f
                        }
                        val headingPaint = createTextPaint(config, sizeScale = scale, forceBold = true)
                        val layout = buildStaticLayout(
                            text = block.text,
                            paint = headingPaint,
                            widthPx = config.contentWidthPx,
                            lineMultiplier = 1.25f,
                            justify = false
                        )
                        val h = layout.height
                        val gap = config.paragraphGapPx + (4f * config.density).roundToInt()
                        if (currentItems.isNotEmpty() && usedY + h > config.contentHeightPx) {
                            flushPage()
                            pageStartChar = block.startChar
                        }
                        if (currentItems.isEmpty()) pageStartChar = block.startChar
                        currentItems += BitmapPageItem.TextBlock(
                            text = block.text,
                            topPx = usedY,
                            bottomPx = usedY + h,
                            indentPx = 0,
                            sizeScale = scale,
                            forceBold = true,
                            italic = false,
                            justify = false,
                            lineMultiplier = 1.25f,
                            primaryHighlightId = null,
                            startChar = block.startChar
                        )
                        usedY += h + gap
                        pageEndChar = block.endChar
                    }

                    is ChapterBlock.Paragraph -> {
                        val displayText = if (block.isListItem) "• ${block.text}" else block.text
                        val shift = if (block.isListItem) 2 else 0
                        val shiftedSpans = if (shift == 0) block.spans else {
                            block.spans.map { it.copy(start = it.start + shift, end = it.end + shift) }
                        }
                        val (spanned, primaryHl) = buildSpannedText(
                            raw = displayText,
                            spans = shiftedSpans,
                            highlights = highlights,
                            isDark = config.isDark
                        )
                        val indentPx = when {
                            block.isQuote -> (12f * config.density).roundToInt()
                            block.isListItem -> (10f * config.density).roundToInt()
                            else -> 0
                        }
                        val paint = if (block.isQuote) quotePaint else bodyPaint
                        val useJustify = config.justify && !block.isQuote
                        val availW = (config.contentWidthPx - indentPx).coerceAtLeast(60)

                        val fullLayout = buildStaticLayout(
                            text = spanned,
                            paint = paint,
                            widthPx = availW,
                            lineMultiplier = config.lineMultiplier,
                            justify = useJustify
                        )

                        var lineStart = 0
                        val totalLines = fullLayout.lineCount
                        val totalTextLen = max(spanned.length, 1)

                        while (lineStart < totalLines) {
                            val remainingH = config.contentHeightPx - usedY
                            val firstLineH = fullLayout.getLineBottom(lineStart) - fullLayout.getLineTop(lineStart)
                            if (currentItems.isNotEmpty() && firstLineH > remainingH) {
                                flushPage()
                                continue
                            }

                            val baseTop = fullLayout.getLineTop(lineStart)
                            var lineEnd = lineStart
                            while (lineEnd + 1 < totalLines) {
                                val nextBottom = fullLayout.getLineBottom(lineEnd + 1) - baseTop
                                if (nextBottom <= (config.contentHeightPx - usedY)) {
                                    lineEnd++
                                } else {
                                    break
                                }
                            }

                            val charStart = fullLayout.getLineStart(lineStart).coerceIn(0, spanned.length)
                            val charEnd = fullLayout.getLineEnd(lineEnd).coerceIn(charStart, spanned.length)
                            val chunk = spanned.subSequence(charStart, charEnd)
                            val chunkH = fullLayout.getLineBottom(lineEnd) - baseTop
                            val isLastSlice = (lineEnd == totalLines - 1)
                            val chunkStartChar = block.startChar + ((charStart.toFloat() / totalTextLen) * (block.endChar - block.startChar)).toInt()
                            val chunkEndChar = block.startChar + ((charEnd.toFloat() / totalTextLen) * (block.endChar - block.startChar)).toInt()

                            if (currentItems.isEmpty()) pageStartChar = chunkStartChar
                            currentItems += BitmapPageItem.TextBlock(
                                text = chunk,
                                topPx = usedY,
                                bottomPx = usedY + chunkH,
                                indentPx = indentPx,
                                sizeScale = 1f,
                                forceBold = false,
                                italic = block.isQuote,
                                justify = useJustify && !isLastSlice,
                                lineMultiplier = config.lineMultiplier,
                                primaryHighlightId = primaryHl,
                                startChar = chunkStartChar
                            )
                            usedY += chunkH + if (isLastSlice) config.paragraphGapPx else 0
                            pageEndChar = max(pageEndChar, chunkEndChar)
                            lineStart = lineEnd + 1
                            if (!isLastSlice) {
                                flushPage()
                            }
                        }
                    }
                }
            }

            flushPage()
            if (pages.isEmpty()) {
                pages += BitmapPageSpec(emptyList(), 0, 0)
            }
            return pages
        }

        private fun buildSpannedText(
            raw: String,
            spans: List<TextSpan>,
            highlights: List<Highlight>,
            isDark: Boolean
        ): Pair<CharSequence, Long?> {
            val sb = SpannableStringBuilder(raw)
            val len = sb.length

            for (span in spans) {
                val s = span.start.coerceIn(0, len)
                val e = span.end.coerceIn(s, len)
                if (s >= e) continue
                val styleObj: Any = when (span.type) {
                    SpanStyleType.BOLD -> StyleSpan(Typeface.BOLD)
                    SpanStyleType.ITALIC -> StyleSpan(Typeface.ITALIC)
                }
                sb.setSpan(styleObj, s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

            var primaryHighlightId: Long? = null
            if (highlights.isNotEmpty() && raw.isNotBlank()) {
                val lowerRaw = raw.lowercase()
                val hlBg = if (isDark) Color.argb(90, 255, 255, 255) else Color.argb(55, 0, 0, 0)
                for (hl in highlights) {
                    val needle = hl.selectedText.trim()
                    if (needle.length < 3) continue
                    val idx = lowerRaw.indexOf(needle.lowercase())
                    if (idx >= 0) {
                        val end = (idx + needle.length).coerceAtMost(len)
                        sb.setSpan(BackgroundColorSpan(hlBg), idx, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sb.setSpan(UnderlineSpan(), idx, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        if (primaryHighlightId == null) primaryHighlightId = hl.id
                    }
                }
            }
            return sb to primaryHighlightId
        }

        private fun drawPageToBitmap(
            spec: BitmapPageSpec,
            config: BitmapRenderConfig,
            baseDir: File
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(
                config.canvasWidthPx,
                config.canvasHeightPx,
                Bitmap.Config.RGB_565
            )
            val canvas = Canvas(bitmap)
            canvas.drawColor(config.bgColor)

            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = config.borderColor
                strokeWidth = (1.2f * config.density).coerceAtLeast(1f)
            }
            val grayImagePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            }

            canvas.save()
            canvas.translate(config.marginXPx.toFloat(), config.marginYPx.toFloat())

            for (item in spec.items) {
                when (item) {
                    is BitmapPageItem.Divider -> {
                        val cy = (item.topPx + item.bottomPx) * 0.5f
                        canvas.drawLine(0f, cy, config.contentWidthPx.toFloat(), cy, dividerPaint)
                    }

                    is BitmapPageItem.Image -> {
                        val imgBmp = EpubImageCache.load(baseDir, item.relativePath, config.contentWidthPx)
                        if (imgBmp != null && !imgBmp.isRecycled) {
                            val boxW = config.contentWidthPx.toFloat()
                            val boxH = (item.bottomPx - item.topPx).toFloat().coerceAtLeast(1f)
                            val scale = minOf(boxW / imgBmp.width.coerceAtLeast(1), boxH / imgBmp.height.coerceAtLeast(1))
                            val dstW = (imgBmp.width * scale).roundToInt()
                            val dstH = (imgBmp.height * scale).roundToInt()
                            val left = ((boxW - dstW) * 0.5f).roundToInt()
                            val top = item.topPx + ((boxH - dstH) * 0.5f).roundToInt()
                            canvas.drawBitmap(
                                imgBmp,
                                null,
                                Rect(left, top, left + dstW, top + dstH),
                                grayImagePaint
                            )
                        }
                    }

                    is BitmapPageItem.TextBlock -> {
                        val paint = createTextPaint(
                            config = config,
                            sizeScale = item.sizeScale,
                            forceBold = item.forceBold,
                            italic = item.italic
                        )
                        val availW = (config.contentWidthPx - item.indentPx).coerceAtLeast(40)
                        val layout = buildStaticLayout(
                            text = item.text,
                            paint = paint,
                            widthPx = availW,
                            lineMultiplier = item.lineMultiplier,
                            justify = item.justify
                        )
                        canvas.save()
                        canvas.translate(item.indentPx.toFloat(), item.topPx.toFloat())
                        layout.draw(canvas)
                        canvas.restore()
                    }
                }
            }

            canvas.restore()
            return bitmap
        }
    }
}

data class BitmapRenderConfig(
    val canvasWidthPx: Int,
    val canvasHeightPx: Int,
    val marginXPx: Int,
    val marginYPx: Int,
    val contentWidthPx: Int,
    val contentHeightPx: Int,
    val paragraphGapPx: Int,
    val bgColor: Int,
    val fgColor: Int,
    val borderColor: Int,
    val isDark: Boolean,
    val fontFamily: ReaderFontFamily,
    val fontSizePx: Float,
    val lineMultiplier: Float,
    val boldWeightBoost: Int,
    val emboldenStrokePx: Float,
    val justify: Boolean,
    val density: Float
)

data class BitmapPageSpec(
    val items: List<BitmapPageItem>,
    val startChar: Int,
    val endChar: Int
)

sealed interface BitmapPageItem {
    val topPx: Int
    val bottomPx: Int
    val startChar: Int

    data class TextBlock(
        val text: CharSequence,
        override val topPx: Int,
        override val bottomPx: Int,
        val indentPx: Int,
        val sizeScale: Float,
        val forceBold: Boolean,
        val italic: Boolean,
        val justify: Boolean,
        val lineMultiplier: Float,
        val primaryHighlightId: Long?,
        override val startChar: Int
    ) : BitmapPageItem

    data class Image(
        val relativePath: String,
        override val topPx: Int,
        override val bottomPx: Int,
        override val startChar: Int
    ) : BitmapPageItem

    data class Divider(
        override val topPx: Int,
        override val bottomPx: Int,
        override val startChar: Int
    ) : BitmapPageItem
}
