package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatShape
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.WorldPoint
import kotlin.math.max
import kotlin.math.sqrt

/** Maps a world point to the nearest seat within a tolerance of its shape. Pure, works for any layout. */
class HitTester(layout: StadiumLayout) {
    private val ids = layout.seats.map { it.id }
    private val bounds = layout.seats.map { it.bounds }
    private val circle = layout.seats.map { it.shape == SeatShape.CIRCLE }

    /**
     * Seat whose shape is nearest to [p] (distance 0 when [p] is inside), if within [toleranceWorld].
     * The tolerance is a margin around the seat, so edges and corners hit at any zoom: a rectangle's margin is
     * measured from its bounds, a circle's from its rim (distance to center minus radius).
     * Exact tie → lowest seat index; none → null.
     */
    fun seatAt(p: WorldPoint, toleranceWorld: Float): SeatId? {
        var best = -1
        var bestD2 = Float.MAX_VALUE
        val limit2 = toleranceWorld * toleranceWorld
        for (i in bounds.indices) {
            val b = bounds[i]
            val d2 = if (circle[i]) {
                val dx = p.x - (b.left + b.right) / 2f
                val dy = p.y - (b.top + b.bottom) / 2f
                val rim = max(sqrt(dx * dx + dy * dy) - b.width / 2f, 0f)
                rim * rim
            } else {
                val dx = max(max(b.left - p.x, p.x - b.right), 0f)
                val dy = max(max(b.top - p.y, p.y - b.bottom), 0f)
                dx * dx + dy * dy
            }
            if (d2 <= limit2 && d2 < bestD2) {
                best = i
                bestD2 = d2
            }
        }
        return if (best == -1) null else ids[best]
    }
}
