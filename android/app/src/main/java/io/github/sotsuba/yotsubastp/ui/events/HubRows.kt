package io.github.sotsuba.yotsubastp.ui.events

import android.content.Context
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.TicketSeat
import io.github.sotsuba.yotsubastp.booking.Tickets
import io.github.sotsuba.yotsubastp.data.BookingRepository
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.data.LiveInventory
import io.github.sotsuba.yotsubastp.events.EventSummary
import io.github.sotsuba.yotsubastp.format.CatalogDates
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.model.SeatStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Rows of the Events and My tickets lists. */
sealed interface HubRow {
    data class Header(val textRes: Int) : HubRow
    data class Pass(val booking: Booking, val event: Event, val seat: TicketSeat, val daysLeft: Int) : HubRow
    data class Card(val summary: EventSummary) : HubRow
    data class Empty(val titleRes: Int, val bodyRes: Int? = null) : HubRow
}

/** Everything the Events and My tickets screens show, read from the catalog and the bookings. */
class HubData(val events: List<EventSummary>, val passes: List<HubRow.Pass>) {
    companion object {
        fun load(context: Context): HubData {
            val catalog = CatalogRepository.get(context)
            val bookings = BookingRepository.bookings(context)
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
            val events = catalog.events.map { event ->
                val data = EventData.of(catalog, event.id)
                val offers = LiveInventory.snapshot(context, event.id, data.offers) // seats taken or bought this session
                EventSummary(
                    event = event,
                    seatsLeft = offers.values.count { it.status == SeatStatus.AVAILABLE },
                    totalSeats = data.layout.seats.size,
                    owned = bookings.any { it.eventId == event.id },
                )
            }
            val passes = bookings.mapNotNull { booking ->
                val event = catalog.events.firstOrNull { it.id == booking.eventId } ?: return@mapNotNull null
                val seat = booking.seatIds.firstOrNull()?.let { Tickets.seatOf(catalog.venue(event.venueId), it) } ?: return@mapNotNull null
                HubRow.Pass(booking, event, seat, CatalogDates.daysUntil(event.date, today) ?: 0)
            }.sortedWith(compareBy({ it.event.date }, { it.event.time }))
            return HubData(events, passes)
        }
    }
}
