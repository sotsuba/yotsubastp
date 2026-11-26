package io.github.sotsuba.yotsubastp.selection

import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.TicketType

/**
 * Local view filter: ticket types hidden from the legend, and a price range. Never touches selection or inventory.
 * Empty [hiddenTypes] and null [priceRange] = no restriction. Status is not a criterion: the map already shows booked
 * and locked seats as not bookable. Type and price only describe seats on sale (offer has a type), so booked and
 * locked seats always match.
 */
data class FilterState(
    val hiddenTypes: Set<TicketType> = emptySet(),
    val priceRange: PriceRange? = null,
) {
    val isEmpty: Boolean
        get() = hiddenTypes.isEmpty() && priceRange == null

    fun matches(offer: SeatOffer): Boolean {
        val type = offer.type ?: return true
        return type !in hiddenTypes && (priceRange == null || offer.priceVnd in priceRange)
    }
}
