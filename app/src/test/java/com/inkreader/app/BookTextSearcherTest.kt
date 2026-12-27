package com.inkreader.app

import com.inkreader.app.domain.model.ReflowableChapter
import com.inkreader.app.parser.BookTextSearcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BookTextSearcherTest {

    @Test
    fun stripsScriptsStylesTagsAndDecodesEntities() {
        val html = """
            <html>
              <head><style>body { color: red; }</style><script>alert('hi');</script></head>
              <body><h1>Mở&nbsp;đầu</h1><p>Bạn &amp; tôi&#39;s book</p></body>
            </html>
        """.trimIndent()
        val plain = BookTextSearcher.extractPlainText(html)
        assertEquals("Mở đầu Bạn & tôi's book", plain)
    }

    @Test
    fun searchesCaseInsensitivelyAcrossChaptersAndEstimatesProgress() {
        val tempDir = Files.createTempDirectory("search_test").toFile()
        try {
            File(tempDir, "ch1.html").writeText("<html><body><p>Đoạn mở đầu về Galaxy Z Fold 7.</p></body></html>")
            File(tempDir, "ch2.html").writeText(
                "<html><body><p>${"a ".repeat(100)} Đọc sách trên màn hình gập rất tuyệt.</p></body></html>"
            )
            val chapters = listOf(
                ReflowableChapter(0, "Chương 1", "ch1.html", "ch1.html"),
                ReflowableChapter(1, "Chương 2", "ch2.html", "ch2.html")
            )

            assertTrue(BookTextSearcher.searchReflowable(tempDir, chapters, "a").isEmpty())

            val hits = BookTextSearcher.searchReflowable(tempDir, chapters, "màn hình gập")
            assertEquals(1, hits.size)
            assertEquals(1, hits[0].unitIndex)
            assertEquals("Chương 2", hits[0].chapterTitle)
            assertTrue(hits[0].snippet.contains("màn hình gập"))
            assertTrue(hits[0].progressInUnit > 0.5f)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
