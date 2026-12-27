package com.inkreader.app

import com.inkreader.app.domain.model.BookFormat
import com.inkreader.app.parser.BookParseException
import com.inkreader.app.parser.epub.EpubParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubParserTest {

    @Test
    fun parsesMinimalEpub2WithNcxAndMetadata() {
        val tempDir = Files.createTempDirectory("epub_test").toFile()
        try {
            val epubFile = File(tempDir, "sample.epub")
            val extractDir = File(tempDir, "out")
            createSampleEpub(epubFile)

            val parsed = EpubParser().parse(epubFile, extractDir, "Fallback Title")

            assertEquals(BookFormat.EPUB, parsed.format)
            assertEquals("Dế Mèn Phiêu Lưu Ký", parsed.title)
            assertEquals("Tô Hoài", parsed.author)
            assertEquals(2, parsed.totalUnits)
            assertEquals("Chương 1: Tôi sống độc lập", parsed.chapters[0].title)
            assertEquals("Chương 2: Cuộc phiêu lưu", parsed.chapters[1].title)
            assertEquals(2, parsed.toc.size)
            assertNotNull(parsed.coverPath)
            assertTrue(File(parsed.coverPath!!).exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test(expected = BookParseException.CorruptedFile::class)
    fun rejectsZipSlipEntry() {
        val tempDir = Files.createTempDirectory("epub_zipslip").toFile()
        try {
            val epubFile = File(tempDir, "evil.epub")
            ZipOutputStream(FileOutputStream(epubFile)).use { zos ->
                zos.putNextEntry(ZipEntry("../escape.txt"))
                zos.write("bad".toByteArray())
                zos.closeEntry()
            }
            EpubParser().parse(epubFile, File(tempDir, "out"), "Evil")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun createSampleEpub(target: File) {
        ZipOutputStream(FileOutputStream(target)).use { zos ->
            fun add(name: String, content: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content)
                zos.closeEntry()
            }

            add(
                "META-INF/container.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                  </rootfiles>
                </container>
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )

            add(
                "OEBPS/content.opf",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="uid">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>Dế Mèn Phiêu Lưu Ký</dc:title>
                    <dc:creator>Tô Hoài</dc:creator>
                    <meta name="cover" content="cover-img"/>
                  </metadata>
                  <manifest>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="cover-img" href="cover.png" media-type="image/png"/>
                    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine toc="ncx">
                    <itemref idref="ch1"/>
                    <itemref idref="ch2"/>
                  </spine>
                </package>
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )

            add(
                "OEBPS/toc.ncx",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                  <navMap>
                    <navPoint id="np1" playOrder="1">
                      <navLabel><text>Chương 1: Tôi sống độc lập</text></navLabel>
                      <content src="ch1.xhtml"/>
                    </navPoint>
                    <navPoint id="np2" playOrder="2">
                      <navLabel><text>Chương 2: Cuộc phiêu lưu</text></navLabel>
                      <content src="ch2.xhtml"/>
                    </navPoint>
                  </navMap>
                </ncx>
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )

            add("OEBPS/cover.png", byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
            add("OEBPS/ch1.xhtml", "<html><body><h1>Chương 1</h1><p>Xin chào</p></body></html>".toByteArray())
            add("OEBPS/ch2.xhtml", "<html><body><h1>Chương 2</h1><p>Tiếp tục</p></body></html>".toByteArray())
        }
    }
}
