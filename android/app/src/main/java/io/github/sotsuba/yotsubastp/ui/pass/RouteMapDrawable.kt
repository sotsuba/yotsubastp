package io.github.sotsuba.yotsubastp.ui.pass

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.ui.map.sectionPath
import kotlin.math.min

/**
 * The back of the pass (prototype `routeMap`): the venue in a muted color, the ticket's section in its tier color, a
 * dashed path from the gate to the seat, the seat as a ring and the gate as a labeled tile. A picture, not the seat
 * map: no seats are drawn. World shapes are built once, screen shapes on bounds change.
 */
class RouteMapDrawable(
    layout: StadiumLayout,
    sectionId: String,
    seatId: String,
    private val gateId: String,
    venueColor: Int,
    tierColor: Int,
    private val inkColor: Int,
    private val backgroundColor: Int,
    private val density: Float,
) : Drawable() {
    private val worldVenue = Path().apply { layout.sections.forEach { addPath(sectionPath(it.outline)) } }
    private val worldSection = layout.sections.firstOrNull { it.id == sectionId }?.let { sectionPath(it.outline) } ?: Path()
    private val worldSeat: FloatArray? = layout.seats.firstOrNull { it.id == seatId }?.bounds?.let {
        floatArrayOf((it.left + it.right) / 2f, (it.top + it.bottom) / 2f)
    }
    private val worldGate: FloatArray? = layout.gates.firstOrNull { it.id == gateId }?.center?.let { floatArrayOf(it.x, it.y) }
    private val worldStage: RectF? = layout.stage?.rect?.let { RectF(it.left, it.top, it.right, it.bottom) }
    private val worldExtent = RectF().apply {
        worldVenue.computeBounds(this, true)
        worldStage?.let(::union)
        worldGate?.let { union(it[0], it[1]) }
    }
    private val center = floatArrayOf(worldExtent.centerX(), worldExtent.centerY())

    private val venue = Path()
    private val section = Path()
    private val route = Path()
    private val stage = RectF()
    private val gateTile = RectF()
    private val seat = FloatArray(2)
    private val gate = FloatArray(2)
    private var scale = 1f
    private val matrix = Matrix()

    private val venuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = venueColor }
    private val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tierColor }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkColor
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkColor }
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = backgroundColor }
    private val gateText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = backgroundColor
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        textSize = 13f * density
    }

    override fun onBoundsChange(bounds: Rect) {
        venue.rewind()
        section.rewind()
        route.rewind()
        if (bounds.isEmpty || worldExtent.isEmpty) return
        val pad = (GATE_H / 2f + 6f) * density // room for the gate tile, which sits on the venue's edge
        scale = min((bounds.width() - 2 * pad) / worldExtent.width(), (bounds.height() - 2 * pad) / worldExtent.height())
        matrix.setTranslate(-worldExtent.left, -worldExtent.top)
        matrix.postScale(scale, scale)
        matrix.postTranslate(
            bounds.left + (bounds.width() - worldExtent.width() * scale) / 2f,
            bounds.top + (bounds.height() - worldExtent.height() * scale) / 2f,
        )
        worldVenue.transform(matrix, venue)
        worldSection.transform(matrix, section)
        worldStage?.let { matrix.mapRect(stage, it) }
        val s = worldSeat ?: return
        val g = worldGate ?: return
        matrix.mapPoints(seat, s)
        matrix.mapPoints(gate, g)
        val c = FloatArray(2).also { matrix.mapPoints(it, center) }
        // Curve bent a quarter of the way toward the venue center, so the path goes around the bowl (prototype).
        val mx = (seat[0] + gate[0]) / 2f
        val my = (seat[1] + gate[1]) / 2f
        route.moveTo(gate[0], gate[1])
        route.quadTo(mx + (c[0] - mx) * BEND, my + (c[1] - my) * BEND, seat[0], seat[1])
        val w = GATE_W * density / 2f
        val h = GATE_H * density / 2f
        gateTile.set(gate[0] - w, gate[1] - h, gate[0] + w, gate[1] + h)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(venue, venuePaint)
        if (worldStage != null) canvas.drawRoundRect(stage, 4f * density, 4f * density, venuePaint)
        canvas.drawPath(section, sectionPaint)
        if (worldSeat == null || worldGate == null) return
        canvas.drawPath(route, routePaint)
        canvas.drawCircle(seat[0], seat[1], 7f * density, inkPaint)
        canvas.drawCircle(seat[0], seat[1], 3f * density, holePaint)
        canvas.drawRoundRect(gateTile, 5f * density, 5f * density, inkPaint)
        canvas.drawText(gateId, gate[0], gate[1] - (gateText.ascent() + gateText.descent()) / 2f, gateText)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val BEND = 0.25f
        const val GATE_W = 26f // dp
        const val GATE_H = 20f
    }
}
