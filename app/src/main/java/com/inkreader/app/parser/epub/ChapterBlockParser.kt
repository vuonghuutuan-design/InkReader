package com.inkreader.app.parser.epub

import java.io.File

enum class SpanStyleType {
    BOLD,
    ITALIC
}

data class TextSpan(
    val start: Int,
    val end: Int,
    val type: SpanStyleType
)

sealed interface ChapterBlock {
    val startChar: Int
    val endChar: Int

    data class Heading(
        val level: Int,
        val text: String,
        override val startChar: Int,
        override val endChar: Int
    ) : ChapterBlock

    data class Paragraph(
        val text: String,
        val spans: List<TextSpan>,
        val isQuote: Boolean = false,
        val isListItem: Boolean = false,
        override val startChar: Int,
        override val endChar: Int
    ) : ChapterBlock

    data class Image(
        val relativePath: String,
        val alt: String,
        override val startChar: Int,
        override val endChar: Int
    ) : ChapterBlock

    data class Divider(
        override val startChar: Int,
        override val endChar: Int
    ) : ChapterBlock
}

/**
 * Pure-Kotlin, zero-WebView HTML/XHTML chapter parser for EPUB and AZW3 books.
 * Produces structured [ChapterBlock]s with continuous character offsets so a native
 * Jetpack Compose reader can paginate smoothly at 120Hz with zero WebView crashes.
 */
object ChapterBlockParser {

    private val COMMENT_REGEX = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val XML_PI_REGEX = Regex("<\\?.*?\\?>", RegexOption.DOT_MATCHES_ALL)
    private val DOCTYPE_REGEX = Regex("<!DOCTYPE[^>]*>", RegexOption.IGNORE_CASE)
    private val SKIP_SECTION_REGEX = Regex(
        "<(head|script|style|noscript|title)(\\s[^>]*)?>.*?</\\1\\s*>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val TOKEN_REGEX = Regex("<(/?)([a-zA-Z0-9:_-]+)([^>]*)>")
    private val ATTR_REGEX = Regex("([a-zA-Z0-9:_-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'=<>`]+))")
    private val WHITESPACE_RUN = Regex("[ \\t\\r\\n\\u00A0]+")
    private val NUMERIC_ENTITY = Regex("&#(x?[0-9a-fA-F]+);")

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to " ",
        "ensp" to " ",
        "emsp" to " ",
        "thinsp" to " ",
        "mdash" to "—",
        "ndash" to "–",
        "hellip" to "…",
        "lsquo" to "‘",
        "rsquo" to "’",
        "ldquo" to "“",
        "rdquo" to "”",
        "laquo" to "«",
        "raquo" to "»",
        "copy" to "©",
        "reg" to "®",
        "trade" to "™",
        "bull" to "•",
        "middot" to "·",
        "times" to "×",
        "divide" to "÷",
        "deg" to "°",
        "para" to "¶",
        "sect" to "§"
    )

    private val BLOCK_TAGS = setOf(
        "p", "div", "section", "article", "aside", "header", "footer", "main",
        "h1", "h2", "h3", "h4", "h5", "h6",
        "blockquote", "li", "pre", "figcaption", "dt", "dd"
    )

    fun parseFile(baseDir: File, chapterRelativePath: String): List<ChapterBlock> {
        val normalizedChapter = normalizePath(chapterRelativePath)
        val file = File(baseDir, normalizedChapter)
        if (!file.exists() || !file.isFile) return emptyList()
        val raw = file.readText(Charsets.UTF_8)
        val chapterDir = normalizedChapter.substringBeforeLast('/', missingDelimiterValue = "")
        return parseHtml(raw, chapterDir)
    }

    fun parseHtml(rawHtml: String, chapterDirRelative: String = ""): List<ChapterBlock> {
        if (rawHtml.isBlank()) return emptyList()
        val cleaned = rawHtml
            .removePrefix("\uFEFF")
            .replace(COMMENT_REGEX, " ")
            .replace(XML_PI_REGEX, " ")
            .replace(DOCTYPE_REGEX, " ")
            .replace(SKIP_SECTION_REGEX, " ")

        val blocks = mutableListOf<ChapterBlock>()
        val textBuf = StringBuilder()
        val spans = mutableListOf<TextSpan>()
        val activeBoldStarts = ArrayDeque<Int>()
        val activeItalicStarts = ArrayDeque<Int>()

        var headingLevel = 0
        var inQuoteDepth = 0
        var inListItem = false
        var charCursor = 0

        fun flushBlock() {
            val rawText = textBuf.toString()
            val trimmed = rawText.trim()
            if (trimmed.isNotEmpty()) {
                // Compute trimmed bounds so inline spans stay aligned after trimming
                val leadTrim = rawText.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                val normalizedSb = StringBuilder(trimmed.length)
                val indexMap = IntArray(rawText.length + 1) { -1 }

                var lastWasSpace = false
                for (i in leadTrim until rawText.length) {
                    val ch = rawText[i]
                    indexMap[i] = normalizedSb.length
                    if (ch == '\n') {
                        // Trim trailing space before explicit line break
                        if (normalizedSb.isNotEmpty() && normalizedSb.last() == ' ') {
                            normalizedSb.deleteCharAt(normalizedSb.length - 1)
                        }
                        normalizedSb.append('\n')
                        lastWasSpace = true
                    } else if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\u00A0') {
                        if (!lastWasSpace && normalizedSb.isNotEmpty()) {
                            normalizedSb.append(' ')
                            lastWasSpace = true
                        }
                    } else {
                        normalizedSb.append(ch)
                        lastWasSpace = false
                    }
                }
                indexMap[rawText.length] = normalizedSb.length
                val finalText = normalizedSb.toString().trimEnd()
                if (finalText.isNotEmpty()) {
                    val finalLen = finalText.length
                    val startChar = charCursor
                    val endChar = startChar + finalLen
                    charCursor = endChar + 1

                    if (headingLevel in 1..6) {
                        blocks += ChapterBlock.Heading(
                            level = headingLevel,
                            text = finalText,
                            startChar = startChar,
                            endChar = endChar
                        )
                    } else {
                        val remappedSpans = spans.mapNotNull { sp ->
                            val s = indexMap.getOrNull(sp.start.coerceIn(0, rawText.length)) ?: -1
                            val e = indexMap.getOrNull(sp.end.coerceIn(0, rawText.length)) ?: -1
                            val cs = s.coerceIn(0, finalLen)
                            val ce = e.coerceIn(0, finalLen)
                            if (s >= 0 && e > s && ce > cs) {
                                TextSpan(start = cs, end = ce, type = sp.type)
                            } else {
                                null
                            }
                        }
                        blocks += ChapterBlock.Paragraph(
                            text = finalText,
                            spans = remappedSpans,
                            isQuote = inQuoteDepth > 0,
                            isListItem = inListItem,
                            startChar = startChar,
                            endChar = endChar
                        )
                    }
                }
            }
            textBuf.setLength(0)
            spans.clear()
            activeBoldStarts.clear()
            activeItalicStarts.clear()
        }

        var pos = 0
        val matches = TOKEN_REGEX.findAll(cleaned)
        for (match in matches) {
            if (match.range.first > pos) {
                val chunk = decodeEntities(cleaned.substring(pos, match.range.first))
                textBuf.append(chunk)
            }
            pos = match.range.last + 1

            val isClose = match.groupValues[1] == "/"
            val tagName = match.groupValues[2].lowercase()
            val attrText = match.groupValues[3]
            val isSelfClosing = attrText.trimEnd().endsWith("/")

            when {
                tagName == "br" -> {
                    textBuf.append('\n')
                }

                tagName == "hr" -> {
                    flushBlock()
                    val startChar = charCursor
                    charCursor += 1
                    blocks += ChapterBlock.Divider(startChar = startChar, endChar = charCursor)
                }

                tagName == "img" || tagName == "image" -> {
                    val attrs = parseAttributes(attrText)
                    val src = attrs["src"] ?: attrs["xlink:href"] ?: attrs["href"]
                    if (!src.isNullOrBlank() && !src.startsWith("http", ignoreCase = true) && !src.startsWith("data:", ignoreCase = true)) {
                        flushBlock()
                        val resolved = resolveRelative(chapterDirRelative, src)
                        val startChar = charCursor
                        charCursor += 1
                        blocks += ChapterBlock.Image(
                            relativePath = resolved,
                            alt = decodeEntities(attrs["alt"].orEmpty()),
                            startChar = startChar,
                            endChar = charCursor
                        )
                    }
                }

                tagName == "b" || tagName == "strong" -> {
                    if (!isSelfClosing) {
                        if (!isClose) {
                            activeBoldStarts.addLast(textBuf.length)
                        } else if (activeBoldStarts.isNotEmpty()) {
                            val start = activeBoldStarts.removeLast()
                            if (textBuf.length > start) {
                                spans += TextSpan(start, textBuf.length, SpanStyleType.BOLD)
                            }
                        }
                    }
                }

                tagName == "i" || tagName == "em" -> {
                    if (!isSelfClosing) {
                        if (!isClose) {
                            activeItalicStarts.addLast(textBuf.length)
                        } else if (activeItalicStarts.isNotEmpty()) {
                            val start = activeItalicStarts.removeLast()
                            if (textBuf.length > start) {
                                spans += TextSpan(start, textBuf.length, SpanStyleType.ITALIC)
                            }
                        }
                    }
                }

                tagName == "blockquote" -> {
                    flushBlock()
                    if (!isClose && !isSelfClosing) {
                        inQuoteDepth++
                    } else if (isClose && inQuoteDepth > 0) {
                        inQuoteDepth--
                    }
                }

                tagName == "li" -> {
                    flushBlock()
                    inListItem = !isClose && !isSelfClosing
                }

                tagName.length == 2 && tagName[0] == 'h' && tagName[1] in '1'..'6' -> {
                    flushBlock()
                    headingLevel = if (!isClose && !isSelfClosing) tagName[1].digitToInt() else 0
                }

                tagName in BLOCK_TAGS -> {
                    flushBlock()
                    if (isClose) {
                        headingLevel = 0
                        inListItem = false
                    }
                }
            }
        }

        if (pos < cleaned.length) {
            textBuf.append(decodeEntities(cleaned.substring(pos)))
        }
        flushBlock()

        return blocks
    }

    fun decodeEntities(input: String): String {
        if (!input.contains('&')) return input
        var result = input
        for ((name, value) in NAMED_ENTITIES) {
            if (result.contains("&$name;")) {
                result = result.replace("&$name;", value)
            }
        }
        result = NUMERIC_ENTITY.replace(result) { m ->
            val raw = m.groupValues[1]
            val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
                raw.substring(1).toIntOrNull(16)
            } else {
                raw.toIntOrNull(10)
            }
            if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                m.value
            }
        }
        return result.replace(WHITESPACE_RUN, " ")
    }

    private fun parseAttributes(attrText: String): Map<String, String> {
        if (attrText.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (m in ATTR_REGEX.findAll(attrText)) {
            val key = m.groupValues[1].lowercase()
            val value = m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.groupValues[4] } }
            map[key] = value
        }
        return map
    }

    private fun resolveRelative(baseDir: String, href: String): String {
        val clean = href.substringBefore('#').substringBefore('?')
        val decoded = runCatching {
            java.net.URLDecoder.decode(clean.replace("+", "%2B"), Charsets.UTF_8.name())
        }.getOrDefault(clean)
        val combined = if (baseDir.isBlank()) decoded else "$baseDir/$decoded"
        return normalizePath(combined)
    }

    private fun normalizePath(path: String): String {
        val parts = ArrayDeque<String>()
        for (segment in path.replace('\\', '/').split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        return parts.joinToString("/")
    }
}
