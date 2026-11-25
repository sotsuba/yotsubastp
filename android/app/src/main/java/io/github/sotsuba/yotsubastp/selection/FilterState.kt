package io.github.sotsuba.yotsubastp.selection

import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.TicketType

/**
 * Local view filter: statuses and ticket types hidden from the legend, and a price range.
 * Never touches selection or inventory. Empty hidden sets and null [priceRange] = no restriction. Ticket type and price only describe seats that are on sale (offer has a type):
 * booked and locked seats are never dimmed by them.
 */
data class FilterState(
    val hiddenStatuses: Set<SeatStatus> = emptySet(),
    val hiddenTypes: Set<TicketType> = emptySet(),
    val priceRange: PriceRange? = null,
) {
    val isEmpty: Boolean
        get() = hiddenStatuses.isEmpty() && hiddenTypes.isEmpty() && priceRange == null

    fun matches(offer: SeatOffer): Boolean {
        val type = offer.type
        return offer.status !in hiddenStatuses &&
            (type == null || (type !in hiddenTypes && (priceRange == null || offer.priceVnd in priceRange)))
    }

    /** Status-only form, for seats without an offer (no type, no price). */
    fun matches(status: SeatStatus) = matches(SeatOffer(status))
}
