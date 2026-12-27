package com.inkreader.app.parser

import com.inkreader.app.domain.model.ReflowableChapter
import com.inkreader.app.domain.model.SearchResult
import java.io.File

/**
 * Pure-Kotlin full-text searcher over extracted EPUB/AZW3 HTML chapters.
 * Strips script/style/tags, decodes common HTML entities, and returns context snippets
 * with approximate fractional progress positions inside each chapter.
 */
object BookTextSearcher {
    private val SCRIPT_OR_STYLE = Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val HTML_TAG = Regex("<[^>]+>")
    private val WHITESPACE = Regex("\\s+")

    fun searchReflowable(
        baseDir: File,
        chapters: List<ReflowableChapter>,
        query: String,
        maxResults: Int = 100
    ): List<SearchResult> {
        val needle = query.trim()
        if (needle.length < 2) return emptyList()
        val results = mutableListOf<SearchResult>()

        for (chapter in chapters) {
            if (results.size >= maxResults) break
            val file = File(baseDir, chapter.relativePath)
            if (!file.exists() || !file.isFile) continue
            val plain = extractPlainText(runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty())
            if (plain.isEmpty()) continue

            var searchFrom = 0
            while (results.size < maxResults) {
                val matchIdx = plain.indexOf(needle, startIndex = searchFrom, ignoreCase = true)
                if (matchIdx < 0) break

                val snippetStart = (matchIdx - 48).coerceAtLeast(0)
                val snippetEnd = (matchIdx + needle.length + 72).coerceAtMost(plain.length)
                val prefix = if (snippetStart > 0) "…" else ""
                val suffix = if (snippetEnd < plain.length) "…" else ""
                val snippet = prefix + plain.substring(snippetStart, snippetEnd).trim() + suffix
                val ratio = (matchIdx.toFloat() / plain.length.toFloat()).coerceIn(0f, 1f)

                results += SearchResult(
                    unitIndex = chapter.index,
                    chapterTitle = chapter.title,
                    snippet = snippet,
                    progressInUnit = ratio
                )
                searchFrom = matchIdx + needle.length.coerceAtLeast(1)
            }
        }

        return results
    }

    fun extractPlainText(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(SCRIPT_OR_STYLE, " ")
            .replace(HTML_TAG, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("&#(\\d+);")) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
            }
            .replace(WHITESPACE, " ")
            .trim()
    }
}
