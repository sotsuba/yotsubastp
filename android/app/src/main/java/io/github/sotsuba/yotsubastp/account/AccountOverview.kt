package io.github.sotsuba.yotsubastp.account

import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.events.EventSummary
import io.github.sotsuba.yotsubastp.model.Event

/** One row of "Tickets you can still buy": an event with seats on sale and the account's [allowance] for it. */
data class EventAllowance(val event: Event, val allowance: Allowance)

object AccountOverview {
    /** Events that still have seats on sale, soonest first, each with how many tickets the account may still buy. */
    fun onSale(events: List<EventSummary>, bookings: List<Booking>): List<EventAllowance> = events
        .filter { it.seatsLeft > 0 }
        .sortedWith(compareBy({ it.event.date }, { it.event.time }))
        .map { EventAllowance(it.event, Allowance.of(it.event.id, it.event.purchaseLimit, bookings)) }
}
