package io.github.sotsuba.yotsubastp.ui.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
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
 * [bindLayout] rebuilds caches (call when the layout changes); [bindState] rebuilds per-state paths (every render).
 * [draw] allocates nothing: paints are read once from resources, shapes are cached [Path]s / [RectF]s.
 *
 * Seat states differ by shape as well as color: available = plain fill, selected = white outline + check,
 * booked = cross, locked = dashed outline + lock. Seats that miss the filter are covered by one dim overlay path.
 */
class MapRenderer(private val context: Context) {
    private val density = context.resources.displayMetrics.density

    private fun color(res: Int) = ContextCompat.getColor(context, res)

    private val backgroundColor = color(R.color.map_background)

    private fun fillPaint(colorRes: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = color(colorRes)
    }

    private fun strokePaint(colorRes: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = color(colorRes)
    }

    private fun textPaint(colorRes: Int, bold: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(colorRes)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = bold
    }

    private val fieldPaint = fillPaint(R.color.map_field)
    private val aislePaint = fillPaint(R.color.map_aisle)
    private val standardPaint = fillPaint(R.color.map_zone_standard)
    private val vipPaint = fillPaint(R.color.map_zone_vip)
    private val standingPaint = fillPaint(R.color.map_zone_standing)
    private val zoneOutlinePaint = strokePaint(R.color.map_zone_outline)

    private val availablePaint = fillPaint(R.color.map_seat_available)
    private val selectedPaint = fillPaint(R.color.map_seat_selected)
    private val bookedPaint = fillPaint(R.color.map_seat_booked)
    private val lockedPaint = fillPaint(R.color.map_seat_locked)
    private val selectedOutlinePaint = strokePaint(R.color.map_seat_selected_outline)
    private val lockedOutlinePaint = strokePaint(R.color.map_seat_locked_mark).apply { strokeCap = Paint.Cap.BUTT }
    private val checkPaint = strokePaint(R.color.map_seat_selected_mark)
    private val crossPaint = strokePaint(R.color.map_seat_booked_mark)
    private val lockShacklePaint = strokePaint(R.color.map_seat_locked_mark)
    private val lockBodyPaint = fillPaint(R.color.map_seat_locked_mark)
    private val dimPaint = fillPaint(R.color.map_dim_overlay).apply { style = Paint.Style.FILL_AND_STROKE }
    private val highlightPaint = strokePaint(R.color.map_highlight)

    private val zoneLabelPaint = textPaint(R.color.map_label, bold = true)
    private val seatLabelPaint = textPaint(R.color.map_seat_label, bold = false) // unmarked seats: centered
    private val markedLabelPaint = textPaint(R.color.map_seat_label, bold = true) // marked seats: top part, color per seat
    private val labelColor = color(R.color.map_seat_label)
    private val labelOnSelectedColor = color(R.color.map_seat_label_on_selected)

    private class ZoneDraw(
        val rect: RectF,
        val paint: Paint,
        val label: String,
        val labelX: Float,
        val labelBaseline: Float,
        val labelSize: Float,
        val rotated: Boolean,
    )

    /** One set of state marks at one size/position. Two sets exist: centered (no labels) and compact (under a label). */
    private class Marks {
        val check = Path()
        val cross = Path()
        val lockShackle = Path()
        val lockBody = Path()
        var size = 0f // mark box edge in world units; stroke width derives from it

        fun rewind() {
            check.rewind()
            cross.rewind()
            lockShackle.rewind()
            lockBody.rewind()
        }
    }

    // Per-layout caches.
    private var fieldRect = RectF()
    private var aisleRects: Array<RectF> = emptyArray()
    private var zoneDraws: Array<ZoneDraw> = emptyArray()
    private var seatRects: Array<RectF> = emptyArray()
    private var seatLabels: Array<String> = emptyArray() // aligned with seatRects
    private var seatCorner = 0f // world units
    private var seatLabelBaselineOffset = 0f // from seat center y to text baseline (unmarked seats)
    private var markedLabelBaselineOffset = 0f // from the label line center to baseline (marked seats)

    /** Seat edge in world units (layout-independent LOD and zoom limits use it). 0 when the layout has no seats. */
    var seatWorldSize = 0f
        private set

    // Per-state, aligned with seatRects; rebuilt in bindState, never in draw.
    private var seatKind = IntArray(0)
    private var layout: StadiumLayout? = null
    private var seatIndex: Map<SeatId, Int> = emptyMap()
    private var highlightIdx = -1
    private var highlightAlpha = 0 // 0-255
    private val selectedOutlines = Path()
    private val lockedOutlines = Path()
    private val dimmed = Path()
    private val centeredMarks = Marks()
    private val compactMarks = Marks()
    private val scratch = RectF() // path building only

    fun bindLayout(layout: StadiumLayout) {
        this.layout = layout
        fieldRect = layout.field.toRectF()
        aisleRects = layout.aisles.map { it.toRectF() }.toTypedArray()
        seatRects = layout.seats.map { it.bounds.toRectF() }.toTypedArray()
        seatIndex = layout.seats.withIndex().associate { (i, s) -> s.id to i }
        seatKind = IntArray(seatRects.size)
        highlightIdx = -1
        buildSeatLabels(layout)
        seatCorner = seatWorldSize * CORNER
        centeredMarks.size = seatWorldSize * MARK_SIZE
        compactMarks.size = seatWorldSize * COMPACT_MARK_SIZE
        // Dash lengths in world units: the pattern scales with the seat, so it reads the same at every zoom.
        lockedOutlinePaint.pathEffect = DashPathEffect(floatArrayOf(seatWorldSize * DASH, seatWorldSize * DASH_GAP), 0f)
        zoneDraws = buildZoneDraws(layout).toTypedArray()
    }

    fun bindState(state: UiState) {
        val seats = layout?.seats ?: return
        selectedOutlines.rewind()
        lockedOutlines.rewind()
        dimmed.rewind()
        centeredMarks.rewind()
        compactMarks.rewind()
        for (i in seats.indices) {
            val seat = seats[i]
            val status = state.statusOf(seat.id)
            val selected = seat.id in state.selectedIds
            val kind = when {
                selected -> KIND_SELECTED
                status == SeatStatus.BOOKED -> KIND_BOOKED
                status == SeatStatus.LOCKED -> KIND_LOCKED
                else -> KIND_AVAILABLE
            }
            seatKind[i] = kind
            val r = seatRects[i]
            when (kind) {
                KIND_SELECTED -> selectedOutlines.addRoundRect(r, seatCorner, seatCorner, Path.Direction.CW)
                KIND_LOCKED -> lockedOutlines.addRoundRect(r, seatCorner, seatCorner, Path.Direction.CW)
            }
            if (kind != KIND_AVAILABLE) {
                addMarks(centeredMarks, kind, r.centerX(), r.centerY())
                addMarks(compactMarks, kind, r.centerX(), r.top + r.height() * COMPACT_MARK_Y)
            }
            if (!selected && !state.filter.matches(seat, status)) {
                dimmed.addRoundRect(r, seatCorner, seatCorner, Path.Direction.CW)
            }
        }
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
        val px = density / vp.scale // one dp in world units at this zoom
        val seatDp = seatWorldSize * vp.scale / density
        val labels = seatDp >= LABEL_MIN_SEAT_DP // level of detail
        drawAreas(canvas, px)
        drawZoneLabels(canvas) // under the seats, like the prototype: seats stay readable
        drawSeats(canvas, px)
        if (seatDp >= MARK_MIN_SEAT_DP) drawMarks(canvas, if (labels) compactMarks else centeredMarks)
        if (labels) drawSeatLabels(canvas)
        dimPaint.strokeWidth = OUTLINE_DP * px // also covers outline strokes that spill past the seat edge
        canvas.drawPath(dimmed, dimPaint)
        drawHighlight(canvas, px)
        canvas.restore()
    }

    private fun drawAreas(canvas: Canvas, px: Float) {
        canvas.drawRect(fieldRect, fieldPaint)
        for (r in aisleRects) canvas.drawRect(r, aislePaint)
        zoneOutlinePaint.strokeWidth = ZONE_OUTLINE_DP * px
        for (z in zoneDraws) {
            canvas.drawRect(z.rect, z.paint)
            canvas.drawRect(z.rect, zoneOutlinePaint)
        }
    }

    private fun drawSeats(canvas: Canvas, px: Float) {
        for (i in seatRects.indices) {
            val paint = when (seatKind[i]) {
                KIND_SELECTED -> selectedPaint
                KIND_BOOKED -> bookedPaint
                KIND_LOCKED -> lockedPaint
                else -> availablePaint
            }
            canvas.drawRoundRect(seatRects[i], seatCorner, seatCorner, paint)
        }
        selectedOutlinePaint.strokeWidth = OUTLINE_DP * px
        canvas.drawPath(selectedOutlines, selectedOutlinePaint)
        lockedOutlinePaint.strokeWidth = LOCKED_OUTLINE_DP * px
        canvas.drawPath(lockedOutlines, lockedOutlinePaint)
    }

    private fun drawMarks(canvas: Canvas, marks: Marks) {
        val stroke = marks.size * MARK_STROKE
        checkPaint.strokeWidth = stroke
        crossPaint.strokeWidth = stroke
        lockShacklePaint.strokeWidth = stroke * LOCK_STROKE
        canvas.drawPath(marks.check, checkPaint)
        canvas.drawPath(marks.cross, crossPaint)
        canvas.drawPath(marks.lockShackle, lockShacklePaint)
        canvas.drawPath(marks.lockBody, lockBodyPaint)
    }

    private fun drawSeatLabels(canvas: Canvas) {
        for (i in seatRects.indices) {
            val r = seatRects[i]
            val kind = seatKind[i]
            if (kind == KIND_AVAILABLE) {
                canvas.drawText(seatLabels[i], r.centerX(), r.centerY() + seatLabelBaselineOffset, seatLabelPaint)
            } else {
                markedLabelPaint.color = if (kind == KIND_SELECTED) labelOnSelectedColor else labelColor
                val lineCenter = r.top + r.height() * MARKED_LABEL_Y
                canvas.drawText(seatLabels[i], r.centerX(), lineCenter + markedLabelBaselineOffset, markedLabelPaint)
            }
        }
    }

    private fun drawHighlight(canvas: Canvas, px: Float) {
        if (highlightIdx < 0 || highlightAlpha == 0) return
        val r = seatRects[highlightIdx]
        highlightPaint.alpha = highlightAlpha
        highlightPaint.strokeWidth = HIGHLIGHT_STROKE_DP * px
        canvas.drawCircle(r.centerX(), r.centerY(), r.width() * HIGHLIGHT_RADIUS, highlightPaint)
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

    /** Appends the mark for [kind] centered at ([cx], [cy]) to [m], sized by [Marks.size]. Called from bindState only. */
    private fun addMarks(m: Marks, kind: Int, cx: Float, cy: Float) {
        val s = m.size
        when (kind) {
            KIND_SELECTED -> m.check.apply {
                moveTo(cx - 0.32f * s, cy + 0.02f * s)
                lineTo(cx - 0.08f * s, cy + 0.26f * s)
                lineTo(cx + 0.34f * s, cy - 0.24f * s)
            }
            KIND_BOOKED -> m.cross.apply {
                moveTo(cx - 0.28f * s, cy - 0.28f * s)
                lineTo(cx + 0.28f * s, cy + 0.28f * s)
                moveTo(cx + 0.28f * s, cy - 0.28f * s)
                lineTo(cx - 0.28f * s, cy + 0.28f * s)
            }
            KIND_LOCKED -> {
                val half = 0.18f * s // shackle half-width = arc radius
                val arcCy = cy - 0.12f * s
                m.lockShackle.moveTo(cx - half, cy)
                scratch.set(cx - half, arcCy - half, cx + half, arcCy + half)
                m.lockShackle.arcTo(scratch, 180f, 180f, false) // line up the left side, then the arc
                m.lockShackle.lineTo(cx + half, cy)
                m.lockBody.addRect(cx - 0.3f * s, cy - 0.02f * s, cx + 0.3f * s, cy + 0.34f * s, Path.Direction.CW)
            }
        }
    }

    private fun buildSeatLabels(layout: StadiumLayout) {
        seatLabels = layout.seats.map { it.label }.toTypedArray()
        seatWorldSize = seatRects.firstOrNull()?.width() ?: 0f
        val widest = seatLabels.maxByOrNull { it.length }
        if (widest == null || seatWorldSize <= 0f) return
        seatLabelPaint.textSize = REF_TEXT_SIZE
        val atRef = seatLabelPaint.measureText(widest)
        val size = minOf(seatWorldSize * 0.9f / atRef * REF_TEXT_SIZE, seatWorldSize * 0.5f)
        seatLabelPaint.textSize = size
        seatLabelBaselineOffset = -(seatLabelPaint.ascent() + seatLabelPaint.descent()) / 2f
        markedLabelPaint.textSize = minOf(size, seatWorldSize * MARKED_LABEL_SIZE)
        markedLabelBaselineOffset = -(markedLabelPaint.ascent() + markedLabelPaint.descent()) / 2f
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
        const val KIND_AVAILABLE = 0
        const val KIND_SELECTED = 1
        const val KIND_BOOKED = 2
        const val KIND_LOCKED = 3

        const val CORNER = 0.2f // × seat edge
        const val MARK_SIZE = 0.62f // × seat edge, centered marks
        const val COMPACT_MARK_SIZE = 0.4f // × seat edge, marks under a label
        const val COMPACT_MARK_Y = 0.7f // compact mark center, from seat top (× height)
        const val MARKED_LABEL_Y = 0.3f // label line center on marked seats, from seat top (× height)
        const val MARKED_LABEL_SIZE = 0.3f // max text size on marked seats (× seat edge)
        const val MARK_STROKE = 0.16f // × mark size
        const val LOCK_STROKE = 0.8f // shackle stroke × mark stroke
        const val DASH = 0.16f // × seat edge
        const val DASH_GAP = 0.11f // × seat edge

        const val ZONE_OUTLINE_DP = 1f
        const val OUTLINE_DP = 2f
        const val LOCKED_OUTLINE_DP = 1.5f
        const val HIGHLIGHT_STROKE_DP = 3f
        const val HIGHLIGHT_RADIUS = 1.1f // × seat width
        const val REF_TEXT_SIZE = 100f
        const val MARK_MIN_SEAT_DP = 10f
        const val LABEL_MIN_SEAT_DP = 28f
    }
}
