package com.inkreader.app.parser.epub

import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.domain.model.ReflowableChapter
import com.inkreader.app.domain.model.TocItem
import com.inkreader.app.parser.BookParseException
import com.inkreader.app.parser.BookParser
import com.inkreader.app.parser.ParsedBook
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-Kotlin EPUB 2/3 parser using standard JDK XML + ZIP APIs (no Android runtime required,
 * so it is directly unit-testable on the JVM).
 */
class EpubParser : BookParser {
    override val format: BookFormat = BookFormat.EPUB

    override fun parse(bookFile: File, outputDir: File, fallbackTitle: String): ParsedBook {
        if (!bookFile.exists()) {
            throw BookParseException.CorruptedFile("Không tìm thấy file EPUB: ${bookFile.name}")
        }
        outputDir.mkdirs()

        try {
            extractZipSafely(bookFile, outputDir)
        } catch (e: BookParseException) {
            throw e
        } catch (e: Exception) {
            throw BookParseException.CorruptedFile("Không thể giải nén file EPUB", e)
        }

        val containerFile = File(outputDir, "META-INF/container.xml")
        if (!containerFile.exists()) {
            throw BookParseException.CorruptedFile("Thiếu META-INF/container.xml trong EPUB")
        }

        val opfRelativePath = parseContainerForOpfPath(containerFile)
            ?: throw BookParseException.CorruptedFile("Không tìm thấy đường dẫn OPF trong container.xml")
        val opfFile = File(outputDir, opfRelativePath)
        if (!opfFile.exists()) {
            throw BookParseException.CorruptedFile("Không tìm thấy file OPF: $opfRelativePath")
        }

        val opfDirRelative = opfRelativePath.substringBeforeLast('/', missingDelimiterValue = "")
        val opfDoc = parseXml(opfFile)

        val title = firstTextByLocalName(opfDoc.documentElement, "title")
            ?.takeIf { it.isNotBlank() } ?: fallbackTitle
        val author = firstTextByLocalName(opfDoc.documentElement, "creator")
            ?.takeIf { it.isNotBlank() } ?: "Không rõ tác giả"

        val manifest = mutableMapOf<String, ManifestItem>()
        var coverIdFromMeta: String? = null

        val metaNodes = opfDoc.getElementsByTagNameNS("*", "meta")
        for (i in 0 until metaNodes.length) {
            val el = metaNodes.item(i) as? Element ?: continue
            if (el.getAttribute("name") == "cover") {
                coverIdFromMeta = el.getAttribute("content").takeIf { it.isNotBlank() }
            }
        }

        val itemNodes = opfDoc.getElementsByTagNameNS("*", "item")
        for (i in 0 until itemNodes.length) {
            val el = itemNodes.item(i) as? Element ?: continue
            val id = el.getAttribute("id")
            val href = decodeHref(el.getAttribute("href"))
            val mediaType = el.getAttribute("media-type")
            val properties = el.getAttribute("properties")
            if (id.isNotBlank() && href.isNotBlank()) {
                manifest[id] = ManifestItem(
                    id = id,
                    href = href,
                    mediaType = mediaType,
                    properties = properties
                )
            }
        }

        val spineChapters = mutableListOf<ReflowableChapter>()
        val spinePathToIndex = mutableMapOf<String, Int>()
        val itemRefNodes = opfDoc.getElementsByTagNameNS("*", "itemref")
        for (i in 0 until itemRefNodes.length) {
            val el = itemRefNodes.item(i) as? Element ?: continue
            val idRef = el.getAttribute("idref")
            val item = manifest[idRef] ?: continue
            val relativePath = resolveRelativePath(opfDirRelative, item.href)
            if (File(outputDir, relativePath).exists()) {
                val chapterIndex = spineChapters.size
                spinePathToIndex[normalizePath(relativePath)] = chapterIndex
                spineChapters += ReflowableChapter(
                    index = chapterIndex,
                    title = "Chương ${chapterIndex + 1}",
                    href = item.href,
                    relativePath = relativePath
                )
            }
        }

        if (spineChapters.isEmpty()) {
            throw BookParseException.CorruptedFile("EPUB không có nội dung chương đọc hợp lệ")
        }

        val toc = parseToc(outputDir, opfDirRelative, manifest, spinePathToIndex)
        val tocTitleByUnit = toc.groupBy { it.unitIndex }.mapValues { it.value.first().title }
        val namedChapters = spineChapters.map { ch ->
            val tocTitle = tocTitleByUnit[ch.index]
            if (tocTitle != null) ch.copy(title = tocTitle) else ch
        }

        val coverItem = manifest.values.firstOrNull {
            it.properties.split(' ').contains("cover-image")
        } ?: coverIdFromMeta?.let { manifest[it] }
        val coverPath = coverItem?.let {
            val candidate = File(outputDir, resolveRelativePath(opfDirRelative, it.href))
            if (candidate.exists()) candidate.absolutePath else null
        }

        return ParsedBook(
            title = title,
            author = author,
            format = BookFormat.EPUB,
            coverPath = coverPath,
            extractedDir = outputDir.absolutePath,
            totalUnits = namedChapters.size,
            chapters = namedChapters,
            toc = toc.ifEmpty {
                namedChapters.map { TocItem(title = it.title, unitIndex = it.index, href = it.href) }
            }
        )
    }

    private fun extractZipSafely(zipFile: File, targetDir: File) {
        val targetCanonical = targetDir.canonicalPath + File.separator
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(targetCanonical) &&
                    outFile.canonicalPath != targetDir.canonicalPath
                ) {
                    throw BookParseException.CorruptedFile("Phát hiện đường dẫn không an toàn trong EPUB")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        }
    }

    private fun parseContainerForOpfPath(containerFile: File): String? {
        val doc = parseXml(containerFile)
        val rootFiles = doc.getElementsByTagNameNS("*", "rootfile")
        for (i in 0 until rootFiles.length) {
            val el = rootFiles.item(i) as? Element ?: continue
            val fullPath = el.getAttribute("full-path")
            if (fullPath.isNotBlank()) return decodeHref(fullPath)
        }
        return null
    }

    private fun parseToc(
        outputDir: File,
        opfDirRelative: String,
        manifest: Map<String, ManifestItem>,
        spinePathToIndex: Map<String, Int>
    ): List<TocItem> {
        val navItem = manifest.values.firstOrNull {
            it.properties.split(' ').contains("nav")
        }
        if (navItem != null) {
            val navPath = resolveRelativePath(opfDirRelative, navItem.href)
            val navFile = File(outputDir, navPath)
            if (navFile.exists()) {
                val parsed = parseEpub3Nav(navFile, navPath.substringBeforeLast('/', ""), spinePathToIndex)
                if (parsed.isNotEmpty()) return parsed
            }
        }

        val ncxItem = manifest.values.firstOrNull {
            it.mediaType.equals("application/x-dtbncx+xml", ignoreCase = true) ||
                it.href.endsWith(".ncx", ignoreCase = true)
        }
        if (ncxItem != null) {
            val ncxPath = resolveRelativePath(opfDirRelative, ncxItem.href)
            val ncxFile = File(outputDir, ncxPath)
            if (ncxFile.exists()) {
                return parseNcx(ncxFile, ncxPath.substringBeforeLast('/', ""), spinePathToIndex)
            }
        }

        return emptyList()
    }

    private fun parseEpub3Nav(
        navFile: File,
        navDirRelative: String,
        spinePathToIndex: Map<String, Int>
    ): List<TocItem> {
        return runCatching {
            val doc = parseXml(navFile)
            val anchors: NodeList = doc.getElementsByTagNameNS("*", "a")
            val result = mutableListOf<TocItem>()
            for (i in 0 until anchors.length) {
                val el = anchors.item(i) as? Element ?: continue
                val label = el.textContent?.trim()?.takeIf { it.isNotBlank() } ?: continue
                val rawHref = decodeHref(el.getAttribute("href"))
                val cleanHref = rawHref.substringBefore('#')
                val resolved = normalizePath(resolveRelativePath(navDirRelative, cleanHref))
                val unitIndex = spinePathToIndex[resolved] ?: continue
                result += TocItem(title = label, unitIndex = unitIndex, href = rawHref)
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun parseNcx(
        ncxFile: File,
        ncxDirRelative: String,
        spinePathToIndex: Map<String, Int>
    ): List<TocItem> {
        return runCatching {
            val doc = parseXml(ncxFile)
            val navPoints = doc.getElementsByTagNameNS("*", "navPoint")
            val result = mutableListOf<TocItem>()
            for (i in 0 until navPoints.length) {
                val point = navPoints.item(i) as? Element ?: continue
                val text = firstTextByLocalName(point, "text")?.trim()?.takeIf { it.isNotBlank() } ?: continue
                val contentNodes = point.getElementsByTagNameNS("*", "content")
                val contentEl = (0 until contentNodes.length)
                    .mapNotNull { contentNodes.item(it) as? Element }
                    .firstOrNull { it.parentNode == point } ?: continue
                val rawSrc = decodeHref(contentEl.getAttribute("src"))
                val cleanSrc = rawSrc.substringBefore('#')
                val resolved = normalizePath(resolveRelativePath(ncxDirRelative, cleanSrc))
                val unitIndex = spinePathToIndex[resolved] ?: continue
                result += TocItem(title = text, unitIndex = unitIndex, href = rawSrc)
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun parseXml(file: File) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }.newDocumentBuilder().parse(file)

    private fun firstTextByLocalName(root: Element, localName: String): String? {
        val nodes = root.getElementsByTagNameNS("*", localName)
        return if (nodes.length > 0) nodes.item(0).textContent?.trim() else null
    }

    private fun decodeHref(raw: String): String {
        val safe = raw.replace("+", "%2B")
        return runCatching { URLDecoder.decode(safe, Charsets.UTF_8.name()) }.getOrDefault(raw)
    }

    private fun resolveRelativePath(baseDir: String, href: String): String {
        val withoutFragment = href.substringBefore('#')
        val combined = if (baseDir.isBlank()) withoutFragment else "$baseDir/$withoutFragment"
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

    private data class ManifestItem(
        val id: String,
        val href: String,
        val mediaType: String,
        val properties: String
    )
}
