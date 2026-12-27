package com.inkreader.app.stylus

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class StylusTool(val label: String, val code: String) {
    PEN("Bút viết", "P"),
    HIGHLIGHTER("Đánh dấu", "H"),
    ERASER("Tẩy nét", "E");

    fun togglePenHighlighter(): StylusTool = when (this) {
        PEN -> HIGHLIGHTER
        HIGHLIGHTER, ERASER -> PEN
    }

    companion object {
        fun fromCode(code: String): StylusTool =
            entries.firstOrNull { it.code == code } ?: PEN
    }
}

/**
 * Normalized stroke point `(x, y)` in `[0f..1f]` relative to the reading canvas dimensions.
 */
data class NormalizedPoint(
    val x: Float,
    val y: Float,
    val pressure: Float = 0.5f
)

data class InkStroke(
    val id: Long,
    val tool: StylusTool,
    val widthRatio: Float,
    val points: List<NormalizedPoint>
)

/**
 * Ultra-compact, zero-dependency stroke serializer for SQLite/Room persistence on E-Ink tablets.
 * Format: `v1|id,toolCode,widthRatio,x:y:p;x:y:p|...`
 */
object PageInkCodec {
    private const val HEADER = "v1"

    fun encode(strokes: List<InkStroke>): String {
        if (strokes.isEmpty()) return ""
        val sb = StringBuilder(strokes.size * 64)
        sb.append(HEADER)
        for (stroke in strokes) {
            if (stroke.points.isEmpty()) continue
            sb.append('|')
            sb.append(stroke.id).append(',')
            sb.append(stroke.tool.code).append(',')
            sb.append(format4(stroke.widthRatio)).append(',')
            stroke.points.forEachIndexed { idx, pt ->
                if (idx > 0) sb.append(';')
                sb.append(format4(pt.x)).append(':')
                sb.append(format4(pt.y)).append(':')
                sb.append(format2(pt.pressure))
            }
        }
        return sb.toString()
    }

    fun decode(raw: String?): List<InkStroke> {
        if (raw.isNullOrBlank()) return emptyList()
        val parts = raw.split('|')
        if (parts.isEmpty() || parts[0] != HEADER) return emptyList()
        val out = ArrayList<InkStroke>(parts.size - 1)
        for (i in 1 until parts.size) {
            val token = parts[i]
            if (token.isBlank()) continue
            val cols = token.split(',', limit = 4)
            if (cols.size < 4) continue
            val id = cols[0].toLongOrNull() ?: continue
            val tool = StylusTool.fromCode(cols[1])
            val widthRatio = cols[2].toFloatOrNull()?.coerceIn(0.0005f, 0.08f) ?: 0.003f
            val ptTokens = cols[3].split(';')
            val pts = ArrayList<NormalizedPoint>(ptTokens.size)
            for (ptTok in ptTokens) {
                val pCols = ptTok.split(':')
                if (pCols.size < 2) continue
                val x = pCols[0].toFloatOrNull() ?: continue
                val y = pCols[1].toFloatOrNull() ?: continue
                val pressure = pCols.getOrNull(2)?.toFloatOrNull() ?: 0.5f
                pts += NormalizedPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), pressure.coerceIn(0f, 1f))
            }
            if (pts.isNotEmpty()) {
                out += InkStroke(id = id, tool = tool, widthRatio = widthRatio, points = pts)
            }
        }
        return out
    }

    private fun format4(v: Float): String = "%.4f".format(java.util.Locale.US, v)
    private fun format2(v: Float): String = "%.2f".format(java.util.Locale.US, v)
}

/**
 * Geometric hit-tester used by `TOOL_TYPE_ERASER` (flipped EMR stylus) to erase intersecting strokes.
 */
object InkStrokeHitTester {
    fun intersects(
        stroke: InkStroke,
        normX: Float,
        normY: Float,
        radiusNorm: Float
    ): Boolean {
        val pts = stroke.points
        if (pts.isEmpty()) return false
        val threshold = max(radiusNorm, stroke.widthRatio * 0.65f)
        if (pts.size == 1) {
            return hypot(pts[0].x - normX, pts[0].y - normY) <= threshold
        }
        for (i in 0 until pts.size - 1) {
            val dist = pointToSegmentDistance(
                px = normX,
                py = normY,
                ax = pts[i].x,
                ay = pts[i].y,
                bx = pts[i + 1].x,
                by = pts[i + 1].y
            )
            if (dist <= threshold) return true
        }
        return false
    }

    private fun pointToSegmentDistance(
        px: Float,
        py: Float,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float
    ): Float {
        val abx = bx - ax
        val aby = by - ay
        val lenSq = abx * abx + aby * aby
        if (lenSq <= 1e-10f) return hypot(px - ax, py - ay)
        val t = min(1f, max(0f, ((px - ax) * abx + (py - ay) * aby) / lenSq))
        val projX = ax + t * abx
        val projY = ay + t * aby
        return hypot(px - projX, py - projY)
    }
}
