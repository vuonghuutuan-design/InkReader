package com.inkreader.app.parser.epub

/**
 * Pure-Kotlin normalizer preparing EPUB/AZW3 XHTML chapters for reliable rendering in Android
 * WebView when served as `text/html`.
 *
 * Prevents blank pages caused by:
 * - UTF-8 BOM or `<?xml ...?>` declarations interfering with HTML5 parsing
 * - Self-closing non-void XHTML tags like `<title/>`, `<script src="..."/>`, `<div/>`, `<a/>`
 *   which HTML5 treats as unclosed (swallowing the entire `<body>`!)
 * - Missing `foldreader-injected-style` on first paint
 */
object HtmlChapterNormalizer {

    private val XML_DECL = Regex("^\\uFEFF?\\s*<\\?xml[^>]*\\?>\\s*", RegexOption.IGNORE_CASE)
    private val SELF_CLOSING_NON_VOID = Regex(
        "<(title|script|style|textarea|div|span|p|a|h[1-6]|section|article|aside|header|footer|nav|figure|figcaption|ul|ol|li|dl|dt|dd|table|thead|tbody|tfoot|tr|td|th|em|strong|b|i|u|s|sup|sub|blockquote|pre|code|iframe|canvas|video|audio)(\\s[^>]*)?/>",
        RegexOption.IGNORE_CASE
    )
    private val HEAD_CLOSE = Regex("</head\\s*>", RegexOption.IGNORE_CASE)
    private val HTML_OPEN = Regex("<html[^>]*>", RegexOption.IGNORE_CASE)

    fun normalize(rawHtml: String): String {
        var cleaned = rawHtml
            .removePrefix("\uFEFF")
            .replace(XML_DECL, "")

        cleaned = SELF_CLOSING_NON_VOID.replace(cleaned) { match ->
            val tag = match.groupValues[1]
            val attrs = match.groupValues[2]
            "<$tag$attrs></$tag>"
        }

        // Guard minimal snippets that lack an <html> wrapper
        if (!cleaned.contains("<html", ignoreCase = true) &&
            !cleaned.contains("<body", ignoreCase = true)
        ) {
            cleaned = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"/></head><body>$cleaned</body></html>"
        }

        return cleaned
    }

    fun injectInitialStyle(html: String, styleCss: String): String {
        val styleTag = "<style id=\"foldreader-injected-style\">$styleCss</style>"
        val normalized = normalize(html)
        val headCloseMatch = HEAD_CLOSE.find(normalized)
        if (headCloseMatch != null) {
            return normalized.substring(0, headCloseMatch.range.first) +
                styleTag +
                normalized.substring(headCloseMatch.range.first)
        }
        val htmlOpenMatch = HTML_OPEN.find(normalized)
        if (htmlOpenMatch != null) {
            val insertPos = htmlOpenMatch.range.last + 1
            return normalized.substring(0, insertPos) +
                "<head><meta charset=\"utf-8\"/>$styleTag</head>" +
                normalized.substring(insertPos)
        }
        return styleTag + normalized
    }
}
