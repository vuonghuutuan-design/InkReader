package com.inkreader.app

import com.inkreader.app.domain.model.TextReplacement
import com.inkreader.app.parser.TextReplacer
import com.inkreader.app.parser.epub.SpanStyleType
import com.inkreader.app.parser.epub.TextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextReplacerTest {

    @Test
    fun caseInsensitiveReplacementWorks() {
        val rules = listOf(
            TextReplacement(sourcePattern = "hắn ta", replacementText = "anh ấy", caseSensitive = false)
        )
        val out = TextReplacer.apply("Hắn ta bước vào phòng. rồi hắn ta ngồi xuống.", rules)
        assertEquals("anh ấy bước vào phòng. rồi anh ấy ngồi xuống.", out)
    }

    @Test
    fun caseSensitiveReplacementPreservesOtherCase() {
        val rules = listOf(
            TextReplacement(sourcePattern = "Nam", replacementText = "Bắc", caseSensitive = true)
        )
        val out = TextReplacer.apply("Nam và nam khác nhau", rules)
        assertEquals("Bắc và nam khác nhau", out)
    }

    @Test
    fun disabledAndEmptyRulesAreSkipped() {
        val rules = listOf(
            TextReplacement(sourcePattern = "abc", replacementText = "xyz", enabled = false),
            TextReplacement(sourcePattern = "", replacementText = "nope", enabled = true)
        )
        assertEquals("abc def", TextReplacer.apply("abc def", rules))
    }

    @Test
    fun multipleRulesChainInOrder() {
        val rules = listOf(
            TextReplacement(sourcePattern = "cũ", replacementText = "trung gian"),
            TextReplacement(sourcePattern = "trung gian", replacementText = "mới")
        )
        assertEquals("phiên bản mới", TextReplacer.apply("phiên bản cũ", rules))
    }

    @Test
    fun spansShiftWhenReplacementIsLongerAndShorter() {
        // "A hi B" -> "A hello B" (+3), bold on "B" (index 5..6 -> 8..9)
        val longerRules = listOf(TextReplacement(sourcePattern = "hi", replacementText = "hello"))
        val (longerText, longerSpans) = TextReplacer.applyWithSpans(
            text = "A hi B",
            spans = listOf(TextSpan(start = 5, end = 6, type = SpanStyleType.BOLD)),
            rules = longerRules
        )
        assertEquals("A hello B", longerText)
        assertEquals(listOf(TextSpan(8, 9, SpanStyleType.BOLD)), longerSpans)

        // "A hello B" -> "A hi B" (-3), italic on "B" (index 8..9 -> 5..6)
        val shorterRules = listOf(TextReplacement(sourcePattern = "hello", replacementText = "hi"))
        val (shorterText, shorterSpans) = TextReplacer.applyWithSpans(
            text = "A hello B",
            spans = listOf(TextSpan(start = 8, end = 9, type = SpanStyleType.ITALIC)),
            rules = shorterRules
        )
        assertEquals("A hi B", shorterText)
        assertEquals(listOf(TextSpan(5, 6, SpanStyleType.ITALIC)), shorterSpans)
    }

    @Test
    fun spanDropsCleanlyWhenReplacedWithEmptyText() {
        val rules = listOf(TextReplacement(sourcePattern = "xóa", replacementText = ""))
        val (text, spans) = TextReplacer.applyWithSpans(
            text = "a xóa b",
            spans = listOf(TextSpan(start = 2, end = 5, type = SpanStyleType.BOLD)),
            rules = rules
        )
        assertEquals("a  b", text)
        assertTrue(spans.isEmpty())
    }
}
