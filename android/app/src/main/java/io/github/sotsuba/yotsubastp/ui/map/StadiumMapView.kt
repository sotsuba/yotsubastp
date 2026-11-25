package io.github.sotsuba.yotsubastp.ui.map

import android.content.Context
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import io.github.sotsuba.yotsubastp.layout.HitTester
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import io.github.sotsuba.yotsubastp.ui.UiState
import io.github.sotsuba.yotsubastp.viewport.ScreenPoint
import io.github.sotsuba.yotsubastp.viewport.ScreenRect
import io.github.sotsuba.yotsubastp.viewport.Viewport

/**
 * The one map Canvas. Owns the viewport (fit, limits, clamp) and wires [MapRenderer] (drawing) to
 * [MapGestureController] (touch). Makes no selection decisions: taps go out through [onSeatTap].
 */
class StadiumMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val renderer = MapRenderer(context)

    private var layoutId: String? = null
    private var worldBounds: WorldRect? = null
    private var hitTester: HitTester? = null
    private var seatBounds: Map<SeatId, WorldRect> = emptyMap()
    private var highlightAnimator: ValueAnimator? = null
    private var currentViewport: Viewport? = null
    private var currentMinScale = 1f // fit
    private var currentMaxScale = 1f // seat ≈ MAX_SEAT_DP on screen

    /** Height (px) of the overlay covering the top of the map; fit and pan limits use the area below it. */
    var topInsetPx = 0f
        set(value) {
            if (field == value) return
            field = value
            fit()
            invalidate()
        }

    /** Height (px) of the overlay covering the bottom of the map (collapsed sheet); fit and pan limits stop above it. */
    var bottomInsetPx = 0f
        set(value) {
            if (field == value) return
            field = value
            fit()
            invalidate()
        }

    /** Called with the seat under a confirmed single tap. */
    var onSeatTap: ((SeatId) -> Unit)? = null

    private val gestures = MapGestureController(
        context,
        object : MapGestureController.Host {
            override val viewport get() = currentViewport
            override val minScale get() = currentMinScale
            override val maxScale get() = currentMaxScale

            override fun updateViewport(vp: Viewport) {
                val bounds = worldBounds ?: return
                currentViewport = vp.clamp(width.toFloat(), height.toFloat(), bounds, topInsetPx, bottomInsetPx)
                invalidate()
            }

            override fun onTap(point: ScreenPoint) = tapAt(point)
        },
    )

    fun render(state: UiState) {
        val layout = state.layout
        if (layout.id != layoutId) {
            layoutId = layout.id
            worldBounds = layout.worldBounds
            renderer.bindLayout(layout)
            hitTester = HitTester(layout)
            seatBounds = layout.seats.associate { it.id to it.bounds }
            clearHighlight()
            fit()
        }
        renderer.bindState(state)
        invalidate()
    }

    private fun tapAt(point: ScreenPoint) {
        val vp = currentViewport ?: return
        val tolerance = TAP_TOLERANCE_DP * density / vp.scale // dp on screen → world units
        val id = hitTester?.seatAt(vp.screenToWorld(point), tolerance) ?: return
        onSeatTap?.invoke(id)
    }

    /** Animates back to the fitted viewport (~300 ms). Selection and filter are untouched. */
    fun resetViewport() {
        fittedViewport()?.let { gestures.animateTo(it) }
    }

    /**
     * Animates the seat to the center of the area not covered by overlays (zooming in if the seat is small)
     * and rings it for [HIGHLIGHT_MS]. Selection and filter are untouched. Unknown ids are ignored.
     */
    fun locate(id: SeatId) {
        val bounds = worldBounds ?: return
        val seat = seatBounds[id] ?: return
        val vp = currentViewport ?: return
        val seatSize = renderer.seatWorldSize
        val scale = if (seatSize > 0f) maxOf(vp.scale, minOf(LOCATE_SEAT_DP * density / seatSize, currentMaxScale)) else vp.scale
        val visible = ScreenRect(0f, topInsetPx, width.toFloat(), height - bottomInsetPx)
        val center = WorldPoint((seat.left + seat.right) / 2f, (seat.top + seat.bottom) / 2f)
        val target = vp.centerOn(center, visible, scale).clamp(width.toFloat(), height.toFloat(), bounds, topInsetPx, bottomInsetPx)
        gestures.animateTo(target)
        startHighlight(id)
    }

    private fun startHighlight(id: SeatId) {
        highlightAnimator?.cancel()
        renderer.setHighlight(id, 1f)
        highlightAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = HIGHLIGHT_MS
            addUpdateListener {
                renderer.setHighlight(id, it.animatedValue as Float)
                invalidate()
            }
            start()
        }
    }

    private fun clearHighlight() {
        highlightAnimator?.cancel()
        highlightAnimator = null
        renderer.setHighlight(null, 0f)
    }

    private fun fittedViewport(): Viewport? {
        val bounds = worldBounds ?: return null
        val padding = PADDING_DP * density
        if (width <= 2 * padding || height - topInsetPx - bottomInsetPx <= 2 * padding) return null
        return Viewport.fit(width.toFloat(), height.toFloat(), bounds, padding, topInsetPx, bottomInsetPx)
    }

    private fun fit() {
        gestures.cancelAnimation()
        val fit = fittedViewport()
        if (fit != null) {
            val seat = renderer.seatWorldSize
            currentMinScale = fit.scale
            currentMaxScale = if (seat > 0f) MAX_SEAT_DP * density / seat else fit.scale
            currentViewport = fit
        } else {
            currentViewport = null
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    override fun onTouchEvent(event: MotionEvent) = gestures.onTouchEvent(event)

    override fun onDetachedFromWindow() {
        gestures.cancelAnimation()
        clearHighlight()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) = renderer.draw(canvas, currentViewport)

    private companion object {
        const val PADDING_DP = 16f
        const val MAX_SEAT_DP = 96f
        const val LOCATE_SEAT_DP = 48f // seat size on screen after locate, if not already larger
        const val HIGHLIGHT_MS = 1500L
        const val TAP_TOLERANCE_DP = 12f
    }
}
