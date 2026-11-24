package io.github.sotsuba.yotsubastp.ui.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import kotlin.math.pow
import androidx.core.content.ContextCompat
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.geometry.HitTester
import io.github.sotsuba.yotsubastp.geometry.SeatId
import io.github.sotsuba.yotsubastp.geometry.StadiumLayout
import io.github.sotsuba.yotsubastp.geometry.WorldRect
import io.github.sotsuba.yotsubastp.geometry.ZoneCategory
import io.github.sotsuba.yotsubastp.inventory.SeatStatus
import io.github.sotsuba.yotsubastp.ui.UiState
import io.github.sotsuba.yotsubastp.viewport.ScreenPoint
import io.github.sotsuba.yotsubastp.viewport.Viewport

/** Draws a [StadiumLayout] */
class StadiumMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val backgroundColor = ContextCompat.getColor(context, R.color.map_background)
    private val density = resources.displayMetrics.density

    private fun fillPaint(colorRes: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, colorRes)
    }

    private val fieldPaint = fillPaint(R.color.map_field)
    private val aislePaint = fillPaint(R.color.map_aisle)
    private val standardPaint = fillPaint(R.color.map_zone_standard)
    private val vipPaint = fillPaint(R.color.map_zone_vip)
    private val standingPaint = fillPaint(R.color.map_zone_standing)
    private val seatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ContextCompat.getColor(context, R.color.map_seat_outline)
    }
    private val bookedPaint = fillPaint(R.color.map_seat_booked)
    private val selectedPaint = fillPaint(R.color.map_seat_selected)
    private val lockedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ContextCompat.getColor(context, R.color.map_seat_locked)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.map_label)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val seatLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.map_label)
        textAlign = Paint.Align.CENTER
    }

    private class ZoneDraw(
        val rect: RectF,
        val paint: Paint,
        val label: String,
        val labelX: Float,
        val labelBaseline: Float,
        val labelSize: Float,
        val rotated: Boolean,
    )

    // Per-layout caches, rebuilt only when layout.id changes.
    private var layoutId: String? = null
    private var worldBounds: WorldRect? = null
    private var fieldRect = RectF()
    private var aisleRects: List<RectF> = emptyList()
    private var zoneDraws: List<ZoneDraw> = emptyList()
    private var seatRects: List<RectF> = emptyList()
    private var seatLabels: List<String> = emptyList() // aligned with seatRects, built once per layout
    private var seatLabelBaselineOffset = 0f // from seat center y to text baseline
    private var seatWorldSize = 0f

    // Aligned with seatRects (same index as layout.seats); rebuilt on every render.
    private var seatStatuses: List<SeatStatus> = emptyList()
    private var seatSelected: List<Boolean> = emptyList()
    private var hitTester: HitTester? = null

    /** Called with the seat under a confirmed single tap; the view makes no selection decisions. */
    var onSeatTap: ((SeatId) -> Unit)? = null
    private val lockedCrosses = Path() // all locked seats, rebuilt only when statuses are set

    private var viewport: Viewport? = null

    fun render(state: UiState) {
        val layout = state.layout
        val statuses = state.statuses
        if (layout.id != layoutId) {
            layoutId = layout.id
            worldBounds = layout.worldBounds
            fieldRect = layout.field.toRectF()
            aisleRects = layout.aisles.map { it.toRectF() }
            seatRects = layout.seats.map { it.bounds.toRectF() }
            buildSeatLabels(layout)
            hitTester = HitTester(layout)
            zoneDraws = buildZoneDraws(layout)
            fit()
        }
        seatStatuses = layout.seats.map { statuses[it.id] ?: SeatStatus.AVAILABLE }
        seatSelected = layout.seats.map { it.id in state.selectedIds }
        buildLockedCrosses()
        invalidate()
    }

    private fun buildSeatLabels(layout: StadiumLayout) {
        seatLabels = layout.seats.map { it.label }
        seatWorldSize = seatRects.firstOrNull()?.width() ?: 0f
        val widest = seatLabels.maxByOrNull { it.length }
        if (widest == null || seatWorldSize <= 0f) return
        seatLabelPaint.textSize = REF_TEXT_SIZE
        val atRef = seatLabelPaint.measureText(widest)
        val size = minOf(seatWorldSize * 0.9f / atRef * REF_TEXT_SIZE, seatWorldSize * 0.5f)
        seatLabelPaint.textSize = size
        seatLabelBaselineOffset = -(seatLabelPaint.ascent() + seatLabelPaint.descent()) / 2f
    }

    private fun buildLockedCrosses() {
        lockedCrosses.rewind()
        seatRects.forEachIndexed { i, r ->
            if (seatStatuses[i] != SeatStatus.LOCKED) return@forEachIndexed
            val inset = r.width() * CROSS_INSET
            lockedCrosses.moveTo(r.left + inset, r.top + inset)
            lockedCrosses.lineTo(r.right - inset, r.bottom - inset)
            lockedCrosses.moveTo(r.right - inset, r.top + inset)
            lockedCrosses.lineTo(r.left + inset, r.bottom - inset)
        }
    }

    private fun buildZoneDraws(layout: StadiumLayout): List<ZoneDraw> =
        layout.zones.mapNotNull { zone ->
            val area = layout.zoneAreas[zone.id] ?: return@mapNotNull null
            val rotated = area.height > area.width * 1.5f
            val longSide = if (rotated) area.height else area.width
            val shortSide = if (rotated) area.width else area.height
            labelPaint.textSize = REF_TEXT_SIZE
            val widthAtRef = labelPaint.measureText(zone.name)
            val size = minOf(longSide * 0.8f / widthAtRef * REF_TEXT_SIZE, shortSide * 0.45f)
            labelPaint.textSize = size
            val cy = (area.top + area.bottom) / 2f
            ZoneDraw(
                rect = area.toRectF(),
                paint = when (zone.category) {
                    ZoneCategory.STANDARD -> standardPaint
                    ZoneCategory.VIP -> vipPaint
                    ZoneCategory.STANDING -> standingPaint
                },
                label = zone.name,
                labelX = (area.left + area.right) / 2f,
                labelBaseline = cy - (labelPaint.ascent() + labelPaint.descent()) / 2f,
                labelSize = size,
                rotated = rotated,
            )
        }

    private fun fit() {
        zoomAnimator?.cancel()
        val bounds = worldBounds
        val padding = PADDING_DP * density
        if (bounds != null && width > 2 * padding && height > 2 * padding) {
            val fit = Viewport.fit(width.toFloat(), height.toFloat(), bounds, padding)
            minScale = fit.scale
            maxScale = if (seatWorldSize > 0f) MAX_SEAT_DP * density / seatWorldSize else fit.scale
            viewport = fit
        } else {
            viewport = null
        }
    }

    // --- gestures: pan, pinch, double-tap zoom. Viewport math lives in Viewport; the view only wires events. ---

    private var minScale = 1f // fit
    private var maxScale = 1f // seat ≈ MAX_SEAT_DP on screen
    private var zoomAnimator: ValueAnimator? = null
    private var lastPinchFocus: ScreenPoint? = null

    private fun applyViewport(vp: Viewport) {
        val bounds = worldBounds ?: return
        viewport = vp.clamp(width.toFloat(), height.toFloat(), bounds)
        invalidate()
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                zoomAnimator?.cancel()
                lastPinchFocus = ScreenPoint(detector.focusX, detector.focusY)
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val vp = viewport ?: return false
                val previous = lastPinchFocus ?: ScreenPoint(detector.focusX, detector.focusY)
                val current = ScreenPoint(detector.focusX, detector.focusY)
                // anchor from the previous focus, offset from the current focus: zoom and two-finger pan in one step
                applyViewport(vp.zoomAround(previous, detector.scaleFactor, minScale, maxScale, current))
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
                val vp = viewport ?: return false
                applyViewport(vp.panBy(-distanceX, -distanceY))
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                val vp = viewport ?: return false
                val tolerance = TAP_TOLERANCE_DP * density / vp.scale // dp on screen → world units
                val id = hitTester?.seatAt(vp.screenToWorld(ScreenPoint(e.x, e.y)), tolerance) ?: return false
                onSeatTap?.invoke(id)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                animateZoom(ScreenPoint(e.x, e.y), DOUBLE_TAP_FACTOR)
                return true
            }
        },
    )

    private fun animateZoom(focus: ScreenPoint, factor: Float) {
        val start = viewport ?: return
        val target = (start.scale * factor).coerceIn(minScale, maxOf(minScale, maxScale))
        val total = target / start.scale
        if (total == 1f) return
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ZOOM_ANIM_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = total.pow(it.animatedValue as Float) // geometric: constant perceived zoom speed
                applyViewport(start.zoomAround(focus, f, minScale, maxScale))
            }
            start()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) zoomAnimator?.cancel()
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        return true
    }

    override fun onDetachedFromWindow() {
        zoomAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(backgroundColor)
        val vp = viewport ?: return
        canvas.save()
        canvas.translate(vp.offsetX, vp.offsetY)
        canvas.scale(vp.scale, vp.scale)

        canvas.drawRect(fieldRect, fieldPaint)
        for (r in aisleRects) canvas.drawRect(r, aislePaint)
        for (z in zoneDraws) canvas.drawRect(z.rect, z.paint)

        seatPaint.strokeWidth = SEAT_STROKE_DP * density / vp.scale // constant on-screen width
        lockedPaint.strokeWidth = seatPaint.strokeWidth
        seatRects.forEachIndexed { i, r ->
            if (seatStatuses[i] == SeatStatus.BOOKED) canvas.drawRect(r, bookedPaint)
            else {
                if (seatSelected[i]) canvas.drawRect(r, selectedPaint) // selected = fill + outline
                canvas.drawRect(r, seatPaint) // available and locked keep the outline
            }
        }
        canvas.drawPath(lockedCrosses, lockedPaint)

        // level of detail: seat labels only when a seat is large enough on screen (layout-independent)
        if (seatWorldSize * vp.scale >= LABEL_MIN_SEAT_DP * density) {
            seatRects.forEachIndexed { i, r ->
                canvas.drawText(seatLabels[i], r.centerX(), r.centerY() + seatLabelBaselineOffset, seatLabelPaint)
            }
        }

        for (z in zoneDraws) {
            labelPaint.textSize = z.labelSize
            if (z.rotated) {
                canvas.save()
                canvas.rotate(-90f, z.labelX, (z.rect.top + z.rect.bottom) / 2f)
                canvas.drawText(z.label, z.labelX, z.labelBaseline, labelPaint)
                canvas.restore()
            } else {
                canvas.drawText(z.label, z.labelX, z.labelBaseline, labelPaint)
            }
        }
        canvas.restore()
    }

    private fun WorldRect.toRectF() = RectF(left, top, right, bottom)

    private companion object {
        const val PADDING_DP = 16f
        const val SEAT_STROKE_DP = 1f
        const val CROSS_INSET = 0.2f
        const val REF_TEXT_SIZE = 100f
        const val LABEL_MIN_SEAT_DP = 28f
        const val MAX_SEAT_DP = 96f
        const val TAP_TOLERANCE_DP = 12f
        const val DOUBLE_TAP_FACTOR = 2f
        const val ZOOM_ANIM_MS = 250L
    }
}
