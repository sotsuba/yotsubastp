package io.github.sotsuba.yotsubastp.ui.map

import android.animation.ValueAnimator
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.animation.DecelerateInterpolator
import io.github.sotsuba.yotsubastp.viewport.ScreenPoint
import io.github.sotsuba.yotsubastp.viewport.Viewport
import kotlin.math.pow

/**
 * Turns touch events into viewport changes (pan, pinch, double-tap zoom) and single taps.
 * The viewport math lives in [Viewport]; the host owns the viewport, clamps it and redraws.
 */
class MapGestureController(context: Context, private val host: Host) {
    interface Host {
        val viewport: Viewport?
        val minScale: Float
        val maxScale: Float

        /** Host clamps, stores and redraws. */
        fun updateViewport(vp: Viewport)

        fun onTap(point: ScreenPoint)
    }

    private var zoomAnimator: ValueAnimator? = null
    private var lastPinchFocus: ScreenPoint? = null

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                zoomAnimator?.cancel()
                lastPinchFocus = ScreenPoint(detector.focusX, detector.focusY)
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val vp = host.viewport ?: return false
                val previous = lastPinchFocus ?: ScreenPoint(detector.focusX, detector.focusY)
                val current = ScreenPoint(detector.focusX, detector.focusY)
                // anchor from the previous focus, offset from the current focus: zoom and two-finger pan in one step
                host.updateViewport(vp.zoomAround(previous, detector.scaleFactor, host.minScale, host.maxScale, current))
                lastPinchFocus = current
                return true
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (scaleDetector.isInProgress) return false // the pinch already pans via its focus
                val vp = host.viewport ?: return false
                host.updateViewport(vp.panBy(-distanceX, -distanceY))
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                host.onTap(ScreenPoint(e.x, e.y))
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                zoomBy(ScreenPoint(e.x, e.y), DOUBLE_TAP_FACTOR)
                return true
            }
        },
    )

    fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) cancelAnimation()
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        return true
    }

    fun cancelAnimation() {
        zoomAnimator?.cancel()
    }

    /** Animates from the current viewport to [target]; any touch on the map cancels it (see [onTouchEvent]). */
    fun animateTo(target: Viewport) {
        val start = host.viewport ?: return
        cancelAnimation()
        zoomAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = RESET_ANIM_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { host.updateViewport(start.lerp(target, it.animatedValue as Float)) }
            start()
        }
    }

    /** Animated zoom by [factor] keeping the world point under [focus] fixed (double-tap and the zoom buttons). */
    fun zoomBy(focus: ScreenPoint, factor: Float) {
        val start = host.viewport ?: return
        val min = host.minScale
        val max = host.maxScale
        val target = (start.scale * factor).coerceIn(min, maxOf(min, max))
        val total = target / start.scale
        if (total == 1f) return
        cancelAnimation()
        zoomAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ZOOM_ANIM_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = total.pow(it.animatedValue as Float) // geometric: constant perceived zoom speed
                host.updateViewport(start.zoomAround(focus, f, min, max))
            }
            start()
        }
    }

    private companion object {
        const val DOUBLE_TAP_FACTOR = 2f
        const val ZOOM_ANIM_MS = 250L
        const val RESET_ANIM_MS = 300L
    }
}
