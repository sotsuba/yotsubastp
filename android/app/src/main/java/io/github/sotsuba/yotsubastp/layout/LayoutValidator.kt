package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.model.Seat
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatShape
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.WorldRect

object LayoutValidator {
    /** Throws [IllegalArgumentException] describing the first problem found. */
    fun check(layout: StadiumLayout) {
        val zoneIds = layout.zones.map { it.id }.toSet()
        val seenIds = HashSet<SeatId>()
        val wb = layout.worldBounds

        for (seat in layout.seats) {
            require(seenIds.add(seat.id)) { "Duplicate seat id: ${seat.id}" }
            require(seat.zoneId in zoneIds) { "Seat ${seat.id} references unknown zone ${seat.zoneId}" }
            val b = seat.bounds
            require(b.left >= wb.left && b.top >= wb.top && b.right <= wb.right && b.bottom <= wb.bottom) {
                "Seat ${seat.id} is outside world bounds"
            }
        }

        val seats = layout.seats
        for (i in seats.indices) {
            for (j in i + 1 until seats.size) {
                require(!overlaps(seats[i], seats[j])) {
                    "Seats ${seats[i].id} and ${seats[j].id} overlap"
                }
            }
        }
    }

    // Touching is allowed; only a positive-area intersection counts. Two circles overlap when their centers are
    // closer than the sum of their radii (their square bounds would overlap on diagonals, which is not a real overlap).
    private fun overlaps(a: Seat, b: Seat): Boolean {
        if (a.shape == SeatShape.CIRCLE && b.shape == SeatShape.CIRCLE) {
            val dx = center(a.bounds.left, a.bounds.right) - center(b.bounds.left, b.bounds.right)
            val dy = center(a.bounds.top, a.bounds.bottom) - center(b.bounds.top, b.bounds.bottom)
            val reach = (a.bounds.width + b.bounds.width) / 2f
            return dx * dx + dy * dy < reach * reach
        }
        return rectsOverlap(a.bounds, b.bounds)
    }

    private fun center(lo: Float, hi: Float) = (lo + hi) / 2f

    private fun rectsOverlap(a: WorldRect, b: WorldRect) =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
}
