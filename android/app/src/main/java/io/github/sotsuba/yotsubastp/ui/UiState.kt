package io.github.sotsuba.yotsubastp.ui

import io.github.sotsuba.yotsubastp.model.PriceTable
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.selection.FilterState

/** One row of the selection sheet. */
data class SelectedSeat(val id: SeatId, val label: String, val zoneName: String, val priceVnd: Int)

/** Everything the map needs to draw: immutable layout, inventory, the local selection and the local filter. */
data class UiState(
    val layout: StadiumLayout,
    val statuses: Map<SeatId, SeatStatus>,
    val selectedIds: Set<SeatId>,
    val filter: FilterState = FilterState(),
) {
    /** Seats matching [filter]; 0 drives the empty state. */
    val matchCount: Int = layout.seats.count { filter.matches(it, statusOf(it.id)) }

    fun statusOf(id: SeatId): SeatStatus = statuses[id] ?: SeatStatus.AVAILABLE

    /** Selected seats in layout order (zone, then row/column), no duplicates; independent of the filter. */
    val selectedSeats: List<SelectedSeat> = run {
        val zones = layout.zones.associateBy { it.id }
        layout.seats.filter { it.id in selectedIds }.mapNotNull { seat ->
            zones[seat.zoneId]?.let { SelectedSeat(seat.id, seat.label, it.name, PriceTable.priceVnd(it.category)) }
        }
    }

    val totalVnd: Int = selectedSeats.sumOf { it.priceVnd }
}
