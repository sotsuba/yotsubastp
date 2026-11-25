package io.github.sotsuba.yotsubastp.model

/**
 * Inventory of one seat for one event. [type] and [priceVnd] come from the listing that sells the seat;
 * seats nobody sells (booked, locked) have no type and price 0.
 */
data class SeatOffer(val status: SeatStatus, val type: TicketType? = null, val priceVnd: Int = 0)
