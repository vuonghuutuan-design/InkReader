package com.inkreader.app

import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.parser.BookParseException
import com.inkreader.app.parser.azw3.Azw3Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class Azw3ParserTest {

    @Test
    fun decompressesPalmDocLiteralAndBackReference() {
        // "Hello Hello" encoded: 5 literal bytes "Hello", ' ', back-ref distance 6 length 5 (0x8032 -> pair=32818, dist=6, len=2+3=5)
        val encoded = byteArrayOf(
            'H'.code.toByte(), 'e'.code.toByte(), 'l'.code.toByte(), 'l'.code.toByte(), 'o'.code.toByte(),
            ' '.code.toByte(),
            0x80.toByte(), 0x32.toByte()
        )
        val decoded = Azw3Parser.decompressPalmDoc(encoded).toString(Charsets.UTF_8)
        assertEquals("Hello Hello", decoded)
    }

    @Test
    fun parsesDrmFreeAzw3WithExthMetadataAndSplitsChapters() {
        val tempDir = Files.createTempDirectory("azw3_test").toFile()
        try {
            val azwFile = File(tempDir, "sample.azw3")
            val outDir = File(tempDir, "out")
            val body = "<html><body><h1>Mở đầu</h1><p>Xin chào Z Fold 7.</p></body></html>" +
                "<mbp:pagebreak/>" +
                "<html><body><h1>Chương hai</h1><p>Nội dung thứ hai.</p></body></html>"

            azwFile.writeBytes(
                buildSyntheticPdb(
                    compression = Azw3Parser.COMPRESSION_NONE,
                    encryptionType = 0,
                    title = "Thử nghiệm AZW3",
                    author = "Tác giả Việt",
                    textPayload = body.toByteArray(Charsets.UTF_8)
                )
            )

            val parsed = Azw3Parser().parse(azwFile, outDir, "Fallback")
            assertEquals(BookFormat.AZW3, parsed.format)
            assertEquals("Thử nghiệm AZW3", parsed.title)
            assertEquals("Tác giả Việt", parsed.author)
            assertEquals(2, parsed.totalUnits)
            assertEquals("Mở đầu", parsed.chapters[0].title)
            assertEquals("Chương hai", parsed.chapters[1].title)
            assertTrue(File(outDir, parsed.chapters[0].relativePath).exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test(expected = BookParseException.DrmProtected::class)
    fun rejectsDrmProtectedAzw3() {
        val tempDir = Files.createTempDirectory("azw3_drm").toFile()
        try {
            val azwFile = File(tempDir, "locked.azw3")
            azwFile.writeBytes(
                buildSyntheticPdb(
                    compression = Azw3Parser.COMPRESSION_NONE,
                    encryptionType = 2,
                    title = "Locked Book",
                    author = "Amazon",
                    textPayload = "<p>encrypted</p>".toByteArray(Charsets.UTF_8)
                )
            )
            Azw3Parser().parse(azwFile, File(tempDir, "out"), "Locked")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun buildSyntheticPdb(
        compression: Int,
        encryptionType: Int,
        title: String,
        author: String,
        textPayload: ByteArray
    ): ByteArray {
        val exth = ByteArrayOutputStream().apply {
            val titleBytes = title.toByteArray(Charsets.UTF_8)
            val authorBytes = author.toByteArray(Charsets.UTF_8)
            val recordCount = 2
            val totalLen = 12 + (8 + titleBytes.size) + (8 + authorBytes.size)
            write("EXTH".toByteArray(Charsets.US_ASCII))
            writeU32(totalLen)
            writeU32(recordCount)
            writeU32(503)
            writeU32(8 + titleBytes.size)
            write(titleBytes)
            writeU32(100)
            writeU32(8 + authorBytes.size)
            write(authorBytes)
        }.toByteArray()

        val mobiHeaderLen = 132
        val record0 = ByteArrayOutputStream().apply {
            // PalmDOC header (16 bytes)
            writeU16(compression)
            writeU16(0) // unused
            writeU32(textPayload.size)
            writeU16(1) // text record count
            writeU16(4096) // max record size
            writeU16(encryptionType)
            writeU16(0) // unknown

            // MOBI header (132 bytes)
            val mobi = ByteArray(mobiHeaderLen)
            "MOBI".toByteArray(Charsets.US_ASCII).copyInto(mobi, 0)
            putU32(mobi, 4, mobiHeaderLen)
            putU32(mobi, 12, 65001) // UTF-8
            putU32(mobi, 92, -1) // firstImageIndex = none
            putU32(mobi, 112, 0x40) // EXTH present flag
            write(mobi)
            write(exth)
        }.toByteArray()

        val headerSize = 78 + 2 * 8
        val rec0Offset = headerSize
        val rec1Offset = rec0Offset + record0.size

        return ByteArrayOutputStream().apply {
            val pdbHeader = ByteArray(78)
            "BOOKMOBI".toByteArray(Charsets.US_ASCII).copyInto(pdbHeader, 60)
            pdbHeader[76] = 0
            pdbHeader[77] = 2 // 2 records
            write(pdbHeader)

            writeU32(rec0Offset); writeU32(0)
            writeU32(rec1Offset); writeU32(1)
            write(record0)
            write(textPayload)
        }.toByteArray()
    }

    private fun ByteArrayOutputStream.writeU16(value: Int) {
        write((value ushr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun ByteArrayOutputStream.writeU32(value: Int) {
        write((value ushr 24) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun putU32(target: ByteArray, offset: Int, value: Int) {
        target[offset] = ((value ushr 24) and 0xFF).toByte()
        target[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        target[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        target[offset + 3] = (value and 0xFF).toByte()
    }
}
