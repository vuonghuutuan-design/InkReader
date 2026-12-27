package com.inkreader.app

import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.parser.BookParseException
import com.inkreader.app.parser.azw3.Azw3Parser
import com.inkreader.app.parser.azw3.HuffCdicDecoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class HuffCdicDecoderTest {

    @Test
    fun stripsTrailingEntriesAndMultibyteOverlap() {
        val payload = "Xin chao".toByteArray(Charsets.UTF_8)
        // Per Mobipocket/KindleUnpack spec, bit 0 multibyte overlap sits closest to text,
        // and higher flag entries (bit 1..15) sit after it at the tail of the record.
        // Bit 0 set -> multibyte overlap size 2 ('O', 0x01 -> (1 & 0x03) + 1 = 2)
        // Bit 1 set -> backward varlen entry of size 3 ('X', 'Y', 0x83)
        val combined = payload + byteArrayOf('O'.code.toByte(), 0x01, 'X'.code.toByte(), 'Y'.code.toByte(), 0x83.toByte())
        val stripped = HuffCdicDecoder.stripTrailingEntries(combined, extraDataFlags = 0x03)
        assertArrayEquals(payload, stripped)
    }

    @Test
    fun decodesNonFinalRecursiveCdicPhraseCleanly() {
        // 4 fixed 2-bit codes (rawMax = 3 -> maxCode = ((3+1) << 30) - 1 = 0xFFFFFFFF):
        //   11 -> idx 0: "A" (final)
        //   10 -> idx 1: "B" (final)
        //   01 -> idx 2: non-final 0xEB = 11 10 10 11 -> "ABBA"
        //   00 -> idx 3: "!" (final)
        val dict1 = IntArray(256) { (3 shl 8) or 0x82 }
        val huff = buildHuffRecord(dict1)
        val cdic = buildCdicRecord(
            entries = listOf(
                "A".toByteArray(Charsets.UTF_8) to true,
                "B".toByteArray(Charsets.UTF_8) to true,
                byteArrayOf(0xEB.toByte()) to false,
                "!".toByteArray(Charsets.UTF_8) to true
            ),
            bits = 2
        )
        val decoder = HuffCdicDecoder(huff, listOf(cdic))
        // Input 0x90 = 10 01 00 00 -> [1, 2, 3, 3] -> "B" + "ABBA" + "!" + "!"
        val result = decoder.decompress(byteArrayOf(0x90.toByte())).toString(Charsets.UTF_8)
        assertEquals("BABBA!!", result)
    }

    @Test
    fun azw3ParserDecodesCompressionType17480EndToEnd() {
        val tempDir = Files.createTempDirectory("azw3_huff_test").toFile()
        try {
            val azwFile = File(tempDir, "huff.azw3")
            val outDir = File(tempDir, "out")

            // 2 codes of length 1: 1 -> idx 0, 0 -> idx 1
            val htmlHuff = buildHuffRecord(IntArray(256) { (1 shl 8) or 0x81 })
            val htmlCdic = buildCdicRecord(
                entries = listOf(
                    "<h1>Title</h1><p>Alpha</p>".toByteArray(Charsets.UTF_8) to true,
                    "<p>Beta</p>".toByteArray(Charsets.UTF_8) to true
                ),
                bits = 2
            )
            // Trailing data flag 0x01 adds 1 overlap byte (0x00 -> size 1) stripped before HUFF decoding
            val textRec = byteArrayOf(0xA0.toByte(), 0x00) // stripped -> 0xA0 = 10100000

            azwFile.writeBytes(
                buildSyntheticHuffPdb(
                    huff = htmlHuff,
                    cdic = htmlCdic,
                    textRecord = textRec,
                    extraDataFlags = 0x01,
                    title = "HUFF Test Book",
                    author = "Tester"
                )
            )

            val parsed = Azw3Parser().parse(azwFile, outDir, "Fallback")
            assertEquals(BookFormat.AZW3, parsed.format)
            assertEquals("HUFF Test Book", parsed.title)
            assertEquals("Tester", parsed.author)
            assertEquals("Title", parsed.chapters[0].title)
            val savedHtml = File(outDir, parsed.chapters[0].relativePath).readText(Charsets.UTF_8)
            assertTrue(savedHtml.contains("Alpha") && savedHtml.contains("Beta"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test(expected = BookParseException.CorruptedFile::class)
    fun rejectsCorruptedHuffHeader() {
        HuffCdicDecoder(ByteArray(32), listOf(ByteArray(32)))
    }

    private fun buildHuffRecord(dict1: IntArray): ByteArray {
        return ByteArrayOutputStream().apply {
            write("HUFF".toByteArray(Charsets.US_ASCII))
            writeU32(24) // headerLen
            writeU32(24) // off1 -> dict1 starts at 24
            writeU32(24 + 256 * 4) // off2 -> dict2 starts right after dict1
            writeU32(0)
            writeU32(0)
            dict1.forEach { writeU32(it) }
            repeat(64) { writeU32(0) }
        }.toByteArray()
    }

    private fun buildCdicRecord(entries: List<Pair<ByteArray, Boolean>>, bits: Int): ByteArray {
        val headerLen = 16
        val offsetTableLen = entries.size * 2
        val body = ByteArrayOutputStream()
        val offsets = IntArray(entries.size)
        for ((idx, pair) in entries.withIndex()) {
            offsets[idx] = offsetTableLen + body.size()
            val (bytes, isFinal) = pair
            val blen = bytes.size or (if (isFinal) 0x8000 else 0)
            body.writeU16(blen)
            body.write(bytes)
        }
        return ByteArrayOutputStream().apply {
            write("CDIC".toByteArray(Charsets.US_ASCII))
            writeU32(headerLen)
            writeU32(entries.size)
            writeU32(bits)
            offsets.forEach { writeU16(it) }
            write(body.toByteArray())
        }.toByteArray()
    }

    private fun buildSyntheticHuffPdb(
        huff: ByteArray,
        cdic: ByteArray,
        textRecord: ByteArray,
        extraDataFlags: Int,
        title: String,
        author: String
    ): ByteArray {
        val exth = ByteArrayOutputStream().apply {
            val titleBytes = title.toByteArray(Charsets.UTF_8)
            val authorBytes = author.toByteArray(Charsets.UTF_8)
            val totalLen = 12 + (8 + titleBytes.size) + (8 + authorBytes.size)
            write("EXTH".toByteArray(Charsets.US_ASCII))
            writeU32(totalLen)
            writeU32(2)
            writeU32(503); writeU32(8 + titleBytes.size); write(titleBytes)
            writeU32(100); writeU32(8 + authorBytes.size); write(authorBytes)
        }.toByteArray()

        val mobiHeaderLen = 232 // >= 0xE4 so extraRecordDataFlags at offset 242 is present
        val record0 = ByteArrayOutputStream().apply {
            writeU16(Azw3Parser.COMPRESSION_HUFF_CDIC)
            writeU16(0)
            writeU32(0)
            writeU16(1)
            writeU16(4096)
            writeU16(0) // no DRM
            writeU16(0)

            val mobi = ByteArray(mobiHeaderLen)
            "MOBI".toByteArray(Charsets.US_ASCII).copyInto(mobi, 0)
            putU32(mobi, 4, mobiHeaderLen)
            putU32(mobi, 12, 65001)
            putU32(mobi, 92, -1)
            putU32(mobi, 96, 2) // huffRecordOffset = record 2
            putU32(mobi, 100, 2) // huffRecordCount = 2 (HUFF + 1 CDIC)
            putU32(mobi, 112, 0x40) // EXTH present
            mobi[226] = ((extraDataFlags ushr 8) and 0xFF).toByte()
            mobi[227] = (extraDataFlags and 0xFF).toByte()
            write(mobi)
            write(exth)
        }.toByteArray()

        val records = listOf(record0, textRecord, huff, cdic)
        var offset = 78 + records.size * 8
        return ByteArrayOutputStream().apply {
            val pdb = ByteArray(78)
            "BOOKMOBI".toByteArray(Charsets.US_ASCII).copyInto(pdb, 60)
            pdb[76] = 0
            pdb[77] = records.size.toByte()
            write(pdb)
            records.forEachIndexed { idx, rec ->
                writeU32(offset)
                writeU32(idx)
                offset += rec.size
            }
            records.forEach { write(it) }
        }.toByteArray()
    }

    private fun ByteArrayOutputStream.writeU16(v: Int) {
        write((v ushr 8) and 0xFF)
        write(v and 0xFF)
    }

    private fun ByteArrayOutputStream.writeU32(v: Int) {
        write((v ushr 24) and 0xFF)
        write((v ushr 16) and 0xFF)
        write((v ushr 8) and 0xFF)
        write(v and 0xFF)
    }

    private fun putU32(target: ByteArray, offset: Int, v: Int) {
        target[offset] = ((v ushr 24) and 0xFF).toByte()
        target[offset + 1] = ((v ushr 16) and 0xFF).toByte()
        target[offset + 2] = ((v ushr 8) and 0xFF).toByte()
        target[offset + 3] = (v and 0xFF).toByte()
    }
}
