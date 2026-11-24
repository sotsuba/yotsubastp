package io.github.sotsuba.yotsubastp.ui.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.geometry.SeatId
import io.github.sotsuba.yotsubastp.geometry.StadiumLayout
import io.github.sotsuba.yotsubastp.geometry.WorldRect
import io.github.sotsuba.yotsubastp.geometry.ZoneCategory
import io.github.sotsuba.yotsubastp.inventory.SeatStatus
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
    private val lockedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ContextCompat.getColor(context, R.color.map_seat_locked)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.map_label)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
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

    // Aligned with seatRects (same index as layout.seats); rebuilt on every render.
    private var seatStatuses: List<SeatStatus> = emptyList()
    private val lockedCrosses = Path() // all locked seats, rebuilt only when statuses are set

    private var viewport: Viewport? = null

    fun render(layout: StadiumLayout, statuses: Map<SeatId, SeatStatus>) {
        if (layout.id != layoutId) {
            layoutId = layout.id
            worldBounds = layout.worldBounds
            fieldRect = layout.field.toRectF()
            aisleRects = layout.aisles.map { it.toRectF() }
            seatRects = layout.seats.map { it.bounds.toRectF() }
            zoneDraws = buildZoneDraws(layout)
            fit()
        }
        seatStatuses = layout.seats.map { statuses[it.id] ?: SeatStatus.AVAILABLE }
        buildLockedCrosses()
        invalidate()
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
        val bounds = worldBounds
        val padding = PADDING_DP * density
        viewport = if (bounds != null && width > 2 * padding && height > 2 * padding) {
            Viewport.fit(width.toFloat(), height.toFloat(), bounds, padding)
        } else {
            null
        }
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
            else canvas.drawRect(r, seatPaint) // available and locked keep the outline
        }
        canvas.drawPath(lockedCrosses, lockedPaint)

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
    }
}
