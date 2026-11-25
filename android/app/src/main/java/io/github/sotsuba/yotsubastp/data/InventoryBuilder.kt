package io.github.sotsuba.yotsubastp.data

import io.github.sotsuba.yotsubastp.layout.VenueLayoutBuilder
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import kotlin.random.Random

/**
 * Inventory of one event over a layout, from the event's listings: seats in a listing are AVAILABLE with the listing's
 * type and price; every other seat is BOOKED, except a deterministic ~12% that are LOCKED (a hold in progress).
 * Same event + layout → same result. A listing naming a seat the layout does not have is a data error and throws.
 */
object InventoryBuilder {
    private const val LOCKED_SHARE = 0.12

    fun build(layout: StadiumLayout, event: Event): Map<SeatId, SeatOffer> {
        val listed = HashMap<SeatId, SeatOffer>()
        for (listing in event.listings) {
            for (n in listing.start until listing.start + listing.count) {
                val id = VenueLayoutBuilder.seatId(listing.sectionId, listing.row, n)
                val previous = listed.put(id, SeatOffer(SeatStatus.AVAILABLE, listing.type, listing.priceVnd))
                require(previous == null) { "Listing ${listing.id}: seat $id is listed twice" }
            }
        }
        val known = layout.seats.mapTo(HashSet()) { it.id }
        listed.keys.firstOrNull { it !in known }?.let { throw IllegalArgumentException("Event ${event.id} lists unknown seat $it") }

        val random = Random(event.id.hashCode())
        return layout.seats.associate { seat ->
            seat.id to (listed[seat.id] ?: SeatOffer(if (random.nextDouble() < LOCKED_SHARE) SeatStatus.LOCKED else SeatStatus.BOOKED))
        }
    }
}
