package com.inkreader.app.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.inkreader.app.domain.model.TapZonePreset
import kotlin.math.abs

/**
 * Lightweight native Android [View] Canvas for zero-latency E-Ink page rendering.
 *
 * - Swaps pre-rendered [Bitmap]s directly via [Canvas.drawBitmap] with zero layout reflow and zero animations.
 * - Handles immediate `ACTION_UP` Tap Zones (Left / Right / Center, configurable via [tapZonePreset])
 *   with zero double-tap wait latency.
 * - Strictly ignores `TOOL_TYPE_STYLUS` and `TOOL_TYPE_ERASER` events so [EmrStylusOverlayView] owns them.
 */
class EInkBitmapPageView(context: Context) : View(context) {

    var backgroundColorInt: Int = Color.WHITE
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var pageBitmap: Bitmap? = null
        set(value) {
            if (field !== value) {
                field = value
                invalidate()
            }
        }

    var tapZonePreset: TapZonePreset = TapZonePreset.STANDARD
    var onTapAction: ((TapZoneAction) -> Unit)? = null
    var onLongPressAt: ((x: Float, y: Float) -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longPressTimeoutMs = 460L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dstRect = RectF()

    private var downX = 0f
    private var downY = 0f
    private var trackingFinger = false
    private var longPressTriggered = false

    private val longPressRunnable = Runnable {
        if (trackingFinger) {
            longPressTriggered = true
            trackingFinger = false
            onLongPressAt?.invoke(downX, downY)
        }
    }

    init {
        overScrollMode = OVER_SCROLL_NEVER
        isClickable = true
        isFocusable = false
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(backgroundColorInt)
        val bmp = pageBitmap ?: return
        if (bmp.isRecycled) return
        if (bmp.width == width && bmp.height == height) {
            canvas.drawBitmap(bmp, 0f, 0f, null)
        } else {
            // Fit inside view cleanly without stretching
            val scale = minOf(
                width.toFloat() / bmp.width.coerceAtLeast(1),
                height.toFloat() / bmp.height.coerceAtLeast(1)
            )
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val left = (width - drawW) * 0.5f
            val top = (height - drawH) * 0.5f
            dstRect.set(left, top, left + drawW, top + drawH)
            canvas.drawBitmap(bmp, null, dstRect, bitmapPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val toolType = event.getToolType(event.actionIndex)
        if (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) {
            return false
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                trackingFinger = true
                longPressTriggered = false
                mainHandler.removeCallbacks(longPressRunnable)
                if (onLongPressAt != null) {
                    mainHandler.postDelayed(longPressRunnable, longPressTimeoutMs)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (trackingFinger) {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    if (dx > touchSlop || dy > touchSlop) {
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (trackingFinger && !longPressTriggered) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    val swipeThreshold = width * 0.14f
                    if (abs(dx) > swipeThreshold && abs(dx) > abs(dy) * 1.4f) {
                        onTapAction?.invoke(if (dx < 0f) TapZoneAction.NEXT_PAGE else TapZoneAction.PREV_PAGE)
                    } else if (abs(dx) <= touchSlop * 1.5f && abs(dy) <= touchSlop * 1.5f) {
                        val action = TapZoneResolver.resolve(event.x, event.y, width, height, tapZonePreset)
                        onTapAction?.invoke(action)
                    }
                }
                trackingFinger = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                trackingFinger = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }
}
