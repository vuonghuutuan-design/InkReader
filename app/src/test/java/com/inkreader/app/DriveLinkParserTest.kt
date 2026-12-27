package com.inkreader.app

import com.inkreader.app.drive.DriveLinkParser
import com.inkreader.app.drive.DriveRefKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveLinkParserTest {

    @Test
    fun `parses folder, file, query-id, and raw drive urls cleanly`() {
        val folder = DriveLinkParser.parseDriveUrl("https://drive.google.com/drive/folders/15sAG5yeQTlJVzNLGeAtrIG1tdqFGD1nV?usp=sharing")
        assertNotNull(folder)
        assertEquals("15sAG5yeQTlJVzNLGeAtrIG1tdqFGD1nV", folder?.id)
        assertEquals(DriveRefKind.FOLDER, folder?.kind)

        val file = DriveLinkParser.parseDriveUrl("https://drive.google.com/file/d/1S2X4V-T1_SEFlCCCQ4XHtAXR0bsac7sA/view?usp=drivesdk")
        assertNotNull(file)
        assertEquals("1S2X4V-T1_SEFlCCCQ4XHtAXR0bsac7sA", file?.id)
        assertEquals(DriveRefKind.FILE, file?.kind)

        val query = DriveLinkParser.parseDriveUrl("https://drive.google.com/open?id=1LB9KskqH_yPLuMu1f8lxsSQMl8COk8HP")
        assertNotNull(query)
        assertEquals("1LB9KskqH_yPLuMu1f8lxsSQMl8COk8HP", query?.id)
        assertEquals(DriveRefKind.UNKNOWN, query?.kind)

        assertNull(DriveLinkParser.parseDriveUrl("not a drive url"))
    }

    @Test
    fun `parses embeddedfolderview html entries and keeps only folders and supported ebooks`() {
        val sampleHtml = """
            <html><head><title>Tủ Sách E-Ink - Google Drive</title></head><body>
            <div class="flip-entry" id="entry-SUBFOLDER_1234567890">
              <div class="flip-entry-info">
                <a href="https://drive.google.com/drive/folders/SUBFOLDER_1234567890?usp=drive_web">
                  <div class="flip-entry-title">Tiểu Thuyết &amp; Truyện</div>
                </a>
              </div>
            </div>
            <div class="flip-entry" id="entry-BOOK_EPUB_1234567890">
              <div class="flip-entry-info">
                <a href="https://drive.google.com/file/d/BOOK_EPUB_1234567890/view">
                  <div class="flip-entry-title">Nhà Giả Kim.epub</div>
                </a>
              </div>
            </div>
            <div class="flip-entry" id="entry-BOOK_PDF_1234567890">
              <div class="flip-entry-info">
                <a href="https://drive.google.com/file/d/BOOK_PDF_1234567890/view">
                  <div class="flip-entry-title">Clean Architecture.pdf</div>
                </a>
              </div>
            </div>
            <div class="flip-entry" id="entry-IGNORE_PNG_1234567890">
              <div class="flip-entry-info">
                <a href="https://drive.google.com/file/d/IGNORE_PNG_1234567890/view">
                  <div class="flip-entry-title">wallpaper.png</div>
                </a>
              </div>
            </div>
            </body></html>
        """.trimIndent()

        assertEquals("Tủ Sách E-Ink", DriveLinkParser.extractPageTitle(sampleHtml))
        val items = DriveLinkParser.parseEmbeddedFolderHtml(sampleHtml)
        assertEquals(3, items.size)
        assertTrue(items[0].isFolder)
        assertEquals("Tiểu Thuyết & Truyện", items[0].name)
        assertFalse(items[1].isFolder)
        assertEquals("Clean Architecture.pdf", items[1].name)
        assertEquals("Nhà Giả Kim.epub", items[2].name)
    }

    @Test
    fun `extracts large-file download confirm url and content-disposition filenames`() {
        val html = """
            <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
              <input type="hidden" name="id" value="FILE_12345">
              <input type="hidden" name="export" value="download">
              <input type="hidden" name="confirm" value="t">
            </form>
        """.trimIndent()
        val url = DriveLinkParser.extractLargeFileConfirmUrl(html)
        assertEquals("https://drive.usercontent.google.com/download?id=FILE_12345&export=download&confirm=t", url)

        assertEquals(
            "Dế Mèn Phiêu Lưu Ký.epub",
            DriveLinkParser.parseContentDispositionFileName("attachment; filename*=UTF-8''D%E1%BA%BF%20M%C3%A8n%20Phi%C3%AAu%20L%C6%B0u%20K%C3%BD.epub")
        )
        assertEquals(
            "sample.pdf",
            DriveLinkParser.parseContentDispositionFileName("attachment; filename=\"sample.pdf\"")
        )
    }
}
