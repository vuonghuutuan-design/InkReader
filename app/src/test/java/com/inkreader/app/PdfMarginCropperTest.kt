package com.inkreader.app

import com.inkreader.app.parser.pdf.PdfMarginCropper
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfMarginCropperTest {

    @Test
    fun cropsGenerousWhiteMarginsAroundPageContent() {
        val width = 200
        val height = 300
        val white = 0xFFFFFFFF.toInt()
        val dark = 0xFF222222.toInt()
        val pixels = IntArray(width * height) { white }

        // Draw content rectangle from (40, 50) to (160, 240)
        for (y in 50 until 240) {
            for (x in 40 until 160) {
                pixels[y * width + x] = dark
            }
        }

        val rect = PdfMarginCropper.detectContentBounds(pixels, width, height)
        assertNotNull(rect)
        rect!!
        assertTrue(rect.left in 30..40)
        assertTrue(rect.top in 40..50)
        assertTrue(rect.right in 160..172)
        assertTrue(rect.bottom in 240..254)
        assertTrue(rect.width < width)
        assertTrue(rect.height < height)
    }

    @Test
    fun skipsCroppingWhenPageIsBlank() {
        val white = 0xFFFFFFFF.toInt()
        val pixels = IntArray(100 * 100) { white }
        assertNull(PdfMarginCropper.detectContentBounds(pixels, 100, 100))
    }

    @Test
    fun skipsCroppingWhenContentAlreadyFillsPage() {
        val white = 0xFFFFFFFF.toInt()
        val dark = 0xFF101010.toInt()
        val pixels = IntArray(100 * 100) { white }
        for (y in 1 until 99) {
            for (x in 1 until 99) {
                pixels[y * 100 + x] = dark
            }
        }
        assertNull(PdfMarginCropper.detectContentBounds(pixels, 100, 100))
    }
}
