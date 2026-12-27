package com.inkreader.app.parser.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.domain.model.TocItem
import com.inkreader.app.parser.BookParseException
import com.inkreader.app.parser.BookParser
import com.inkreader.app.parser.ParsedBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts PDF metadata, page count, and a cover thumbnail PNG using Android's native [PdfRenderer].
 */
class PdfBookParser : BookParser {
    override val format: BookFormat = BookFormat.PDF

    override fun parse(bookFile: File, outputDir: File, fallbackTitle: String): ParsedBook {
        if (!bookFile.exists()) {
            throw BookParseException.CorruptedFile("Không tìm thấy file PDF: ${bookFile.name}")
        }
        outputDir.mkdirs()

        try {
            ParcelFileDescriptor.open(bookFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pageCount = renderer.pageCount
                    if (pageCount <= 0) {
                        throw BookParseException.CorruptedFile("File PDF không có trang nào")
                    }

                    val coverFile = File(outputDir, "cover.png")
                    renderCoverThumbnail(renderer, coverFile)

                    val toc = (0 until pageCount).map { idx ->
                        TocItem(title = "Trang ${idx + 1}", unitIndex = idx)
                    }

                    return ParsedBook(
                        title = fallbackTitle,
                        author = "Tài liệu PDF",
                        format = BookFormat.PDF,
                        coverPath = coverFile.takeIf { it.exists() }?.absolutePath,
                        extractedDir = outputDir.absolutePath,
                        totalUnits = pageCount,
                        toc = toc
                    )
                }
            }
        } catch (e: BookParseException) {
            throw e
        } catch (e: Exception) {
            throw BookParseException.CorruptedFile("Không thể mở file PDF (có thể bị lỗi hoặc có mật khẩu)", e)
        }
    }

    private fun renderCoverThumbnail(renderer: PdfRenderer, target: File) {
        renderer.openPage(0).use { page ->
            val targetWidth = 480
            val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1)
            val targetHeight = (page.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            FileOutputStream(target).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            bitmap.recycle()
        }
    }
}

/**
 * Thread-safe PDF page renderer with an in-memory LRU cache to keep 120Hz Z Fold 7 page turns smooth.
 */
class PdfPageRenderer(filePath: String) : Closeable {
    private val fileDescriptor: ParcelFileDescriptor =
        ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = PdfRenderer(fileDescriptor)
    private val mutex = Mutex()

    private val cache = object : LruCache<String, Bitmap>(maxMemoryKb()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    val pageCount: Int
        get() = renderer.pageCount

    fun getCachedPage(
        pageIndex: Int,
        targetWidthPx: Int,
        cropMargins: Boolean = false
    ): Bitmap? {
        if (pageIndex !in 0 until renderer.pageCount) return null
        val safeWidth = targetWidthPx.coerceIn(320, 2400)
        val cacheKey = "${pageIndex}_${safeWidth}_$cropMargins"
        val bmp = cache.get(cacheKey)
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    suspend fun renderPage(
        pageIndex: Int,
        targetWidthPx: Int,
        cropMargins: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (pageIndex !in 0 until renderer.pageCount) return@withContext null
        val safeWidth = targetWidthPx.coerceIn(320, 2400)
        val cacheKey = "${pageIndex}_${safeWidth}_$cropMargins"
        cache.get(cacheKey)?.let { if (!it.isRecycled) return@withContext it }

        mutex.withLock {
            cache.get(cacheKey)?.let { if (!it.isRecycled) return@withContext it }
            renderer.openPage(pageIndex).use { page ->
                val scale = safeWidth.toFloat() / page.width.coerceAtLeast(1)
                val height = (page.height * scale).toInt().coerceAtLeast(1)
                val raw = Bitmap.createBitmap(safeWidth, height, Bitmap.Config.ARGB_8888)
                Canvas(raw).drawColor(Color.WHITE)
                page.render(raw, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                val finalBitmap = if (cropMargins) {
                    val pixels = IntArray(safeWidth * height)
                    raw.getPixels(pixels, 0, safeWidth, 0, 0, safeWidth, height)
                    val crop = PdfMarginCropper.detectContentBounds(pixels, safeWidth, height)
                    if (crop != null) {
                        val cropped = Bitmap.createBitmap(raw, crop.left, crop.top, crop.width, crop.height)
                        raw.recycle()
                        cropped
                    } else {
                        raw
                    }
                } else {
                    raw
                }

                cache.put(cacheKey, finalBitmap)
                finalBitmap
            }
        }
    }

    /**
     * Off-thread pre-renders adjacent PDF pages (`X+1` then `X-1`) into RAM cache
     * for instant E-Ink page swaps on iFLYTEK AINOTE Air 2.
     */
    suspend fun prefetchAdjacent(
        currentPage: Int,
        targetWidthPx: Int,
        cropMargins: Boolean
    ) = withContext(Dispatchers.IO) {
        val next = currentPage + 1
        val prev = currentPage - 1
        if (next in 0 until renderer.pageCount && getCachedPage(next, targetWidthPx, cropMargins) == null) {
            renderPage(next, targetWidthPx, cropMargins)
        }
        if (prev in 0 until renderer.pageCount && getCachedPage(prev, targetWidthPx, cropMargins) == null) {
            renderPage(prev, targetWidthPx, cropMargins)
        }
    }

    override fun close() {
        cache.evictAll()
        runCatching { renderer.close() }
        runCatching { fileDescriptor.close() }
    }

    private companion object {
        fun maxMemoryKb(): Int {
            val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
            return (maxKb / 6).coerceAtLeast(12 * 1024)
        }
    }
}
