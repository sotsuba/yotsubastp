package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.model.SeatId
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
                require(!overlaps(seats[i].bounds, seats[j].bounds)) {
                    "Seats ${seats[i].id} and ${seats[j].id} overlap"
                }
            }
        }
    }

    // Touching edges is allowed; only a positive-area intersection counts.
    private fun overlaps(a: WorldRect, b: WorldRect) =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
}
