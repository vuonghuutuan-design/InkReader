package com.inkreader.app.ui.reader

import com.inkreader.app.domain.model.TapZonePreset

enum class TapZoneAction {
    PREV_PAGE,
    NEXT_PAGE,
    TOGGLE_MENU
}

/**
 * Pure, zero-delay tap-zone resolver invoked directly on `MotionEvent.ACTION_UP`
 * (no double-tap wait latency on E-Ink displays).
 */
object TapZoneResolver {
    fun resolve(
        x: Float,
        y: Float,
        width: Int,
        height: Int,
        preset: TapZonePreset
    ): TapZoneAction {
        if (width <= 0 || height <= 0) return TapZoneAction.TOGGLE_MENU
        val rx = (x / width.toFloat()).coerceIn(0f, 1f)
        val ry = (y / height.toFloat()).coerceIn(0f, 1f)

        return when (preset) {
            TapZonePreset.STANDARD -> when {
                rx < 0.28f -> TapZoneAction.PREV_PAGE
                rx > 0.72f -> TapZoneAction.NEXT_PAGE
                else -> TapZoneAction.TOGGLE_MENU
            }

            TapZonePreset.RIGHT_HAND_NEXT -> when {
                ry < 0.22f && rx in 0.25f..0.75f -> TapZoneAction.TOGGLE_MENU
                ry < 0.22f && rx < 0.25f -> TapZoneAction.PREV_PAGE
                rx in 0.32f..0.68f && ry in 0.30f..0.70f -> TapZoneAction.TOGGLE_MENU
                else -> TapZoneAction.NEXT_PAGE
            }

            TapZonePreset.TOP_BOTTOM -> when {
                ry < 0.28f -> TapZoneAction.PREV_PAGE
                ry > 0.72f -> TapZoneAction.NEXT_PAGE
                else -> TapZoneAction.TOGGLE_MENU
            }
        }
    }
}

/**
 * Computes the off-thread Bitmap pre-render order (`X`, then `X+1`, then `X-1`)
 * clamped cleanly to valid page indices `[0, totalPages - 1]`.
 */
object PagePrefetchPlanner {
    fun targetIndices(currentPage: Int, totalPages: Int): List<Int> {
        if (totalPages <= 0) return emptyList()
        val safe = currentPage.coerceIn(0, totalPages - 1)
        val list = ArrayList<Int>(3)
        list += safe
        if (safe + 1 < totalPages) list += safe + 1
        if (safe - 1 >= 0) list += safe - 1
        return list
    }

    fun adjacentOnly(currentPage: Int, totalPages: Int): List<Int> {
        if (totalPages <= 0) return emptyList()
        val safe = currentPage.coerceIn(0, totalPages - 1)
        val list = ArrayList<Int>(2)
        if (safe + 1 < totalPages) list += safe + 1
        if (safe - 1 >= 0) list += safe - 1
        return list
    }
}
