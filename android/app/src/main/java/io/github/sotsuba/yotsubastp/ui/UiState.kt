package io.github.sotsuba.yotsubastp.ui

import io.github.sotsuba.yotsubastp.model.PriceTable
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.selection.FilterState

/** One row of the selection sheet. */
data class SelectedSeat(val id: SeatId, val label: String, val zoneName: String, val priceVnd: Int)

/** Everything the map needs to draw: immutable layout, inventory ([offers]), the local selection and the local filter. */
data class UiState(
    val layout: StadiumLayout,
    val offers: Map<SeatId, SeatOffer>,
    val selectedIds: Set<SeatId>,
    val filter: FilterState = FilterState(),
) {
    /** Seats matching [filter]; 0 drives the empty state. */
    val matchCount: Int = layout.seats.count { filter.matches(it, statusOf(it.id)) }

    /** Status per seat, derived from [offers]. */
    val statuses: Map<SeatId, SeatStatus> by lazy { offers.mapValues { it.value.status } }

    fun statusOf(id: SeatId): SeatStatus = offers[id]?.status ?: SeatStatus.AVAILABLE

    /** Selected seats in layout order (zone, then row/column), no duplicates; independent of the filter. */
    val selectedSeats: List<SelectedSeat> = run {
        val zones = layout.zones.associateBy { it.id }
        layout.seats.filter { it.id in selectedIds }.mapNotNull { seat ->
            zones[seat.zoneId]?.let { zone ->
                // price of the listing that sells the seat; zone category only as a fallback for layouts without listings
                val price = offers[seat.id]?.priceVnd?.takeIf { it > 0 } ?: PriceTable.priceVnd(zone.category)
                SelectedSeat(seat.id, seat.label, zone.name, price)
            }
        }
    }

    val totalVnd: Int = selectedSeats.sumOf { it.priceVnd }
}
