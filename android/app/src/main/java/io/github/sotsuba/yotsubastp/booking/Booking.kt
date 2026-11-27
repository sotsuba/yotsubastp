package io.github.sotsuba.yotsubastp.booking

import io.github.sotsuba.yotsubastp.layout.VenueLayoutBuilder
import io.github.sotsuba.yotsubastp.model.ArcSection
import io.github.sotsuba.yotsubastp.model.Catalog
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.model.Gate
import io.github.sotsuba.yotsubastp.model.GridSection
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatParts
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.Section
import io.github.sotsuba.yotsubastp.model.SectionTier
import io.github.sotsuba.yotsubastp.model.Venue
import kotlin.math.abs
import kotlin.math.atan2

/** A purchase: one or more seats of one event. Tickets carry no holder name (T2.18.8). */
data class Booking(val id: String, val eventId: String, val seatIds: List<SeatId>)

/** Where a ticket's seat is and which gate to use. */
data class TicketSeat(val section: String, val row: Int, val number: Int, val tier: SectionTier, val gateId: String)

object DemoBooking {
    const val ID = "BDEMO1"

    /**
     * The prototype's sample ticket (seedBooking), so "My tickets" is not empty before checkout exists: one seat at the
     * earliest event without a waiting room, lower tier, lowest row. The seat is one the inventory already shows as
     * BOOKED, so the map and the ticket agree. Null if no such seat exists.
     */
    fun seed(catalog: Catalog, inventoryOf: (Event) -> Map<SeatId, SeatOffer>): Booking? {
        val event = catalog.events.filter { !it.hot }.minWithOrNull(compareBy({ it.date }, { it.time })) ?: return null
        val offers = inventoryOf(event)
        val venue = catalog.venue(event.venueId)
        val candidates = venue.sections.filter { it.tier == SectionTier.LOWER }.flatMap { section ->
            section.rowSeats.withIndex().flatMap { (i, seats) ->
                (1..seats).map { n -> Triple(i + 1, section.id, n) }
            }
        }.sortedWith(compareBy({ it.first }, { it.second }, { it.third }))
        val seat = candidates
            .map { (row, section, n) -> VenueLayoutBuilder.seatId(section, row, n) }
            .firstOrNull { offers[it]?.status == SeatStatus.BOOKED } ?: return null
        return Booking(ID, event.id, listOf(seat))
    }
}

object Tickets {
    fun seatOf(venue: Venue, seatId: SeatId): TicketSeat? {
        val parts = SeatParts.parse(seatId) ?: return null
        val section = venue.sections.firstOrNull { it.id == parts.section } ?: return null
        return TicketSeat(parts.section, parts.row, parts.number, section.tier, gateFor(venue, section)?.id.orEmpty())
    }

    /** Nearest gate by angle around the venue center (prototype gateFor). Null for a venue without gates. */
    fun gateFor(venue: Venue, section: Section): Gate? {
        val angle = sectionAngle(venue, section)
        return venue.gates.minByOrNull { angleBetween(it.angleDeg, angle) }
    }

    /** Distance in degrees around the circle (0..180), so 315 and -45 are the same direction in a venue in the round. */
    private fun angleBetween(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    /** Catalog angle convention: 0 = down from the center, + toward +x. Grid sections use their top-middle + 40 (prototype). */
    fun sectionAngle(venue: Venue, section: Section): Float = when (section) {
        is ArcSection -> (section.startDeg + section.endDeg) / 2f
        is GridSection -> Math.toDegrees(
            atan2((section.x + section.width / 2 - venue.center.x).toDouble(), (section.y + GRID_ANGLE_DY - venue.center.y).toDouble()),
        ).toFloat()
    }

    private const val GRID_ANGLE_DY = 40f
}
