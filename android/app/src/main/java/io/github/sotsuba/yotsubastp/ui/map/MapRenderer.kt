package io.github.sotsuba.yotsubastp.ui.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.content.ContextCompat
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.WorldRect
import io.github.sotsuba.yotsubastp.model.ZoneCategory
import io.github.sotsuba.yotsubastp.ui.UiState
import io.github.sotsuba.yotsubastp.viewport.Viewport

/**
 * Draws only: paints, per-layout caches and the draw pass. Makes no decisions about selection or viewport.
 * [bindLayout] rebuilds caches (call when the layout changes); [bindState] refreshes seat states (every render).
 */
class MapRenderer(private val context: Context) {
    private val density = context.resources.displayMetrics.density
    private val backgroundColor = ContextCompat.getColor(context, R.color.map_background)

    private fun fillPaint(colorRes: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, colorRes)
    }

    private fun strokePaint(colorRes: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ContextCompat.getColor(context, colorRes)
    }

    private fun textPaint(bold: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.map_label)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = bold
    }

    private val fieldPaint = fillPaint(R.color.map_field)
    private val aislePaint = fillPaint(R.color.map_aisle)
    private val standardPaint = fillPaint(R.color.map_zone_standard)
    private val vipPaint = fillPaint(R.color.map_zone_vip)
    private val standingPaint = fillPaint(R.color.map_zone_standing)
    private val seatPaint = strokePaint(R.color.map_seat_outline)
    private val bookedPaint = fillPaint(R.color.map_seat_booked)
    private val selectedPaint = fillPaint(R.color.map_seat_selected)
    private val lockedPaint = strokePaint(R.color.map_seat_locked)
    private val dimSeatPaint = strokePaint(R.color.map_seat_outline).apply { alpha = DIM_ALPHA }
    private val dimBookedPaint = fillPaint(R.color.map_seat_booked).apply { alpha = DIM_ALPHA }
    private val dimLockedPaint = strokePaint(R.color.map_seat_locked).apply { alpha = DIM_ALPHA }
    private val dimSeatLabelPaint = textPaint(bold = false).apply { alpha = DIM_ALPHA }
    private val highlightPaint = strokePaint(R.color.map_highlight)
    private val zoneLabelPaint = textPaint(bold = true)
    private val seatLabelPaint = textPaint(bold = false)

    private class ZoneDraw(
        val rect: RectF,
        val paint: Paint,
        val label: String,
        val labelX: Float,
        val labelBaseline: Float,
        val labelSize: Float,
        val rotated: Boolean,
    )

    // Per-layout caches.
    private var fieldRect = RectF()
    private var aisleRects: List<RectF> = emptyList()
    private var zoneDraws: List<ZoneDraw> = emptyList()
    private var seatRects: List<RectF> = emptyList()
    private var seatLabels: List<String> = emptyList() // aligned with seatRects
    private var seatLabelBaselineOffset = 0f // from seat center y to text baseline

    /** Seat edge in world units (layout-independent LOD and zoom limits use it). 0 when the layout has no seats. */
    var seatWorldSize = 0f
        private set

    // Per-state, aligned with seatRects.
    private var seatStatuses: List<SeatStatus> = emptyList()
    private var seatSelected: List<Boolean> = emptyList()
    private var seatDimmed: List<Boolean> = emptyList() // filter miss and not selected
    private var layout: StadiumLayout? = null
    private var seatIndex: Map<SeatId, Int> = emptyMap()
    private var highlightIdx = -1
    private var highlightAlpha = 0 // 0-255
    private val lockedCrosses = Path() // locked, non-dimmed seats, rebuilt only when state is bound
    private val dimLockedCrosses = Path() // locked, dimmed seats

    fun bindLayout(layout: StadiumLayout) {
        this.layout = layout
        fieldRect = layout.field.toRectF()
        aisleRects = layout.aisles.map { it.toRectF() }
        seatRects = layout.seats.map { it.bounds.toRectF() }
        seatIndex = layout.seats.withIndex().associate { (i, s) -> s.id to i }
        highlightIdx = -1
        buildSeatLabels(layout)
        zoneDraws = buildZoneDraws(layout)
    }

    fun bindState(state: UiState) {
        val seats = layout?.seats ?: return
        seatStatuses = seats.map { state.statuses[it.id] ?: SeatStatus.AVAILABLE }
        seatSelected = seats.map { it.id in state.selectedIds }
        seatDimmed = seats.mapIndexed { i, seat -> !seatSelected[i] && !state.filter.matches(seat) }
        buildLockedCrosses()
    }

    /** Ring around [id] with [alpha] 0..1 (transient locate feedback); null or 0 hides it. Allocation-free. */
    fun setHighlight(id: SeatId?, alpha: Float) {
        highlightIdx = if (id == null) -1 else seatIndex[id] ?: -1
        highlightAlpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
    }

    fun draw(canvas: Canvas, vp: Viewport?) {
        canvas.drawColor(backgroundColor)
        if (vp == null) return
        canvas.save()
        canvas.translate(vp.offsetX, vp.offsetY)
        canvas.scale(vp.scale, vp.scale)
        drawAreas(canvas)
        drawSeats(canvas, vp)
        drawHighlight(canvas, vp)
        if (seatWorldSize * vp.scale >= LABEL_MIN_SEAT_DP * density) drawSeatLabels(canvas) // level of detail
        drawZoneLabels(canvas)
        canvas.restore()
    }

    private fun drawAreas(canvas: Canvas) {
        canvas.drawRect(fieldRect, fieldPaint)
        for (r in aisleRects) canvas.drawRect(r, aislePaint)
        for (z in zoneDraws) canvas.drawRect(z.rect, z.paint)
    }

    private fun drawSeats(canvas: Canvas, vp: Viewport) {
        seatPaint.strokeWidth = SEAT_STROKE_DP * density / vp.scale // constant on-screen width
        lockedPaint.strokeWidth = seatPaint.strokeWidth
        dimSeatPaint.strokeWidth = seatPaint.strokeWidth
        dimLockedPaint.strokeWidth = seatPaint.strokeWidth
        seatRects.forEachIndexed { i, r ->
            val dim = seatDimmed[i]
            if (seatStatuses[i] == SeatStatus.BOOKED) {
                canvas.drawRect(r, if (dim) dimBookedPaint else bookedPaint)
            } else {
                if (seatSelected[i]) canvas.drawRect(r, selectedPaint) // selected = fill + outline
                canvas.drawRect(r, if (dim) dimSeatPaint else seatPaint) // available and locked keep the outline
            }
        }
        canvas.drawPath(lockedCrosses, lockedPaint)
        canvas.drawPath(dimLockedCrosses, dimLockedPaint)
    }

    private fun drawHighlight(canvas: Canvas, vp: Viewport) {
        if (highlightIdx < 0 || highlightAlpha == 0) return
        val r = seatRects[highlightIdx]
        highlightPaint.alpha = highlightAlpha
        highlightPaint.strokeWidth = HIGHLIGHT_STROKE_DP * density / vp.scale
        canvas.drawCircle(r.centerX(), r.centerY(), r.width() * HIGHLIGHT_RADIUS, highlightPaint)
    }

    private fun drawSeatLabels(canvas: Canvas) {
        seatRects.forEachIndexed { i, r ->
            val paint = if (seatDimmed[i]) dimSeatLabelPaint else seatLabelPaint
            canvas.drawText(seatLabels[i], r.centerX(), r.centerY() + seatLabelBaselineOffset, paint)
        }
    }

    private fun drawZoneLabels(canvas: Canvas) {
        for (z in zoneDraws) {
            zoneLabelPaint.textSize = z.labelSize
            if (z.rotated) {
                canvas.save()
                canvas.rotate(-90f, z.labelX, (z.rect.top + z.rect.bottom) / 2f)
                canvas.drawText(z.label, z.labelX, z.labelBaseline, zoneLabelPaint)
                canvas.restore()
            } else {
                canvas.drawText(z.label, z.labelX, z.labelBaseline, zoneLabelPaint)
            }
        }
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
        dimSeatLabelPaint.textSize = size
        seatLabelBaselineOffset = -(seatLabelPaint.ascent() + seatLabelPaint.descent()) / 2f
    }

    private fun buildLockedCrosses() {
        lockedCrosses.rewind()
        dimLockedCrosses.rewind()
        seatRects.forEachIndexed { i, r ->
            if (seatStatuses[i] != SeatStatus.LOCKED) return@forEachIndexed
            val path = if (seatDimmed[i]) dimLockedCrosses else lockedCrosses
            val inset = r.width() * CROSS_INSET
            path.moveTo(r.left + inset, r.top + inset)
            path.lineTo(r.right - inset, r.bottom - inset)
            path.moveTo(r.right - inset, r.top + inset)
            path.lineTo(r.left + inset, r.bottom - inset)
        }
    }

    private fun buildZoneDraws(layout: StadiumLayout): List<ZoneDraw> =
        layout.zones.mapNotNull { zone ->
            val area = layout.zoneAreas[zone.id] ?: return@mapNotNull null
            val rotated = area.height > area.width * 1.5f
            val longSide = if (rotated) area.height else area.width
            val shortSide = if (rotated) area.width else area.height
            zoneLabelPaint.textSize = REF_TEXT_SIZE
            val widthAtRef = zoneLabelPaint.measureText(zone.name)
            val size = minOf(longSide * 0.8f / widthAtRef * REF_TEXT_SIZE, shortSide * 0.45f)
            zoneLabelPaint.textSize = size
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
                labelBaseline = cy - (zoneLabelPaint.ascent() + zoneLabelPaint.descent()) / 2f,
                labelSize = size,
                rotated = rotated,
            )
        }

    private fun WorldRect.toRectF() = RectF(left, top, right, bottom)

    private companion object {
        const val SEAT_STROKE_DP = 1f
        const val CROSS_INSET = 0.2f
        const val HIGHLIGHT_STROKE_DP = 3f
        const val HIGHLIGHT_RADIUS = 1.1f // × seat width
        const val DIM_ALPHA = 64 // 0-255
        const val REF_TEXT_SIZE = 100f
        const val LABEL_MIN_SEAT_DP = 28f
    }
}
