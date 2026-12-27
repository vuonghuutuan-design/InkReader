package com.inkreader.app

import com.inkreader.app.parser.epub.ChapterBlock
import com.inkreader.app.parser.epub.ChapterBlockParser
import com.inkreader.app.parser.epub.SpanStyleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterBlockParserTest {

    @Test
    fun parsesHeadingsParagraphsInlineStylesEntitiesAndImages() {
        val html = """
            <?xml version="1.0" encoding="utf-8"?>
            <html>
              <head><title/><style>body{color:red;}</style><script>alert(1)</script></head>
              <body>
                <h1>Chương 1: &ldquo;Khởi đầu&rdquo;</h1>
                <p>  Xin <b>chào</b> <em>Z&nbsp;Fold&nbsp;7</em> &mdash; bản thử.</p>
                <blockquote>Một câu trích dẫn hay.</blockquote>
                <img src="../images/h%C3%ACnh%201.png" alt="Minh họa"/>
                <hr/>
                <ul><li>Mục đầu</li></ul>
              </body>
            </html>
        """.trimIndent()

        val blocks = ChapterBlockParser.parseHtml(html, chapterDirRelative = "OEBPS/text")
        assertEquals(6, blocks.size)

        val h1 = blocks[0] as ChapterBlock.Heading
        assertEquals(1, h1.level)
        assertEquals("Chương 1: “Khởi đầu”", h1.text)

        val p = blocks[1] as ChapterBlock.Paragraph
        assertEquals("Xin chào Z Fold 7 — bản thử.", p.text)
        assertTrue(p.spans.any { it.type == SpanStyleType.BOLD && p.text.substring(it.start, it.end) == "chào" })
        assertTrue(p.spans.any { it.type == SpanStyleType.ITALIC && p.text.substring(it.start, it.end) == "Z Fold 7" })

        val quote = blocks[2] as ChapterBlock.Paragraph
        assertTrue(quote.isQuote)
        assertEquals("Một câu trích dẫn hay.", quote.text)

        val img = blocks[3] as ChapterBlock.Image
        assertEquals("OEBPS/images/hình 1.png", img.relativePath)
        assertEquals("Minh họa", img.alt)

        assertTrue(blocks[4] is ChapterBlock.Divider)

        val li = blocks[5] as ChapterBlock.Paragraph
        assertTrue(li.isListItem)
        assertEquals("Mục đầu", li.text)

        // Character offsets monotonically advance for fold/unfold continuity
        for (i in 1 until blocks.size) {
            assertTrue(blocks[i].startChar >= blocks[i - 1].endChar)
        }
    }

    @Test
    fun handlesSelfClosingParagraphAndLineBreaksAndNumericEntities() {
        val html = "<html><body><p class=\"x\"/><p>Dòng 1<br/>Dòng 2 &#x2026; &#39;ok&#39;</p></body></html>"
        val blocks = ChapterBlockParser.parseHtml(html)
        assertEquals(1, blocks.size)
        val p = blocks[0] as ChapterBlock.Paragraph
        assertEquals("Dòng 1\nDòng 2 … 'ok'", p.text)
    }
}
