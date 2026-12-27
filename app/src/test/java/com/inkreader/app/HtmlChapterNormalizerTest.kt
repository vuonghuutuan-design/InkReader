package com.inkreader.app

import com.inkreader.app.parser.epub.HtmlChapterNormalizer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlChapterNormalizerTest {

    @Test
    fun expandsSelfClosingNonVoidXhtmlTagsWithoutBreakingVoidTags() {
        val raw = "\uFEFF<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<html><head><title/><script src=\"app.js\"/><link rel=\"stylesheet\" href=\"a.css\"/></head>" +
            "<body><div class=\"sp\"/><a id=\"p1\"/><br/><img src=\"cover.png\"/><p>Xin chào</p></body></html>"

        val normalized = HtmlChapterNormalizer.normalize(raw)

        assertFalse(normalized.contains("<?xml"))
        assertTrue(normalized.contains("<title></title>"))
        assertTrue(normalized.contains("<script src=\"app.js\"></script>"))
        assertTrue(normalized.contains("<div class=\"sp\"></div>"))
        assertTrue(normalized.contains("<a id=\"p1\"></a>"))
        assertTrue(normalized.contains("<br/>"))
        assertTrue(normalized.contains("<img src=\"cover.png\"/>"))
        assertTrue(normalized.contains("<link rel=\"stylesheet\" href=\"a.css\"/>"))
    }

    @Test
    fun injectsStyleIntoHeadBeforeFirstPaint() {
        val raw = "<html><head><title/></head><body><p>Nội dung</p></body></html>"
        val styled = HtmlChapterNormalizer.injectInitialStyle(raw, "body { color: #000; }")

        val styleIdx = styled.indexOf("foldreader-injected-style")
        val bodyIdx = styled.indexOf("<body>")
        assertTrue(styleIdx in 0 until bodyIdx)
        assertTrue(styled.contains("body { color: #000; }"))
        assertTrue(styled.contains("<title></title>"))
    }

    @Test
    fun wrapsBareHtmlFragment() {
        val styled = HtmlChapterNormalizer.injectInitialStyle("<p>Xin chào</p>", "p { margin: 0; }")
        assertTrue(styled.contains("<html>"))
        assertTrue(styled.contains("<body><p>Xin chào</p></body>"))
        assertTrue(styled.contains("foldreader-injected-style"))
    }
}
