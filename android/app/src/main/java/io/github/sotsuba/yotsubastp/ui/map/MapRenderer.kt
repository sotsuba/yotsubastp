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
import io.github.sotsuba.yotsubastp.model.SeatParts
import io.github.sotsuba.yotsubastp.model.SeatShape
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.SectionOutline
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.TicketType
import io.github.sotsuba.yotsubastp.model.WorldRect
import io.github.sotsuba.yotsubastp.ui.UiState
import io.github.sotsuba.yotsubastp.viewport.Viewport
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws only: paints, per-layout caches and the draw pass. Makes no decisions about selection or viewport.
 * [bindLayout] rebuilds caches (call when the layout changes); [bindState] rebuilds per-state paths (every render).
 * [draw] allocates nothing: paints are read once from resources, shapes are cached [Path]s / [RectF]s.
 *
 * Layout: section outlines (rounded rect or arc band) with labels, the stage and gates, then round seats colored by
 * ticket type (VIP star, accessible person, resale dashed ring). State is shown by shape as well as color:
 * selected = white outline + check, booked = gray + cross, locked = dashed outline + lock. Seats that miss the filter
 * are covered by one dim overlay path.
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

    private val sectionFillPaint = fillPaint(R.color.map_section_fill)
    private val sectionStrokePaint = strokePaint(R.color.map_section_stroke)
    private val sectionLabelPaint = textPaint(R.color.map_label, bold = true).apply { textSize = SECTION_LABEL_SIZE }
    private val stagePaint = fillPaint(R.color.map_stage)
    private val stageTextPaint = textPaint(R.color.map_stage_text, bold = true).apply {
        textSize = STAGE_TEXT_SIZE
        letterSpacing = STAGE_LETTER_SPACING
    }
    private val gateFillPaint = fillPaint(R.color.map_gate_fill)
    private val gateStrokePaint = strokePaint(R.color.map_gate_stroke)
    private val gateTextPaint = textPaint(R.color.map_gate_text, bold = true).apply { textSize = GATE_TEXT_SIZE }

    /** Fill per ticket type, indexed by [TicketType.ordinal]. */
    private val typePaints: Array<Paint> = TicketType.entries.map {
        fillPaint(
            when (it) {
                TicketType.STANDARD -> R.color.map_seat_standard
                TicketType.RESALE -> R.color.map_seat_resale
                TicketType.VIP -> R.color.map_seat_vip
                TicketType.ACCESSIBLE -> R.color.map_seat_accessible
            },
        )
    }.toTypedArray()
    private val selectedPaint = fillPaint(R.color.map_seat_selected)
    private val bookedPaint = fillPaint(R.color.map_seat_booked)
    private val lockedPaint = fillPaint(R.color.map_seat_locked)
    private val selectedOutlinePaint = strokePaint(R.color.map_seat_selected_outline)
    private val lockedOutlinePaint = strokePaint(R.color.map_seat_locked_mark).apply { strokeCap = Paint.Cap.BUTT }
    private val resaleRingPaint = strokePaint(R.color.map_seat_resale_ring).apply { strokeCap = Paint.Cap.BUTT }
    private val checkPaint = strokePaint(R.color.map_seat_selected_mark)
    private val crossPaint = strokePaint(R.color.map_seat_booked_mark)
    private val lockShacklePaint = strokePaint(R.color.map_seat_locked_mark)
    private val lockBodyPaint = fillPaint(R.color.map_seat_locked_mark)
    private val glyphPaint = fillPaint(R.color.map_seat_glyph)
    private val dimPaint = fillPaint(R.color.map_dim_overlay).apply { style = Paint.Style.FILL_AND_STROKE }
    private val highlightPaint = strokePaint(R.color.map_highlight)

    private val seatLabelPaint = textPaint(R.color.map_seat_label, bold = false) // unmarked seats: centered
    private val markedLabelPaint = textPaint(R.color.map_seat_label, bold = true) // marked seats: top part, color per seat
    private val labelColor = color(R.color.map_seat_label)
    private val labelOnSelectedColor = color(R.color.map_seat_label_on_selected)
    private val labelOnVipColor = color(R.color.map_seat_glyph) // dark text on the light VIP / accessible fills

    /** One set of marks at one size/position. Two sets exist: centered (no labels) and compact (under a label). */
    private class Marks {
        val check = Path()
        val cross = Path()
        val lockShackle = Path()
        val lockBody = Path()
        val glyphs = Path() // VIP star + accessible person, filled
        var size = 0f // mark box edge in world units; stroke width derives from it

        fun rewind() {
            check.rewind()
            cross.rewind()
            lockShackle.rewind()
            lockBody.rewind()
            glyphs.rewind()
        }
    }

    // Per-layout caches.
    private var sectionPaths: Array<Path> = emptyArray()
    private var sectionLabels: Array<String> = emptyArray()
    private var sectionLabelX = FloatArray(0)
    private var sectionLabelBaseline = FloatArray(0)
    private var stageRect: RectF? = null
    private var stageLabel = ""
    private var stageBaseline = 0f
    private var gateRects: Array<RectF> = emptyArray()
    private var gateLabels: Array<String> = emptyArray()
    private var gateBaseline = 0f
    private var sectionLabelBaselineOffset = 0f
    private var seatRects: Array<RectF> = emptyArray()
    private var seatCircle = BooleanArray(0)
    private var seatLabels: Array<String> = emptyArray() // aligned with seatRects: the seat number
    private var seatCorner = 0f // world units, rectangular seats only
    private var seatLabelBaselineOffset = 0f // from seat center y to text baseline (unmarked seats)
    private var markedLabelBaselineOffset = 0f // from the label line center to baseline (marked seats)

    /** Seat edge in world units (layout-independent LOD and zoom limits use it). 0 when the layout has no seats. */
    var seatWorldSize = 0f
        private set

    // Per-state, aligned with seatRects; rebuilt in bindState, never in draw.
    private var seatKind = IntArray(0)
    private var seatType = IntArray(0) // TicketType ordinal, -1 = not on sale
    private var seatMarked = BooleanArray(0) // has a mark or glyph, so its label moves up
    private var layout: StadiumLayout? = null
    private var seatIndex: Map<SeatId, Int> = emptyMap()
    private var highlightIdx = -1
    private var highlightAlpha = 0 // 0-255
    private val selectedOutlines = Path()
    private val lockedOutlines = Path()
    private val resaleRings = Path()
    private val dimmed = Path()
    private val centeredMarks = Marks()
    private val compactMarks = Marks()
    private val scratch = RectF() // path building only

    fun bindLayout(layout: StadiumLayout) {
        this.layout = layout
        seatRects = layout.seats.map { it.bounds.toRectF() }.toTypedArray()
        seatCircle = BooleanArray(seatRects.size) { layout.seats[it].shape == SeatShape.CIRCLE }
        seatIndex = layout.seats.withIndex().associate { (i, s) -> s.id to i }
        seatKind = IntArray(seatRects.size)
        seatType = IntArray(seatRects.size) { -1 }
        seatMarked = BooleanArray(seatRects.size)
        highlightIdx = -1
        buildSeatLabels(layout)
        seatCorner = seatWorldSize * CORNER
        centeredMarks.size = seatWorldSize * MARK_SIZE
        compactMarks.size = seatWorldSize * COMPACT_MARK_SIZE
        // Dash lengths in world units: the pattern scales with the seat, so it reads the same at every zoom.
        lockedOutlinePaint.pathEffect = DashPathEffect(floatArrayOf(seatWorldSize * DASH, seatWorldSize * DASH_GAP), 0f)
        resaleRingPaint.pathEffect = DashPathEffect(floatArrayOf(seatWorldSize * RING_DASH, seatWorldSize * RING_GAP), 0f)
        buildSections(layout)
        buildStageAndGates(layout)
    }

    fun bindState(state: UiState) {
        val seats = layout?.seats ?: return
        selectedOutlines.rewind()
        lockedOutlines.rewind()
        resaleRings.rewind()
        dimmed.rewind()
        centeredMarks.rewind()
        compactMarks.rewind()
        for (i in seats.indices) {
            val seat = seats[i]
            val offer = state.offerOf(seat.id)
            val selected = seat.id in state.selectedIds
            val kind = when {
                selected -> KIND_SELECTED
                offer.status == SeatStatus.BOOKED -> KIND_BOOKED
                offer.status == SeatStatus.LOCKED -> KIND_LOCKED
                else -> KIND_AVAILABLE
            }
            val type = offer.type
            seatKind[i] = kind
            seatType[i] = type?.ordinal ?: -1
            val mark = when {
                kind != KIND_AVAILABLE -> kind
                type == TicketType.VIP -> MARK_STAR
                type == TicketType.ACCESSIBLE -> MARK_PERSON
                else -> MARK_NONE
            }
            seatMarked[i] = mark != MARK_NONE
            val r = seatRects[i]
            when (kind) {
                KIND_SELECTED -> addShape(selectedOutlines, i, 0f)
                KIND_LOCKED -> addShape(lockedOutlines, i, 0f)
                KIND_AVAILABLE -> if (type == TicketType.RESALE) addShape(resaleRings, i, r.width() * RING_INSET)
            }
            if (mark != MARK_NONE) {
                addMarks(centeredMarks, mark, r.centerX(), r.centerY())
                addMarks(compactMarks, mark, r.centerX(), r.top + r.height() * COMPACT_MARK_Y)
            }
            if (!selected && !state.filter.matches(offer)) addShape(dimmed, i, 0f)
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
        drawSections(canvas, px)
        drawStage(canvas)
        drawGates(canvas, px)
        drawSeats(canvas, px)
        if (seatDp >= MARK_MIN_SEAT_DP) drawMarks(canvas, if (labels) compactMarks else centeredMarks)
        if (labels) drawSeatLabels(canvas)
        dimPaint.strokeWidth = OUTLINE_DP * px // also covers outline strokes that spill past the seat edge
        canvas.drawPath(dimmed, dimPaint)
        drawHighlight(canvas, px)
        canvas.restore()
    }

    private fun drawSections(canvas: Canvas, px: Float) {
        sectionStrokePaint.strokeWidth = SECTION_STROKE_DP * px
        for (path in sectionPaths) {
            canvas.drawPath(path, sectionFillPaint)
            canvas.drawPath(path, sectionStrokePaint)
        }
        // labels under the seats, like the prototype: seats stay readable
        for (i in sectionLabels.indices) {
            canvas.drawText(sectionLabels[i], sectionLabelX[i], sectionLabelBaseline[i], sectionLabelPaint)
        }
    }

    private fun drawStage(canvas: Canvas) {
        val r = stageRect ?: return
        canvas.drawRoundRect(r, STAGE_CORNER, STAGE_CORNER, stagePaint)
        canvas.drawText(stageLabel, r.centerX(), stageBaseline, stageTextPaint)
    }

    private fun drawGates(canvas: Canvas, px: Float) {
        gateStrokePaint.strokeWidth = SECTION_STROKE_DP * px
        for (i in gateRects.indices) {
            val r = gateRects[i]
            canvas.drawRoundRect(r, GATE_CORNER, GATE_CORNER, gateFillPaint)
            canvas.drawRoundRect(r, GATE_CORNER, GATE_CORNER, gateStrokePaint)
            canvas.drawText(gateLabels[i], r.centerX(), r.centerY() + gateBaseline, gateTextPaint)
        }
    }

    private fun drawSeats(canvas: Canvas, px: Float) {
        for (i in seatRects.indices) {
            val paint = when (seatKind[i]) {
                KIND_SELECTED -> selectedPaint
                KIND_BOOKED -> bookedPaint
                KIND_LOCKED -> lockedPaint
                else -> typePaints[seatType[i].coerceAtLeast(0)]
            }
            val r = seatRects[i]
            if (seatCircle[i]) canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, paint)
            else canvas.drawRoundRect(r, seatCorner, seatCorner, paint)
        }
        resaleRingPaint.strokeWidth = RING_DP * px
        canvas.drawPath(resaleRings, resaleRingPaint)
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
        canvas.drawPath(marks.glyphs, glyphPaint)
        canvas.drawPath(marks.check, checkPaint)
        canvas.drawPath(marks.cross, crossPaint)
        canvas.drawPath(marks.lockShackle, lockShacklePaint)
        canvas.drawPath(marks.lockBody, lockBodyPaint)
    }

    private fun drawSeatLabels(canvas: Canvas) {
        for (i in seatRects.indices) {
            val r = seatRects[i]
            if (!seatMarked[i]) {
                canvas.drawText(seatLabels[i], r.centerX(), r.centerY() + seatLabelBaselineOffset, seatLabelPaint)
            } else {
                markedLabelPaint.color = when {
                    seatKind[i] == KIND_SELECTED -> labelOnSelectedColor
                    seatKind[i] == KIND_AVAILABLE -> labelOnVipColor // marked and available = VIP / accessible fill
                    else -> labelColor
                }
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

    /** Adds seat [i]'s shape (circle or rounded square), shrunk by [inset] on every side, to [path]. */
    private fun addShape(path: Path, i: Int, inset: Float) {
        val r = seatRects[i]
        if (seatCircle[i]) {
            path.addCircle(r.centerX(), r.centerY(), r.width() / 2f - inset, Path.Direction.CW)
        } else {
            scratch.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
            path.addRoundRect(scratch, seatCorner, seatCorner, Path.Direction.CW)
        }
    }

    /** Appends the mark for [mark] centered at ([cx], [cy]) to [m], sized by [Marks.size]. Called from bindState only. */
    private fun addMarks(m: Marks, mark: Int, cx: Float, cy: Float) {
        val s = m.size
        when (mark) {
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
            MARK_STAR -> {
                val outer = 0.62f * s
                val inner = 0.26f * s
                for (k in 0 until 10) {
                    val a = (-90.0 + k * 36.0) * PI / 180.0
                    val radius = if (k % 2 == 0) outer else inner
                    val x = cx + (radius * cos(a)).toFloat()
                    val y = cy + 0.04f * s + (radius * sin(a)).toFloat()
                    if (k == 0) m.glyphs.moveTo(x, y) else m.glyphs.lineTo(x, y)
                }
                m.glyphs.close()
            }
            MARK_PERSON -> {
                m.glyphs.addCircle(cx, cy - 0.3f * s, 0.15f * s, Path.Direction.CW)
                m.glyphs.addRoundRect(cx - 0.26f * s, cy - 0.1f * s, cx + 0.26f * s, cy + 0.42f * s, 0.1f * s, 0.1f * s, Path.Direction.CW)
            }
        }
    }

    private fun buildSections(layout: StadiumLayout) {
        sectionPaths = layout.sections.map { pathOf(it.outline) }.toTypedArray()
        sectionLabels = layout.sections.map { it.label }.toTypedArray()
        sectionLabelX = FloatArray(layout.sections.size) { layout.sections[it].labelAt.x }
        sectionLabelBaselineOffset = -(sectionLabelPaint.ascent() + sectionLabelPaint.descent()) / 2f
        sectionLabelBaseline = FloatArray(layout.sections.size) { layout.sections[it].labelAt.y + sectionLabelBaselineOffset }
    }

    private fun buildStageAndGates(layout: StadiumLayout) {
        stageRect = layout.stage?.rect?.toRectF()
        stageLabel = layout.stage?.label.orEmpty()
        stageBaseline = (stageRect?.centerY() ?: 0f) - (stageTextPaint.ascent() + stageTextPaint.descent()) / 2f
        gateRects = layout.gates.map {
            RectF(it.center.x - GATE_SIZE / 2, it.center.y - GATE_SIZE / 2, it.center.x + GATE_SIZE / 2, it.center.y + GATE_SIZE / 2)
        }.toTypedArray()
        gateLabels = layout.gates.map { it.id }.toTypedArray()
        gateBaseline = -(gateTextPaint.ascent() + gateTextPaint.descent()) / 2f
    }

    private fun pathOf(outline: SectionOutline): Path = Path().apply {
        when (outline) {
            is SectionOutline.RoundedRect -> addRoundRect(outline.rect.toRectF(), outline.radius, outline.radius, Path.Direction.CW)
            is SectionOutline.ArcBand -> {
                val c = outline.center
                val outer = RectF(c.x - outline.outerRadius, c.y - outline.outerRadius, c.x + outline.outerRadius, c.y + outline.outerRadius)
                val inner = RectF(c.x - outline.innerRadius, c.y - outline.innerRadius, c.x + outline.innerRadius, c.y + outline.innerRadius)
                val sweep = outline.endDeg - outline.startDeg
                // Catalog angle a (0 = down, + toward +x) is Android angle 90 - a: increasing a runs counter-clockwise.
                arcTo(outer, 90f - outline.startDeg, -sweep, true)
                arcTo(inner, 90f - outline.endDeg, sweep, false) // the line to the inner arc's start closes the band's side
                close()
            }
        }
    }

    private fun buildSeatLabels(layout: StadiumLayout) {
        // Seat number only ("5"): the full id would be unreadably small inside a seat.
        seatLabels = layout.seats.map { SeatParts.parse(it.id)?.number?.toString() ?: it.label }.toTypedArray()
        seatWorldSize = seatRects.firstOrNull()?.width() ?: 0f
        val widest = seatLabels.maxByOrNull { it.length }
        if (widest == null || seatWorldSize <= 0f) return
        seatLabelPaint.textSize = REF_TEXT_SIZE
        val atRef = seatLabelPaint.measureText(widest)
        val size = minOf(seatWorldSize * 0.8f / atRef * REF_TEXT_SIZE, seatWorldSize * 0.5f)
        seatLabelPaint.textSize = size
        seatLabelBaselineOffset = -(seatLabelPaint.ascent() + seatLabelPaint.descent()) / 2f
        markedLabelPaint.textSize = minOf(size, seatWorldSize * MARKED_LABEL_SIZE)
        markedLabelBaselineOffset = -(markedLabelPaint.ascent() + markedLabelPaint.descent()) / 2f
    }

    private fun WorldRect.toRectF() = RectF(left, top, right, bottom)

    private companion object {
        const val KIND_AVAILABLE = 0
        const val KIND_SELECTED = 1
        const val KIND_BOOKED = 2
        const val KIND_LOCKED = 3
        const val MARK_NONE = 0
        const val MARK_STAR = 4
        const val MARK_PERSON = 5

        const val CORNER = 0.2f // × seat edge, rectangular seats only
        const val MARK_SIZE = 0.62f // × seat edge, centered marks
        const val COMPACT_MARK_SIZE = 0.4f // × seat edge, marks under a label
        const val COMPACT_MARK_Y = 0.7f // compact mark center, from seat top (× height)
        const val MARKED_LABEL_Y = 0.3f // label line center on marked seats, from seat top (× height)
        const val MARKED_LABEL_SIZE = 0.3f // max text size on marked seats (× seat edge)
        const val MARK_STROKE = 0.16f // × mark size
        const val LOCK_STROKE = 0.8f // shackle stroke × mark stroke
        const val DASH = 0.16f // × seat edge
        const val DASH_GAP = 0.11f // × seat edge
        const val RING_DASH = 0.2f // × seat edge, resale ring
        const val RING_GAP = 0.12f // × seat edge
        const val RING_INSET = 0.12f // resale ring sits this far inside the seat edge (× seat edge)

        const val SECTION_LABEL_SIZE = 15f // world units, like the prototype's .sec-t
        const val STAGE_TEXT_SIZE = 18f
        const val STAGE_LETTER_SPACING = 0.15f // em
        const val STAGE_CORNER = 10f
        const val GATE_SIZE = 40f
        const val GATE_CORNER = 10f
        const val GATE_TEXT_SIZE = 22f

        const val SECTION_STROKE_DP = 1f
        const val OUTLINE_DP = 2f
        const val RING_DP = 1.2f
        const val LOCKED_OUTLINE_DP = 1.5f
        const val HIGHLIGHT_STROKE_DP = 3f
        const val HIGHLIGHT_RADIUS = 1.1f // × seat width
        const val REF_TEXT_SIZE = 100f
        const val MARK_MIN_SEAT_DP = 10f
        const val LABEL_MIN_SEAT_DP = 28f
    }
}
