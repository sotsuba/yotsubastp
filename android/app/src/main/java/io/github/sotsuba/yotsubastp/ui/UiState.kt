package io.github.sotsuba.yotsubastp.ui

import io.github.sotsuba.yotsubastp.model.PriceTable
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.SeatParts
import io.github.sotsuba.yotsubastp.selection.FilterState
import io.github.sotsuba.yotsubastp.selection.PriceRange

/** One row of the selection sheet; [zoneId] lets the UI show a localized zone name ([zoneName] is the fallback). */
data class SelectedSeat(val id: SeatId, val label: String, val zoneId: String, val zoneName: String, val priceVnd: Int)

/** Everything the map needs to draw: immutable layout, inventory ([offers]), the local selection and the local filter. */
data class UiState(
    val layout: StadiumLayout,
    val offers: Map<SeatId, SeatOffer>,
    val selectedIds: Set<SeatId>,
    val filter: FilterState = FilterState(),
    val purchaseLimit: Int = Int.MAX_VALUE,
    /** Seat tapped last; shown as the selection chip while it is still selected. */
    val lastTappedId: SeatId? = null,
) {
    /** Bookable (AVAILABLE) seats matching [filter]; 0 drives the empty state. Booked/locked seats never count. */
    val matchCount: Int = layout.seats.count { offerOf(it.id).let { o -> o.status == SeatStatus.AVAILABLE && filter.matches(o) } }

    /** Selection chip: the last tapped seat if it is still selected. */
    val focusedSeat: SeatParts? = lastTappedId?.takeIf { it in selectedIds }?.let(SeatParts::parse)

    /** Price slider bounds: prices of the seats on sale, rounded out to slider steps. Null when nothing is on sale. */
    val priceBounds: PriceRange? =
        PriceRange.enclosing(offers.values.filter { it.type != null && it.priceVnd > 0 }.map { it.priceVnd })

    /** Status per seat, derived from [offers]. */
    val statuses: Map<SeatId, SeatStatus> by lazy { offers.mapValues { it.value.status } }

    fun statusOf(id: SeatId): SeatStatus = offers[id]?.status ?: SeatStatus.AVAILABLE

    fun offerOf(id: SeatId): SeatOffer = offers[id] ?: SeatOffer(SeatStatus.AVAILABLE)

    /** Selected seats in layout order (zone, then row/column), no duplicates; independent of the filter. */
    val selectedSeats: List<SelectedSeat> = run {
        val zones = layout.zones.associateBy { it.id }
        layout.seats.filter { it.id in selectedIds }.mapNotNull { seat ->
            zones[seat.zoneId]?.let { zone ->
                // price of the listing that sells the seat; zone category only as a fallback for layouts without listings
                val price = offers[seat.id]?.priceVnd?.takeIf { it > 0 } ?: PriceTable.priceVnd(zone.category)
                SelectedSeat(seat.id, seat.label, zone.id, zone.name, price)
            }
        }
    }

    val totalVnd: Int = selectedSeats.sumOf { it.priceVnd }
}
