package com.inkreader.app.drive

import java.net.URLDecoder

/**
 * Pure-Kotlin parser for Google Drive URLs, public embedded folder HTML, and large-file download
 * confirmation forms (zero Play Services / zero WebView dependency).
 */
object DriveLinkParser {

    private val SUPPORTED_EXTENSIONS = setOf("epub", "pdf", "azw3", "mobi")

    private val FOLDER_URL_REGEX = Regex("""/folders/([A-Za-z0-9_-]{10,})""")
    private val FILE_URL_REGEX = Regex("""/file/d/([A-Za-z0-9_-]{10,})""")
    private val ID_QUERY_REGEX = Regex("""[?&]id=([A-Za-z0-9_-]{10,})""")
    private val RAW_ID_REGEX = Regex("""^[A-Za-z0-9_-]{18,}$""")

    private val FLIP_ENTRY_REGEX = Regex(
        """<div[^>]+class="[^"]*flip-entry[^"]*"[^>]+id="entry-([A-Za-z0-9_-]+)"[^>]*>(.*?)</div>\s*</div>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val TITLE_REGEX = Regex(
        """class="[^"]*flip-entry-title[^"]*"[^>]*>(.*?)</div>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val HREF_REGEX = Regex(
        """href="([^"]+)"""",
        RegexOption.IGNORE_CASE
    )
    private val GENERIC_DRIVE_ANCHOR_REGEX = Regex(
        """<a[^>]+href="(https://drive\.google\.com/(?:file/d/|drive/(?:u/\d+/)?folders/|open\?id=)[^"]+)"[^>]*>(.*?)</a>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val PAGE_TITLE_REGEX = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val FORM_ACTION_REGEX = Regex("""<form[^>]+id="download-form"[^>]+action="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val HIDDEN_INPUT_REGEX = Regex("""<input[^>]+type="hidden"[^>]+name="([^"]+)"[^>]+value="([^"]*)"[^>]*/?>""", RegexOption.IGNORE_CASE)
    private val CONTENT_DISPOSITION_UTF8_REGEX = Regex("""filename\*\s*=\s*UTF-8''([^;\r\n]+)""", RegexOption.IGNORE_CASE)
    private val CONTENT_DISPOSITION_PLAIN_REGEX = Regex("""filename\s*=\s*"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)

    fun parseDriveUrl(rawInput: String): ParsedDriveRef? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        FOLDER_URL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { id ->
            return ParsedDriveRef(id = id, kind = DriveRefKind.FOLDER)
        }
        if (trimmed.contains("folderview", ignoreCase = true)) {
            ID_QUERY_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { id ->
                return ParsedDriveRef(id = id, kind = DriveRefKind.FOLDER)
            }
        }
        FILE_URL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { id ->
            return ParsedDriveRef(id = id, kind = DriveRefKind.FILE)
        }
        ID_QUERY_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { id ->
            return ParsedDriveRef(id = id, kind = DriveRefKind.UNKNOWN)
        }
        if (RAW_ID_REGEX.matches(trimmed)) {
            return ParsedDriveRef(id = trimmed, kind = DriveRefKind.UNKNOWN)
        }
        return null
    }

    fun isSupportedEbookFileName(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in SUPPORTED_EXTENSIONS
    }

    fun extractPageTitle(html: String): String {
        val raw = PAGE_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1).orEmpty()
        return decodeHtmlEntities(HTML_TAG_REGEX.replace(raw, " "))
            .replace(" - Google Drive", "")
            .trim()
    }

    /**
     * Parses entries from `https://drive.google.com/embeddedfolderview?id=<ID>#list`.
     * Returns folders first, then supported ebook files (.epub / .pdf / .azw3 / .mobi).
     */
    fun parseEmbeddedFolderHtml(html: String): List<DriveRemoteItem> {
        val seen = linkedMapOf<String, DriveRemoteItem>()

        for (match in FLIP_ENTRY_REGEX.findAll(html)) {
            val id = match.groupValues[1].trim()
            val body = match.groupValues[2]
            val href = HREF_REGEX.find(body)?.groupValues?.getOrNull(1).orEmpty()
            val rawTitle = TITLE_REGEX.find(body)?.groupValues?.getOrNull(1).orEmpty()
            val title = decodeHtmlEntities(HTML_TAG_REGEX.replace(rawTitle, " ")).trim()
            if (id.isNotEmpty() && title.isNotEmpty()) {
                val isFolder = href.contains("/folders/", ignoreCase = true)
                if (isFolder || isSupportedEbookFileName(title)) {
                    seen.putIfAbsent(
                        id,
                        DriveRemoteItem(
                            id = id,
                            name = title,
                            isFolder = isFolder,
                            webUrl = decodeHtmlEntities(href)
                        )
                    )
                }
            }
        }

        if (seen.isEmpty()) {
            for (match in GENERIC_DRIVE_ANCHOR_REGEX.findAll(html)) {
                val url = decodeHtmlEntities(match.groupValues[1])
                val title = decodeHtmlEntities(HTML_TAG_REGEX.replace(match.groupValues[2], " ")).trim()
                val parsed = parseDriveUrl(url) ?: continue
                if (title.isEmpty()) continue
                val isFolder = parsed.kind == DriveRefKind.FOLDER
                if (isFolder || isSupportedEbookFileName(title)) {
                    seen.putIfAbsent(
                        parsed.id,
                        DriveRemoteItem(
                            id = parsed.id,
                            name = title,
                            isFolder = isFolder,
                            webUrl = url
                        )
                    )
                }
            }
        }

        return seen.values.sortedWith(
            compareBy<DriveRemoteItem> { !it.isFolder }.thenBy { it.name.lowercase() }
        )
    }

    /**
     * Parses confirmation URL & query params when Google Drive serves a virus-scan interstitial
     * HTML page for large files instead of immediate binary payload.
     */
    fun extractLargeFileConfirmUrl(html: String): String? {
        val action = FORM_ACTION_REGEX.find(html)?.groupValues?.getOrNull(1)?.let(::decodeHtmlEntities)
            ?: return null
        val params = buildList {
            for (m in HIDDEN_INPUT_REGEX.findAll(html)) {
                val k = decodeHtmlEntities(m.groupValues[1])
                val v = decodeHtmlEntities(m.groupValues[2])
                if (k.isNotEmpty()) add("$k=${java.net.URLEncoder.encode(v, "UTF-8")}")
            }
        }
        return if (params.isEmpty()) action else {
            val sep = if ('?' in action) '&' else '?'
            "$action$sep${params.joinToString("&")}"
        }
    }

    fun parseContentDispositionFileName(headerValue: String?): String? {
        if (headerValue.isNullOrBlank()) return null
        CONTENT_DISPOSITION_UTF8_REGEX.find(headerValue)?.groupValues?.getOrNull(1)?.let { encoded ->
            return runCatching { URLDecoder.decode(encoded.trim(), "UTF-8") }.getOrNull()
        }
        CONTENT_DISPOSITION_PLAIN_REGEX.find(headerValue)?.groupValues?.getOrNull(1)?.let { plain ->
            return plain.trim().takeIf { it.isNotEmpty() }
        }
        return null
    }

    fun decodeHtmlEntities(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("""\s+"""), " ")
    }
}
