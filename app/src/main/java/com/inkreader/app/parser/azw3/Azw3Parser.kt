package com.inkreader.app.parser.azw3

import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.domain.model.ReflowableChapter
import com.inkreader.app.domain.model.TocItem
import com.inkreader.app.parser.BookParseException
import com.inkreader.app.parser.BookParser
import com.inkreader.app.parser.ParsedBook
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset

/**
 * Pure-Kotlin DRM-free AZW3 (Kindle KF8) / MOBI parser with real binary decoding:
 * - Reads PalmDB container & record offset table
 * - Validates BOOKMOBI signature and detects combo MOBI6/KF8 BOUNDARY record
 * - Rejects DRM-protected books explicitly with [BookParseException.DrmProtected]
 * - Extracts EXTH metadata (title, author, cover offset)
 * - Strips trailing metadata bytes per `extraRecordDataFlags` (offset 0xF2)
 * - Decompresses uncompressed (type 1), PalmDOC LZ77 (type 2), and HUFF/CDIC (type 17480) records
 * - Splits extracted HTML into chapters saved to [outputDir] for the shared WebView reader
 */
class Azw3Parser : BookParser {
    override val format: BookFormat = BookFormat.AZW3

    override fun parse(bookFile: File, outputDir: File, fallbackTitle: String): ParsedBook {
        if (!bookFile.exists()) {
            throw BookParseException.CorruptedFile("Không tìm thấy file AZW3: ${bookFile.name}")
        }
        val bytes = bookFile.readBytes()
        if (bytes.size < 78) {
            throw BookParseException.CorruptedFile("File AZW3 quá nhỏ hoặc bị hỏng")
        }

        val pdbType = bytes.readAscii(60, 8)
        if (pdbType != "BOOKMOBI") {
            throw BookParseException.UnsupportedFormat(
                "Không phải định dạng Kindle BOOKMOBI/AZW3 hợp lệ ($pdbType)"
            )
        }

        val recordCount = bytes.readU16(76)
        if (recordCount < 2 || bytes.size < 78 + recordCount * 8) {
            throw BookParseException.CorruptedFile("Bảng record PalmDB không hợp lệ")
        }

        val recordOffsets = IntArray(recordCount) { i ->
            bytes.readU32(78 + i * 8).toInt()
        }

        fun recordSlice(index: Int): ByteArray {
            val start = recordOffsets[index]
            val end = if (index + 1 < recordCount) recordOffsets[index + 1] else bytes.size
            if (start < 0 || end < start || end > bytes.size) {
                throw BookParseException.CorruptedFile("Record $index vượt ngoài kích thước file")
            }
            return bytes.copyOfRange(start, end)
        }

        // For dual MOBI6 + KF8 combo AZW3 files, prefer the KF8 section after BOUNDARY marker
        var baseHeaderRecordIndex = 0
        for (i in 1 until recordCount) {
            val rec = recordSlice(i)
            if (rec.size == 8 && rec.readAscii(0, 8) == "BOUNDARY" && i + 1 < recordCount) {
                baseHeaderRecordIndex = i + 1
                break
            }
        }

        val headerRec = recordSlice(baseHeaderRecordIndex)
        if (headerRec.size < 16) {
            throw BookParseException.CorruptedFile("PalmDOC header không hợp lệ")
        }

        val compression = headerRec.readU16(0)
        val textRecordCount = headerRec.readU16(8)
        val encryptionType = headerRec.readU16(12)

        if (encryptionType != 0) {
            throw BookParseException.DrmProtected(
                "File AZW3 này có khóa DRM (mã $encryptionType). Hãy dùng bản không DRM hoặc chuyển sang EPUB."
            )
        }

        if (compression != COMPRESSION_NONE &&
            compression != COMPRESSION_PALMDOC &&
            compression != COMPRESSION_HUFF_CDIC
        ) {
            throw BookParseException.UnsupportedCompression(
                "Kiểu nén PalmDOC không được hỗ trợ: $compression"
            )
        }

        val metadata = parseMobiAndExthMetadata(headerRec, fallbackTitle)
        val charset = if (metadata.textEncoding == 65001) Charsets.UTF_8 else Charset.forName("windows-1252")

        val huffDecoder = if (compression == COMPRESSION_HUFF_CDIC) {
            buildHuffDecoder(
                baseHeaderRecordIndex = baseHeaderRecordIndex,
                recordCount = recordCount,
                huffOffset = metadata.huffRecordOffset,
                huffCount = metadata.huffRecordCount,
                readRecord = ::recordSlice
            )
        } else {
            null
        }

        val textBuffer = ByteArrayOutputStream()
        val firstTextIndex = baseHeaderRecordIndex + 1
        val lastTextIndex = (firstTextIndex + textRecordCount).coerceAtMost(recordCount)
        for (idx in firstTextIndex until lastTextIndex) {
            val raw = HuffCdicDecoder.stripTrailingEntries(recordSlice(idx), metadata.extraDataFlags)
            val decompressed = when (compression) {
                COMPRESSION_NONE -> raw
                COMPRESSION_PALMDOC -> decompressPalmDoc(raw)
                COMPRESSION_HUFF_CDIC -> huffDecoder!!.decompress(raw)
                else -> raw
            }
            textBuffer.write(decompressed)
        }

        val fullHtml = textBuffer.toByteArray().toString(charset)
        if (fullHtml.isBlank()) {
            throw BookParseException.CorruptedFile("Không giải mã được nội dung văn bản AZW3")
        }

        outputDir.mkdirs()
        val coverPath = extractCoverImage(
            recordCount = recordCount,
            baseHeaderRecordIndex = baseHeaderRecordIndex,
            firstImageIndex = metadata.firstImageIndex,
            coverOffset = metadata.coverOffset,
            outputDir = outputDir,
            readRecord = ::recordSlice
        )

        val chapterHtmlList = splitIntoChapters(fullHtml)
        val chapters = chapterHtmlList.mapIndexed { index, htmlChunk ->
            val relPath = "chapter_${index.toString().padStart(3, '0')}.html"
            val wrapped = wrapAsHtmlDocument(htmlChunk, metadata.title, index + 1)
            File(outputDir, relPath).writeText(wrapped, Charsets.UTF_8)
            ReflowableChapter(
                index = index,
                title = extractChapterTitle(htmlChunk) ?: "Phần ${index + 1}",
                href = relPath,
                relativePath = relPath
            )
        }

        return ParsedBook(
            title = metadata.title,
            author = metadata.author,
            format = BookFormat.AZW3,
            coverPath = coverPath,
            extractedDir = outputDir.absolutePath,
            totalUnits = chapters.size,
            chapters = chapters,
            toc = chapters.map { TocItem(title = it.title, unitIndex = it.index, href = it.href) }
        )
    }

    private fun buildHuffDecoder(
        baseHeaderRecordIndex: Int,
        recordCount: Int,
        huffOffset: Int,
        huffCount: Int,
        readRecord: (Int) -> ByteArray
    ): HuffCdicDecoder {
        if (huffOffset < 0 || huffCount < 2) {
            throw BookParseException.CorruptedFile(
                "Thiếu thông tin bảng HUFF/CDIC trong header AZW3 (offset=$huffOffset, count=$huffCount)"
            )
        }
        val candidates = listOf(baseHeaderRecordIndex + huffOffset, huffOffset).distinct()
        val resolvedStart = candidates.firstOrNull { idx ->
            idx in 0 until recordCount && idx + huffCount <= recordCount && run {
                val rec = readRecord(idx)
                rec.size >= 24 && rec.readAscii(0, 4) == "HUFF"
            }
        } ?: throw BookParseException.CorruptedFile(
            "Không tìm thấy record HUFF hợp lệ tại offset $huffOffset"
        )

        val huffRecord = readRecord(resolvedStart)
        val cdicRecords = (1 until huffCount).map { delta ->
            readRecord(resolvedStart + delta)
        }
        return HuffCdicDecoder(huffRecord = huffRecord, cdicRecords = cdicRecords)
    }

    private fun parseMobiAndExthMetadata(headerRec: ByteArray, fallbackTitle: String): MobiMetadata {
        var title = fallbackTitle
        var author = "Không rõ tác giả"
        var encoding = 65001
        var firstImageIndex = -1
        var coverOffset = -1
        var huffRecordOffset = -1
        var huffRecordCount = 0
        var extraDataFlags = 0

        if (headerRec.size >= 132 && headerRec.readAscii(16, 4) == "MOBI") {
            val mobiHeaderLength = headerRec.readU32(20).toInt()
            encoding = headerRec.readU32(28).toInt()
            val fullNameOffset = headerRec.readU32(84).toInt()
            val fullNameLength = headerRec.readU32(88).toInt()
            if (fullNameOffset >= 0 && fullNameLength > 0 && fullNameOffset + fullNameLength <= headerRec.size) {
                val charset = if (encoding == 65001) Charsets.UTF_8 else Charset.forName("windows-1252")
                val candidate = headerRec.copyOfRange(fullNameOffset, fullNameOffset + fullNameLength)
                    .toString(charset)
                    .trim()
                if (candidate.isNotBlank()) title = candidate
            }
            firstImageIndex = headerRec.readU32(108).toInt()
            if (headerRec.size >= 120) {
                huffRecordOffset = headerRec.readU32(112).toInt()
                huffRecordCount = headerRec.readU32(116).toInt()
            }
            if (mobiHeaderLength >= 0xE4 && headerRec.size >= 244) {
                extraDataFlags = headerRec.readU16(242)
            }
            val exthFlags = headerRec.readU32(128).toInt()
            val exthStart = 16 + mobiHeaderLength
            if ((exthFlags and 0x40) != 0 && exthStart + 12 <= headerRec.size &&
                headerRec.readAscii(exthStart, 4) == "EXTH"
            ) {
                val exthCount = headerRec.readU32(exthStart + 8).toInt()
                var pos = exthStart + 12
                val charset = if (encoding == 65001) Charsets.UTF_8 else Charset.forName("windows-1252")
                repeat(exthCount) {
                    if (pos + 8 > headerRec.size) return@repeat
                    val tag = headerRec.readU32(pos).toInt()
                    val len = headerRec.readU32(pos + 4).toInt()
                    if (len < 8 || pos + len > headerRec.size) return@repeat
                    val valueBytes = headerRec.copyOfRange(pos + 8, pos + len)
                    when (tag) {
                        100 -> valueBytes.toString(charset).trim().takeIf { it.isNotBlank() }?.let {
                            author = it
                        }
                        503 -> valueBytes.toString(charset).trim().takeIf { it.isNotBlank() }?.let {
                            title = it
                        }
                        201 -> if (valueBytes.size >= 4) {
                            coverOffset = valueBytes.readU32(0).toInt()
                        }
                    }
                    pos += len
                }
            }
        }

        return MobiMetadata(
            title = title,
            author = author,
            textEncoding = encoding,
            firstImageIndex = firstImageIndex,
            coverOffset = coverOffset,
            huffRecordOffset = huffRecordOffset,
            huffRecordCount = huffRecordCount,
            extraDataFlags = extraDataFlags
        )
    }

    private fun extractCoverImage(
        recordCount: Int,
        baseHeaderRecordIndex: Int,
        firstImageIndex: Int,
        coverOffset: Int,
        outputDir: File,
        readRecord: (Int) -> ByteArray
    ): String? {
        if (firstImageIndex < 0 || coverOffset < 0) return null
        val candidates = listOf(
            baseHeaderRecordIndex + firstImageIndex + coverOffset,
            firstImageIndex + coverOffset
        ).distinct()
        for (targetIndex in candidates) {
            if (targetIndex !in 0 until recordCount) continue
            val img = readRecord(targetIndex)
            val ext = when {
                img.size >= 3 && img[0] == 0xFF.toByte() && img[1] == 0xD8.toByte() && img[2] == 0xFF.toByte() -> "jpg"
                img.size >= 8 && img[0] == 0x89.toByte() && img[1] == 'P'.code.toByte() &&
                    img[2] == 'N'.code.toByte() && img[3] == 'G'.code.toByte() -> "png"
                else -> continue
            }
            val coverFile = File(outputDir, "cover.$ext")
            coverFile.writeBytes(img)
            return coverFile.absolutePath
        }
        return null
    }

    private fun splitIntoChapters(rawHtml: String): List<String> {
        val byPageBreak = rawHtml.split(Regex("<mbp:pagebreak\\s*/?>", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (byPageBreak.size > 1) return byPageBreak

        val byHtmlClose = rawHtml.split(Regex("(?<=</html>)", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (byHtmlClose.size > 1) return byHtmlClose

        return listOf(rawHtml)
    }

    private fun extractChapterTitle(html: String): String? {
        val match = Regex("<h[1-3][^>]*>(.*?)</h[1-3]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)
            ?: return null
        return match.groupValues[1]
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
            .takeIf { it.isNotBlank() }
    }

    private fun wrapAsHtmlDocument(chunk: String, bookTitle: String, partNumber: Int): String {
        if (chunk.contains("<html", ignoreCase = true)) {
            return chunk
        }
        return """
            <!DOCTYPE html>
            <html lang="vi">
            <head>
              <meta charset="utf-8" />
              <title>$bookTitle — Phần $partNumber</title>
            </head>
            <body>
            $chunk
            </body>
            </html>
        """.trimIndent()
    }

    private fun ByteArray.readU16(offset: Int): Int =
        ((this[offset].toInt() and 0xFF) shl 8) or (this[offset + 1].toInt() and 0xFF)

    private fun ByteArray.readU32(offset: Int): Long =
        ((this[offset].toLong() and 0xFFL) shl 24) or
            ((this[offset + 1].toLong() and 0xFFL) shl 16) or
            ((this[offset + 2].toLong() and 0xFFL) shl 8) or
            (this[offset + 3].toLong() and 0xFFL)

    private fun ByteArray.readAscii(offset: Int, length: Int): String =
        String(this, offset, length, Charsets.US_ASCII)

    private data class MobiMetadata(
        val title: String,
        val author: String,
        val textEncoding: Int,
        val firstImageIndex: Int,
        val coverOffset: Int,
        val huffRecordOffset: Int,
        val huffRecordCount: Int,
        val extraDataFlags: Int
    )

    companion object {
        const val COMPRESSION_NONE = 1
        const val COMPRESSION_PALMDOC = 2
        const val COMPRESSION_HUFF_CDIC = 17480

        /**
         * Standard PalmDOC LZ77 decompression used by DRM-free MOBI / AZW3 text records.
         */
        fun decompressPalmDoc(data: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(data.size * 2)
            var i = 0
            while (i < data.size) {
                val b = data[i++].toInt() and 0xFF
                when {
                    b == 0x00 || b in 0x09..0x7F -> out.write(b)
                    b in 0x01..0x08 -> {
                        repeat(b) {
                            if (i < data.size) out.write(data[i++].toInt() and 0xFF)
                        }
                    }
                    b in 0x80..0xBF -> {
                        if (i >= data.size) break
                        val next = data[i++].toInt() and 0xFF
                        val pair = (b shl 8) or next
                        val distance = (pair shr 3) and 0x07FF
                        val length = (pair and 0x07) + 3
                        if (distance <= 0) continue
                        val current = out.toByteArray()
                        for (j in 0 until length) {
                            val srcIndex = current.size - distance + j
                            if (srcIndex in current.indices) {
                                out.write(current[srcIndex].toInt() and 0xFF)
                            } else {
                                // Handle overlapping run-length copies
                                val fresh = out.toByteArray()
                                val overlapIdx = fresh.size - distance
                                if (overlapIdx in fresh.indices) {
                                    out.write(fresh[overlapIdx].toInt() and 0xFF)
                                }
                            }
                        }
                    }
                    else -> {
                        // 0xC0..0xFF -> space followed by (b xor 0x80)
                        out.write(' '.code)
                        out.write(b xor 0x80)
                    }
                }
            }
            return out.toByteArray()
        }
    }
}
