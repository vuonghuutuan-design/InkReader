package com.inkreader.app.parser

import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.domain.model.ReflowableChapter
import com.inkreader.app.domain.model.TocItem
import java.io.File

data class ParsedBook(
    val title: String,
    val author: String,
    val format: BookFormat,
    val coverPath: String?,
    val extractedDir: String?,
    val totalUnits: Int,
    val chapters: List<ReflowableChapter> = emptyList(),
    val toc: List<TocItem> = emptyList()
)

sealed class BookParseException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {
    class UnsupportedFormat(detail: String) : BookParseException(detail)
    class DrmProtected(detail: String) : BookParseException(detail)
    class UnsupportedCompression(detail: String) : BookParseException(detail)
    class CorruptedFile(detail: String, cause: Throwable? = null) : BookParseException(detail, cause)
}

interface BookParser {
    val format: BookFormat
    fun parse(bookFile: File, outputDir: File, fallbackTitle: String): ParsedBook
}

object FormatDetector {
    private val PDF_MAGIC = byteArrayOf('%'.code.toByte(), 'P'.code.toByte(), 'D'.code.toByte(), 'F'.code.toByte(), '-'.code.toByte())
    private val ZIP_MAGIC = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 0x03, 0x04)
    private val MOBI_MAGIC = "BOOKMOBI".toByteArray(Charsets.US_ASCII)

    fun detect(fileName: String, headerBytes: ByteArray): BookFormat? {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        BookFormat.fromExtension(ext)?.let { return it }

        if (headerBytes.size >= PDF_MAGIC.size &&
            PDF_MAGIC.indices.all { headerBytes[it] == PDF_MAGIC[it] }
        ) {
            return BookFormat.PDF
        }

        if (headerBytes.size >= ZIP_MAGIC.size &&
            ZIP_MAGIC.indices.all { headerBytes[it] == ZIP_MAGIC[it] }
        ) {
            return BookFormat.EPUB
        }

        if (headerBytes.size >= 68 &&
            MOBI_MAGIC.indices.all { headerBytes[60 + it] == MOBI_MAGIC[it] }
        ) {
            return BookFormat.AZW3
        }

        return null
    }
}
