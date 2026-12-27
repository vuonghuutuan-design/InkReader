package com.inkreader.app

import com.inkreader.app.domain.model.TapZonePreset
import com.inkreader.app.parser.FtsQuerySanitizer
import com.inkreader.app.stylus.InkStroke
import com.inkreader.app.stylus.InkStrokeHitTester
import com.inkreader.app.stylus.NormalizedPoint
import com.inkreader.app.stylus.PageInkCodec
import com.inkreader.app.stylus.StylusTool
import com.inkreader.app.ui.reader.PagePrefetchPlanner
import com.inkreader.app.ui.reader.TapZoneAction
import com.inkreader.app.ui.reader.TapZoneResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AinoteAir2OptimizationTest {

    @Test
    fun tapZoneResolver_standardAndAlternativePresets() {
        // STANDARD: Left=Prev, Center=Menu, Right=Next
        assertEquals(TapZoneAction.PREV_PAGE, TapZoneResolver.resolve(100f, 500f, 1000, 1500, TapZonePreset.STANDARD))
        assertEquals(TapZoneAction.TOGGLE_MENU, TapZoneResolver.resolve(500f, 500f, 1000, 1500, TapZonePreset.STANDARD))
        assertEquals(TapZoneAction.NEXT_PAGE, TapZoneResolver.resolve(850f, 500f, 1000, 1500, TapZonePreset.STANDARD))

        // RIGHT_HAND_NEXT: both left and right advance page; top-left goes back; center toggles menu
        assertEquals(TapZoneAction.NEXT_PAGE, TapZoneResolver.resolve(120f, 900f, 1000, 1500, TapZonePreset.RIGHT_HAND_NEXT))
        assertEquals(TapZoneAction.NEXT_PAGE, TapZoneResolver.resolve(880f, 900f, 1000, 1500, TapZonePreset.RIGHT_HAND_NEXT))
        assertEquals(TapZoneAction.PREV_PAGE, TapZoneResolver.resolve(100f, 100f, 1000, 1500, TapZonePreset.RIGHT_HAND_NEXT))
        assertEquals(TapZoneAction.TOGGLE_MENU, TapZoneResolver.resolve(500f, 750f, 1000, 1500, TapZonePreset.RIGHT_HAND_NEXT))

        // TOP_BOTTOM: Top=Prev, Center=Menu, Bottom=Next
        assertEquals(TapZoneAction.PREV_PAGE, TapZoneResolver.resolve(500f, 150f, 1000, 1500, TapZonePreset.TOP_BOTTOM))
        assertEquals(TapZoneAction.TOGGLE_MENU, TapZoneResolver.resolve(500f, 750f, 1000, 1500, TapZonePreset.TOP_BOTTOM))
        assertEquals(TapZoneAction.NEXT_PAGE, TapZoneResolver.resolve(500f, 1300f, 1000, 1500, TapZonePreset.TOP_BOTTOM))
    }

    @Test
    fun pagePrefetchPlanner_ordersCurrentNextPrevAndClampsBounds() {
        assertEquals(listOf(0, 1), PagePrefetchPlanner.targetIndices(0, 5))
        assertEquals(listOf(2, 3, 1), PagePrefetchPlanner.targetIndices(2, 5))
        assertEquals(listOf(4, 3), PagePrefetchPlanner.targetIndices(4, 5))
        assertEquals(listOf(3, 1), PagePrefetchPlanner.adjacentOnly(2, 5))
        assertEquals(emptyList<Int>(), PagePrefetchPlanner.targetIndices(0, 0))
    }

    @Test
    fun pageInkCodec_roundTripsPenAndHighlighterStrokes() {
        val original = listOf(
            InkStroke(
                id = 101L,
                tool = StylusTool.PEN,
                widthRatio = 0.0028f,
                points = listOf(
                    NormalizedPoint(0.10f, 0.20f, 0.45f),
                    NormalizedPoint(0.25f, 0.35f, 0.72f)
                )
            ),
            InkStroke(
                id = 202L,
                tool = StylusTool.HIGHLIGHTER,
                widthRatio = 0.0220f,
                points = listOf(
                    NormalizedPoint(0.15f, 0.50f, 0.50f),
                    NormalizedPoint(0.80f, 0.50f, 0.50f)
                )
            )
        )

        val encoded = PageInkCodec.encode(original)
        assertTrue(encoded.startsWith("v1|"))

        val decoded = PageInkCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals(101L, decoded[0].id)
        assertEquals(StylusTool.PEN, decoded[0].tool)
        assertEquals(2, decoded[0].points.size)
        assertEquals(0.25f, decoded[0].points[1].x, 0.001f)
        assertEquals(StylusTool.HIGHLIGHTER, decoded[1].tool)
        assertEquals(0.80f, decoded[1].points[1].x, 0.001f)

        assertTrue(PageInkCodec.decode("").isEmpty())
    }

    @Test
    fun inkStrokeHitTester_detectsEraserIntersectionAccurately() {
        val horizontalStroke = InkStroke(
            id = 1L,
            tool = StylusTool.PEN,
            widthRatio = 0.003f,
            points = listOf(
                NormalizedPoint(0.20f, 0.50f),
                NormalizedPoint(0.80f, 0.50f)
            )
        )

        // Direct hit along midpoint
        assertTrue(InkStrokeHitTester.intersects(horizontalStroke, 0.50f, 0.51f, radiusNorm = 0.022f))
        // Far away from segment
        assertFalse(InkStrokeHitTester.intersects(horizontalStroke, 0.50f, 0.70f, radiusNorm = 0.022f))
        // Past endpoint beyond radius
        assertFalse(InkStrokeHitTester.intersects(horizontalStroke, 0.90f, 0.50f, radiusNorm = 0.022f))
    }

    @Test
    fun stylusTool_sideButtonTogglesPenAndHighlighter() {
        assertEquals(StylusTool.HIGHLIGHTER, StylusTool.PEN.togglePenHighlighter())
        assertEquals(StylusTool.PEN, StylusTool.HIGHLIGHTER.togglePenHighlighter())
        assertEquals(StylusTool.PEN, StylusTool.ERASER.togglePenHighlighter())
    }

    @Test
    fun ftsQuerySanitizer_handlesVietnameseUnicodeAndUnsafeSyntax() {
        assertEquals("đọc* sách* e* ink*", FtsQuerySanitizer.toMatchQuery("  đọc sách (e-ink)!  "))
        assertEquals("chương* 1*", FtsQuerySanitizer.toMatchQuery("\"chương\" 1:*"))
        assertNull(FtsQuerySanitizer.toMatchQuery("   --- *** ???  "))

        val (snippet, ratio) = FtsQuerySanitizer.extractSnippetAndProgress(
            text = "Đây là đoạn mở đầu dài hơn một chút trước khi xuất hiện từ khóa AINOTE Air 2 ở giữa chương sách.",
            rawQuery = "AINOTE"
        )
        assertTrue(snippet.contains("AINOTE"))
        assertTrue(ratio > 0.3f && ratio < 0.9f)
    }
}
