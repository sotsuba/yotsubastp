package io.github.sotsuba.yotsubastp.events

import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus

/** The status line of the event detail: the first thing a buyer should know about this event. */
sealed interface DetailStatus {
    /** The user already holds [tickets] tickets for this event. */
    data class Owned(val tickets: Int) : DetailStatus

    /** No seat is on sale any more. */
    data object SoldOut : DetailStatus

    /** Hot event: the sale opens through the waiting room, places are drawn at random. */
    data object WaitingRoom : DetailStatus

    /** Seats are on sale now, on the seat map. */
    data object OnSale : DetailStatus
}

/**
 * What the event detail shows besides the event's own fields: seats still on sale, their price range (null when none
 * is left), the user's tickets for this event and the [status] line. Pure Kotlin.
 */
data class EventDetailInfo(val seatsLeft: Int, val priceRange: IntRange?, val ownedTickets: Int, val status: DetailStatus) {
    companion object {
        fun of(event: Event, offers: Map<SeatId, SeatOffer>, bookings: List<Booking>): EventDetailInfo {
            val prices = offers.values.filter { it.status == SeatStatus.AVAILABLE }.map { it.priceVnd }
            val owned = bookings.filter { it.eventId == event.id }.sumOf { it.seatIds.size }
            val range = if (prices.isEmpty()) null else prices.min()..prices.max()
            return EventDetailInfo(prices.size, range, owned, status(event.hot, prices.size, owned))
        }

        /**
         * Own tickets first (they matter most to the user), then sold out (a waiting room would lead nowhere),
         * then the waiting room of a hot event; otherwise seats are on sale.
         */
        fun status(hot: Boolean, seatsLeft: Int, ownedTickets: Int): DetailStatus = when {
            ownedTickets > 0 -> DetailStatus.Owned(ownedTickets)
            seatsLeft == 0 -> DetailStatus.SoldOut
            hot -> DetailStatus.WaitingRoom
            else -> DetailStatus.OnSale
        }
    }
}
