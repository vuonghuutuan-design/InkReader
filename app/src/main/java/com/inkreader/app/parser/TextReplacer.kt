package com.inkreader.app.parser

import com.inkreader.app.domain.model.TextReplacement
import com.inkreader.app.parser.epub.TextSpan

/**
 * Pure-Kotlin non-destructive text replacement engine for EPUB & AZW3 chapters.
 * Adjusts bold/italic [TextSpan] offsets when replacement length differs from source length.
 */
object TextReplacer {

    fun apply(
        text: String,
        rules: List<TextReplacement>
    ): String = applyWithSpans(text, emptyList(), rules).first

    fun applyWithSpans(
        text: String,
        spans: List<TextSpan>,
        rules: List<TextReplacement>
    ): Pair<String, List<TextSpan>> {
        if (text.isEmpty() || rules.isEmpty()) return text to spans
        var currentText = text
        var currentSpans = spans

        for (rule in rules) {
            if (!rule.enabled || rule.sourcePattern.isEmpty()) continue
            val (nextText, nextSpans) = replaceSingleRule(
                text = currentText,
                spans = currentSpans,
                pattern = rule.sourcePattern,
                replacement = rule.replacementText,
                ignoreCase = !rule.caseSensitive
            )
            currentText = nextText
            currentSpans = nextSpans
        }

        return currentText to currentSpans
    }

    private fun replaceSingleRule(
        text: String,
        spans: List<TextSpan>,
        pattern: String,
        replacement: String,
        ignoreCase: Boolean
    ): Pair<String, List<TextSpan>> {
        var idx = text.indexOf(pattern, startIndex = 0, ignoreCase = ignoreCase)
        if (idx < 0) return text to spans

        val sb = StringBuilder(text.length)
        var cursor = 0
        val replacements = mutableListOf<Triple<Int, Int, Int>>() // start, oldEnd, delta

        while (idx >= 0) {
            sb.append(text, cursor, idx)
            sb.append(replacement)
            val oldEnd = idx + pattern.length
            replacements += Triple(idx, oldEnd, replacement.length - pattern.length)
            cursor = oldEnd
            idx = text.indexOf(pattern, startIndex = cursor, ignoreCase = ignoreCase)
        }
        sb.append(text, cursor, text.length)

        if (spans.isEmpty()) return sb.toString() to emptyList()

        val newSpans = spans.mapNotNull { sp ->
            var s = sp.start
            var e = sp.end
            for ((rStart, rEnd, delta) in replacements) {
                if (rEnd <= sp.start) {
                    s += delta
                    e += delta
                } else if (rStart < sp.end) {
                    if (rStart < sp.start) {
                        s = s.coerceAtLeast(rStart)
                    }
                    e += delta
                }
            }
            val cs = s.coerceIn(0, sb.length)
            val ce = e.coerceIn(cs, sb.length)
            if (ce > cs) sp.copy(start = cs, end = ce) else null
        }

        return sb.toString() to newSpans
    }
}
