package com.inkreader.app

import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.parser.FormatDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatDetectorTest {

    @Test
    fun detectsByExtension() {
        assertEquals(BookFormat.EPUB, FormatDetector.detect("novel.epub", ByteArray(0)))
        assertEquals(BookFormat.PDF, FormatDetector.detect("report.PDF", ByteArray(0)))
        assertEquals(BookFormat.AZW3, FormatDetector.detect("kindle_book.azw3", ByteArray(0)))
    }

    @Test
    fun detectsByMagicBytesWhenExtensionMissing() {
        assertEquals(BookFormat.PDF, FormatDetector.detect("unknown", "%PDF-1.7".toByteArray()))
        assertEquals(
            BookFormat.EPUB,
            FormatDetector.detect("unknown", byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 0x03, 0x04))
        )

        val mobiHeader = ByteArray(80)
        "BOOKMOBI".toByteArray(Charsets.US_ASCII).copyInto(mobiHeader, destinationOffset = 60)
        assertEquals(BookFormat.AZW3, FormatDetector.detect("unknown", mobiHeader))
    }

    @Test
    fun returnsNullForUnsupportedFiles() {
        assertNull(FormatDetector.detect("notes.txt", "hello world".toByteArray()))
    }
}
