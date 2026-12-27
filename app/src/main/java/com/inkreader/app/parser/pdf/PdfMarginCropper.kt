package com.inkreader.app.parser.pdf

/**
 * Pure-Kotlin white-margin detector for rendered PDF pages (JVM unit-testable without Android Bitmap).
 */
object PdfMarginCropper {

    data class CropRect(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /**
     * Scans ARGB pixels and returns a tight bounding box around non-white content with a small
     * breathing margin. Returns null when the page is blank, already fills the canvas, or when
     * cropping would discard an abnormally large region (defensive guard for sparse cover pages).
     */
    fun detectContentBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        whiteThreshold: Int = 242,
        paddingRatio: Float = 0.018f,
        step: Int = 2
    ): CropRect? {
        if (width <= 16 || height <= 16 || pixels.size < width * height) return null
        val safeStep = step.coerceAtLeast(1)

        var minX = width
        var maxX = -1
        var minY = height
        var maxY = -1

        var y = 0
        while (y < height) {
            val rowOffset = y * width
            var x = 0
            while (x < width) {
                val argb = pixels[rowOffset + x]
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                if (r < whiteThreshold || g < whiteThreshold || b < whiteThreshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += safeStep
            }
            y += safeStep
        }

        if (maxX < minX || maxY < minY) return null

        val padX = (width * paddingRatio).toInt().coerceAtLeast(6)
        val padY = (height * paddingRatio).toInt().coerceAtLeast(6)

        val left = (minX - padX).coerceAtLeast(0)
        val top = (minY - padY).coerceAtLeast(0)
        val right = (maxX + safeStep + padX).coerceAtMost(width)
        val bottom = (maxY + safeStep + padY).coerceAtMost(height)

        val cropW = right - left
        val cropH = bottom - top
        if (cropW <= 0 || cropH <= 0) return null

        val originalArea = width.toLong() * height.toLong()
        val cropArea = cropW.toLong() * cropH.toLong()

        // Skip cropping if virtually nothing would be trimmed (>= 94% kept)
        // or if the page is mostly blank (< 12% content box — e.g. sparse chapter divider).
        val ratio = cropArea.toDouble() / originalArea.toDouble()
        if (ratio >= 0.94 || ratio < 0.12) return null

        return CropRect(left = left, top = top, right = right, bottom = bottom)
    }
}
