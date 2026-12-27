package com.inkreader.app.parser

/**
 * Sanitizes raw user search input into safe SQLite FTS4 `MATCH` queries (supporting Vietnamese Unicode)
 * and extracts readable context snippets for search results.
 */
object FtsQuerySanitizer {

    /**
     * Converts free-form user input into a safe FTS4 prefix query (`tok1* tok2*`).
     * Returns `null` if no searchable alphanumeric/Unicode tokens remain.
     */
    fun toMatchQuery(raw: String): String? {
        val cleaned = raw.trim()
            .replace(Regex("[^\\p{L}\\p{N}\\s]+"), " ")
            .trim()
        if (cleaned.isEmpty()) return null

        val tokens = cleaned.split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(8)
        if (tokens.isEmpty()) return null

        return tokens.joinToString(" ") { "$it*" }
    }

    /**
     * Extracts a centered context snippet around the first matching token in [text]
     * along with the approximate character progress ratio `[0f..1f]` within the unit.
     */
    fun extractSnippetAndProgress(
        text: String,
        rawQuery: String,
        radiusChars: Int = 65
    ): Pair<String, Float> {
        if (text.isBlank()) return "" to 0f
        val lowerText = text.lowercase()
        val firstToken = rawQuery.trim()
            .split(Regex("\\s+"))
            .firstOrNull { it.length >= 2 }
            ?.lowercase()
            .orEmpty()

        val matchIdx = if (firstToken.isNotEmpty()) {
            lowerText.indexOf(firstToken).takeIf { it >= 0 } ?: 0
        } else {
            0
        }

        val start = (matchIdx - radiusChars).coerceAtLeast(0)
        val end = (matchIdx + firstToken.length + radiusChars).coerceAtMost(text.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < text.length) "…" else ""
        val snippet = (prefix + text.substring(start, end).replace(Regex("\\s+"), " ").trim() + suffix)
        val ratio = (matchIdx.toFloat() / text.length.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        return snippet to ratio
    }
}
