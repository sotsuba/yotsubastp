package io.github.sotsuba.yotsubastp.data

import io.github.sotsuba.yotsubastp.layout.VenueLayoutBuilder
import io.github.sotsuba.yotsubastp.model.Catalog
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.StadiumLayout

/** Everything the seat map needs for one event: physical layout (from its venue) plus the event's inventory. */
data class EventData(val event: Event, val layout: StadiumLayout, val offers: Map<SeatId, SeatOffer>) {
    val purchaseLimit: Int get() = event.purchaseLimit

    companion object {
        fun of(catalog: Catalog, eventId: String): EventData {
            val event = catalog.event(eventId)
            val layout = VenueLayoutBuilder.build(catalog.venue(event.venueId))
            return EventData(event, layout, InventoryBuilder.build(layout, event))
        }

        fun featured(catalog: Catalog): EventData = of(catalog, catalog.featuredEventId)
    }
}
