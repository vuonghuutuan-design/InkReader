package com.inkreader.app.ui.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.inkreader.app.stylus.InkStroke
import com.inkreader.app.stylus.InkStrokeHitTester
import com.inkreader.app.stylus.NormalizedPoint
import com.inkreader.app.stylus.StylusTool
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Low-latency transparent EMR Stylus annotation overlay for iFLYTEK AINOTE Air 2.
 *
 * Implements standard Android Stylus APIs:
 * - **Strict Palm Rejection:** Inspects [MotionEvent.getToolType] and ignores all `TOOL_TYPE_FINGER`
 *   events while a stylus is hovering (`ACTION_HOVER_ENTER/MOVE`), writing, or within a 350ms post-stroke
 *   palm cooldown window. When no stylus is active, finger events pass straight through (`return false`)
 *   to the underlying reader view for instant tap-zone page turns.
 * - **Eraser Flip Support:** `TOOL_TYPE_ERASER` automatically erases intersecting strokes when the
 *   EMR stylus is flipped upside down.
 * - **Side Button Support:** `BUTTON_STYLUS_PRIMARY` press toggles seamlessly between Freehand Pen
 *   and E-Ink Highlighter tools.
 * - **Dirty-Rect Invalidation:** Only invalidates the tight bounding box (`invalidate(dirtyRect)`) of
 *   the active segment or erased stroke — never re-rendering the underlying ebook page bitmap while writing.
 */
class EmrStylusOverlayView(context: Context) : View(context) {

    var activeTool: StylusTool = StylusTool.PEN
    var isDarkTheme: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                updatePaintColors()
                invalidate()
            }
        }

    var onStrokesChanged: ((List<InkStroke>) -> Unit)? = null
    var onToolToggledBySideButton: ((StylusTool) -> Unit)? = null

    private val strokes = mutableListOf<InkStroke>()
    private val activePoints = mutableListOf<NormalizedPoint>()
    private val activePath = Path()
    private val reusablePath = Path()
    private val dirtyRect = Rect()

    private var activeDrawingTool: StylusTool = StylusTool.PEN
    private var isDrawing = false
    private var isErasing = false
    private var eraseModified = false
    private var stylusHovering = false
    private var lastStylusActivityMs = 0L
    private var primaryButtonWasDown = false
    private var lastX = 0f
    private var lastY = 0f

    private val penPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.BLACK
    }

    private val highlighterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(85, 68, 68, 68)
    }

    init {
        setWillNotDraw(false)
        overScrollMode = OVER_SCROLL_NEVER
        updatePaintColors()
    }

    fun setPersistedStrokes(newStrokes: List<InkStroke>) {
        if (isDrawing || isErasing) return
        if (strokes == newStrokes) return
        strokes.clear()
        strokes.addAll(newStrokes)
        invalidate()
    }

    private fun updatePaintColors() {
        penPaint.color = if (isDarkTheme) Color.rgb(245, 245, 245) else Color.BLACK
        highlighterPaint.color = if (isDarkTheme) {
            Color.argb(95, 210, 210, 210)
        } else {
            Color.argb(85, 68, 68, 68)
        }
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val toolType = event.getToolType(event.actionIndex)
        val isStylusOrEraser = toolType == MotionEvent.TOOL_TYPE_STYLUS ||
            toolType == MotionEvent.TOOL_TYPE_ERASER
        if (!isStylusOrEraser) return super.onHoverEvent(event)

        checkSideButtonToggle(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE -> {
                stylusHovering = true
                lastStylusActivityMs = SystemClock.uptimeMillis()
                return true
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                stylusHovering = false
                lastStylusActivityMs = SystemClock.uptimeMillis()
                return true
            }
        }
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val toolType = event.getToolType(event.actionIndex)
        val now = SystemClock.uptimeMillis()

        // Strict Palm Rejection: never pass finger events while stylus is hovering, writing, or within cooldown
        if (toolType != MotionEvent.TOOL_TYPE_STYLUS && toolType != MotionEvent.TOOL_TYPE_ERASER) {
            val withinPalmCooldown = stylusHovering || isDrawing || isErasing ||
                (now - lastStylusActivityMs < PALM_COOLDOWN_MS)
            // Consume & ignore accidental palm touches; otherwise let finger tap-zones pass through!
            return withinPalmCooldown
        }

        lastStylusActivityMs = now
        checkSideButtonToggle(event)

        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val useEraser = (toolType == MotionEvent.TOOL_TYPE_ERASER) || (activeTool == StylusTool.ERASER)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (useEraser) {
                    isErasing = true
                    isDrawing = false
                    eraseModified = false
                    eraseAt(event.x, event.y, w, h)
                } else {
                    isDrawing = true
                    isErasing = false
                    activeDrawingTool = activeTool
                    activePoints.clear()
                    activePath.reset()
                    activePath.moveTo(event.x, event.y)
                    activePoints += NormalizedPoint(
                        x = (event.x / w).coerceIn(0f, 1f),
                        y = (event.y / h).coerceIn(0f, 1f),
                        pressure = event.pressure.coerceIn(0f, 1f)
                    )
                    lastX = event.x
                    lastY = event.y
                    invalidateSegment(event.x, event.y, event.x, event.y, activeDrawingTool)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isErasing) {
                    for (hist in 0 until event.historySize) {
                        eraseAt(event.getHistoricalX(hist), event.getHistoricalY(hist), w, h)
                    }
                    eraseAt(event.x, event.y, w, h)
                } else if (isDrawing) {
                    var minX = lastX
                    var maxX = lastX
                    var minY = lastY
                    var maxY = lastY

                    for (hist in 0 until event.historySize) {
                        val hx = event.getHistoricalX(hist)
                        val hy = event.getHistoricalY(hist)
                        val hp = event.getHistoricalPressure(hist)
                        activePath.lineTo(hx, hy)
                        activePoints += NormalizedPoint(
                            x = (hx / w).coerceIn(0f, 1f),
                            y = (hy / h).coerceIn(0f, 1f),
                            pressure = hp.coerceIn(0f, 1f)
                        )
                        minX = min(minX, hx); maxX = max(maxX, hx)
                        minY = min(minY, hy); maxY = max(maxY, hy)
                        lastX = hx; lastY = hy
                    }

                    val cx = event.x
                    val cy = event.y
                    activePath.lineTo(cx, cy)
                    activePoints += NormalizedPoint(
                        x = (cx / w).coerceIn(0f, 1f),
                        y = (cy / h).coerceIn(0f, 1f),
                        pressure = event.pressure.coerceIn(0f, 1f)
                    )
                    minX = min(minX, cx); maxX = max(maxX, cx)
                    minY = min(minY, cy); maxY = max(maxY, cy)
                    lastX = cx; lastY = cy

                    invalidateSegment(minX, minY, maxX, maxY, activeDrawingTool)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (isDrawing) {
                    isDrawing = false
                    if (event.actionMasked == MotionEvent.ACTION_UP && activePoints.isNotEmpty()) {
                        val widthRatio = if (activeDrawingTool == StylusTool.HIGHLIGHTER) {
                            HIGHLIGHTER_WIDTH_RATIO
                        } else {
                            PEN_WIDTH_RATIO
                        }
                        strokes += InkStroke(
                            id = System.nanoTime(),
                            tool = activeDrawingTool,
                            widthRatio = widthRatio,
                            points = activePoints.toList()
                        )
                        onStrokesChanged?.invoke(strokes.toList())
                    }
                    activePoints.clear()
                    activePath.reset()
                } else if (isErasing) {
                    isErasing = false
                    if (eraseModified) {
                        onStrokesChanged?.invoke(strokes.toList())
                    }
                    eraseModified = false
                }
                return true
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)

        for (stroke in strokes) {
            drawStroke(canvas, stroke, w, h)
        }

        if (isDrawing && activePoints.isNotEmpty()) {
            val paint = paintForTool(activeDrawingTool, w)
            if (activePoints.size == 1) {
                canvas.drawPoint(activePoints[0].x * w, activePoints[0].y * h, paint)
            } else {
                canvas.drawPath(activePath, paint)
            }
        }
    }

    private fun drawStroke(canvas: Canvas, stroke: InkStroke, w: Float, h: Float) {
        val pts = stroke.points
        if (pts.isEmpty()) return
        val paint = if (stroke.tool == StylusTool.HIGHLIGHTER) highlighterPaint else penPaint
        paint.strokeWidth = (stroke.widthRatio * w).coerceAtLeast(2f)

        if (pts.size == 1) {
            canvas.drawPoint(pts[0].x * w, pts[0].y * h, paint)
            return
        }
        reusablePath.reset()
        reusablePath.moveTo(pts[0].x * w, pts[0].y * h)
        for (i in 1 until pts.size) {
            reusablePath.lineTo(pts[i].x * w, pts[i].y * h)
        }
        canvas.drawPath(reusablePath, paint)
    }

    private fun paintForTool(tool: StylusTool, w: Float): Paint {
        return if (tool == StylusTool.HIGHLIGHTER) {
            highlighterPaint.apply { strokeWidth = (HIGHLIGHTER_WIDTH_RATIO * w).coerceAtLeast(16f) }
        } else {
            penPaint.apply { strokeWidth = (PEN_WIDTH_RATIO * w).coerceAtLeast(2.2f) }
        }
    }

    private fun invalidateSegment(minX: Float, minY: Float, maxX: Float, maxY: Float, tool: StylusTool) {
        val w = width.toFloat().coerceAtLeast(1f)
        val pad = ((if (tool == StylusTool.HIGHLIGHTER) HIGHLIGHTER_WIDTH_RATIO else PEN_WIDTH_RATIO) * w * 0.75f + 6f)
        dirtyRect.set(
            floor(minX - pad).toInt().coerceAtLeast(0),
            floor(minY - pad).toInt().coerceAtLeast(0),
            ceil(maxX + pad).toInt().coerceAtMost(width),
            ceil(maxY + pad).toInt().coerceAtMost(height)
        )
        @Suppress("DEPRECATION")
        invalidate(dirtyRect)
    }

    private fun eraseAt(x: Float, y: Float, w: Float, h: Float) {
        if (strokes.isEmpty()) return
        val normX = (x / w).coerceIn(0f, 1f)
        val normY = (y / h).coerceIn(0f, 1f)
        val eraserRadiusNorm = ERASER_RADIUS_RATIO

        val iterator = strokes.iterator()
        while (iterator.hasNext()) {
            val s = iterator.next()
            if (InkStrokeHitTester.intersects(s, normX, normY, eraserRadiusNorm)) {
                val bounds = computeStrokePixelBounds(s, w, h)
                iterator.remove()
                eraseModified = true
                @Suppress("DEPRECATION")
                invalidate(bounds)
            }
        }
    }

    private fun computeStrokePixelBounds(stroke: InkStroke, w: Float, h: Float): Rect {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = 0f
        var maxY = 0f
        for (pt in stroke.points) {
            val px = pt.x * w
            val py = pt.y * h
            minX = min(minX, px); maxX = max(maxX, px)
            minY = min(minY, py); maxY = max(maxY, py)
        }
        val pad = stroke.widthRatio * w + 10f
        return Rect(
            floor(minX - pad).toInt().coerceAtLeast(0),
            floor(minY - pad).toInt().coerceAtLeast(0),
            ceil(maxX + pad).toInt().coerceAtMost(width),
            ceil(maxY + pad).toInt().coerceAtMost(height)
        )
    }

    private fun checkSideButtonToggle(event: MotionEvent) {
        val primaryDown = (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        if (primaryDown && !primaryButtonWasDown) {
            val nextTool = activeTool.togglePenHighlighter()
            activeTool = nextTool
            onToolToggledBySideButton?.invoke(nextTool)
        }
        primaryButtonWasDown = primaryDown
    }

    private companion object {
        const val PALM_COOLDOWN_MS = 350L
        const val PEN_WIDTH_RATIO = 0.0028f
        const val HIGHLIGHTER_WIDTH_RATIO = 0.022f
        const val ERASER_RADIUS_RATIO = 0.022f
    }
}
