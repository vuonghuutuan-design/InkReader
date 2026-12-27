package com.inkreader.app.parser.azw3

import com.inkreader.app.parser.BookParseException
import java.io.ByteArrayOutputStream

/**
 * Pure-Kotlin decoder for Amazon Kindle / Mobipocket HUFF/CDIC compression (compression type 17480).
 *
 * Implements:
 * - MOBI trailing-data stripping per `extraRecordDataFlags` (MOBI header offset 0xF2)
 * - HUFF `dict1` (256-entry fast prefix table) and `dict2` (32-length canonical Huffman bounds)
 * - Multi-record CDIC phrase dictionaries with cycle-safe recursive expansion and memoization
 */
class HuffCdicDecoder(
    huffRecord: ByteArray,
    cdicRecords: List<ByteArray>
) {
    private val dict1CodeLen = IntArray(256)
    private val dict1Term = BooleanArray(256)
    private val dict1MaxCode = LongArray(256)

    // 1-indexed by code length (1..32); index 0 unused
    private val minCodes = LongArray(33)
    private val maxCodes = LongArray(33)

    private val entriesPerCdic: Int
    private val dictionaries: List<MutableList<CdicEntry>>

    init {
        if (huffRecord.size < 24 || huffRecord.readAscii(0, 4) != "HUFF") {
            throw BookParseException.CorruptedFile("Record HUFF không hợp lệ hoặc bị hỏng")
        }
        val off1 = huffRecord.readU32(8).toInt()
        val off2 = huffRecord.readU32(12).toInt()

        if (off1 < 0 || off1 + 256 * 4 > huffRecord.size) {
            throw BookParseException.CorruptedFile("Bảng dict1 trong record HUFF bị thiếu dữ liệu")
        }
        if (off2 < 0 || off2 + 64 * 4 > huffRecord.size) {
            throw BookParseException.CorruptedFile("Bảng dict2 trong record HUFF bị thiếu dữ liệu")
        }

        for (i in 0 until 256) {
            val v = huffRecord.readU32(off1 + i * 4)
            val codeLen = (v and 0x1FL).toInt()
            val term = (v and 0x80L) != 0L
            val rawMax = v ushr 8
            dict1CodeLen[i] = codeLen
            dict1Term[i] = term
            dict1MaxCode[i] = if (codeLen in 1..32) {
                ((rawMax + 1L) shl (32 - codeLen)) - 1L
            } else {
                0L
            }
        }

        for (len in 1..32) {
            val rawMin = huffRecord.readU32(off2 + (len - 1) * 8)
            val rawMax = huffRecord.readU32(off2 + (len - 1) * 8 + 4)
            val shift = 32 - len
            minCodes[len] = rawMin shl shift
            maxCodes[len] = ((rawMax + 1L) shl shift) - 1L
        }

        if (cdicRecords.isEmpty()) {
            throw BookParseException.CorruptedFile("Thiếu record CDIC cho dữ liệu nén HUFF/CDIC")
        }

        var bitsWidth = 0
        var totalPhrases = 0
        val parsedDicts = mutableListOf<MutableList<CdicEntry>>()

        for ((recordIdx, cdic) in cdicRecords.withIndex()) {
            if (cdic.size < 16 || cdic.readAscii(0, 4) != "CDIC") {
                throw BookParseException.CorruptedFile("Record CDIC #$recordIdx không hợp lệ")
            }
            val headerLen = cdic.readU32(4).toInt()
            val phrases = cdic.readU32(8).toInt()
            val bits = cdic.readU32(12).toInt()
            if (recordIdx == 0) {
                totalPhrases = phrases
                bitsWidth = bits
            }
            if (bitsWidth !in 1..20) {
                throw BookParseException.CorruptedFile("Giá trị entryBits không hợp lệ trong CDIC: $bitsWidth")
            }
            val perDict = 1 shl bitsWidth
            val count = (totalPhrases - recordIdx * perDict).coerceIn(0, perDict)
            if (headerLen < 0 || headerLen + count * 2 > cdic.size) {
                throw BookParseException.CorruptedFile("Bảng offset trong CDIC #$recordIdx bị cắt cụt")
            }
            val list = ArrayList<CdicEntry>(count)
            for (i in 0 until count) {
                val relOffset = cdic.readU16(headerLen + i * 2)
                val entryPos = headerLen + relOffset
                if (entryPos + 2 > cdic.size) {
                    throw BookParseException.CorruptedFile("Mục CDIC vượt ngoài kích thước record")
                }
                val blen = cdic.readU16(entryPos)
                val sliceLen = blen and 0x7FFF
                val isFinal = (blen and 0x8000) != 0
                val dataStart = entryPos + 2
                val dataEnd = dataStart + sliceLen
                if (dataEnd > cdic.size) {
                    throw BookParseException.CorruptedFile("Dữ liệu mục CDIC vượt ngoài kích thước record")
                }
                list.add(
                    CdicEntry(
                        bytes = cdic.copyOfRange(dataStart, dataEnd),
                        isExpanded = isFinal
                    )
                )
            }
            parsedDicts.add(list)
        }

        entriesPerCdic = 1 shl bitsWidth
        dictionaries = parsedDicts
    }

    fun decompress(data: ByteArray): ByteArray {
        return unpack(data, depth = 0)
    }

    private fun unpack(data: ByteArray, depth: Int): ByteArray {
        if (depth > MAX_RECURSION_DEPTH) {
            throw BookParseException.CorruptedFile("Độ sâu giải nén HUFF/CDIC vượt quá giới hạn an toàn")
        }
        val bitCount = data.size * 8
        if (bitCount == 0) return ByteArray(0)

        // Pad with 8 zero bytes so 32-bit lookahead reads never overflow
        val padded = data.copyOf(data.size + 8)
        val out = ByteArrayOutputStream(data.size * 3)

        var bitPos = 0
        while (bitPos < bitCount) {
            val word = read32BitsAt(padded, bitPos)
            val prefix = ((word ushr 24) and 0xFFL).toInt()
            var codeLen = dict1CodeLen[prefix]
            var maxCode = dict1MaxCode[prefix]

            if (!dict1Term[prefix]) {
                if (codeLen <= 0) codeLen = 1
                while (codeLen <= 32 && word < minCodes[codeLen]) {
                    codeLen++
                }
                if (codeLen > 32) {
                    throw BookParseException.CorruptedFile("Không tìm thấy mã Huffman hợp lệ khi giải nén AZW3")
                }
                maxCode = maxCodes[codeLen]
            }

            if (codeLen !in 1..32) {
                throw BookParseException.CorruptedFile("Độ dài mã Huffman không hợp lệ: $codeLen")
            }

            bitPos += codeLen
            if (bitPos > bitCount) {
                break
            }

            val dictIndex = ((maxCode - word) ushr (32 - codeLen)).toInt()
            val entry = resolveEntry(dictIndex)
            if (!entry.isExpanded) {
                // Guard against self-referential cycles before recursing
                entry.isExpanded = true
                val expanded = unpack(entry.bytes, depth + 1)
                entry.bytes = expanded
            }
            out.write(entry.bytes)
        }

        return out.toByteArray()
    }

    private fun resolveEntry(dictIndex: Int): CdicEntry {
        if (dictIndex < 0) {
            throw BookParseException.CorruptedFile("Chỉ số từ điển CDIC âm: $dictIndex")
        }
        val cdicIndex = dictIndex / entriesPerCdic
        val localIndex = dictIndex % entriesPerCdic
        val bucket = dictionaries.getOrNull(cdicIndex)
            ?: throw BookParseException.CorruptedFile("Không tìm thấy bucket CDIC #$cdicIndex")
        return bucket.getOrNull(localIndex)
            ?: throw BookParseException.CorruptedFile("Không tìm thấy mục CDIC #$localIndex trong bucket #$cdicIndex")
    }

    private fun read32BitsAt(bytes: ByteArray, bitPos: Int): Long {
        val byteIndex = bitPos ushr 3
        val bitOffset = bitPos and 7
        var acc = 0L
        for (i in 0 until 5) {
            acc = (acc shl 8) or (bytes[byteIndex + i].toLong() and 0xFFL)
        }
        // acc holds 40 bits; discard top bitOffset bits and bottom (8 - bitOffset) bits
        return (acc ushr (8 - bitOffset)) and 0xFFFFFFFFL
    }

    private data class CdicEntry(
        var bytes: ByteArray,
        var isExpanded: Boolean
    )

    companion object {
        private const val MAX_RECURSION_DEPTH = 32

        /**
         * Removes trailing metadata entries appended to MOBI/AZW3 text records according to
         * `extraRecordDataFlags` (MOBI header offset 0xF2).
         */
        fun stripTrailingEntries(record: ByteArray, extraDataFlags: Int): ByteArray {
            if (extraDataFlags == 0 || record.isEmpty()) return record
            var end = record.size

            // Bits 1..15: variable-length backward-encoded trailing sections
            var flags = extraDataFlags ushr 1
            while (flags != 0) {
                if ((flags and 1) != 0) {
                    val entrySize = readTrailingVarLen(record, end)
                    if (entrySize <= 0 || entrySize > end) break
                    end -= entrySize
                }
                flags = flags ushr 1
            }

            // Bit 0: multibyte character overlap byte count
            if ((extraDataFlags and 1) != 0 && end > 0) {
                val multibyteSize = (record[end - 1].toInt() and 0x03) + 1
                if (multibyteSize <= end) {
                    end -= multibyteSize
                }
            }

            return if (end == record.size) record else record.copyOfRange(0, end)
        }

        private fun readTrailingVarLen(data: ByteArray, end: Int): Int {
            var value = 0
            var shift = 0
            var idx = end - 1
            var bytesRead = 0
            while (idx >= 0 && bytesRead < 4) {
                val b = data[idx].toInt() and 0xFF
                value = value or ((b and 0x7F) shl shift)
                shift += 7
                bytesRead++
                idx--
                if ((b and 0x80) != 0) break
            }
            return value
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
    }
}
