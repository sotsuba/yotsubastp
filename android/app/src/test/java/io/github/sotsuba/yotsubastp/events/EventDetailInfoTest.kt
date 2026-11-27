package io.github.sotsuba.yotsubastp.events

import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.DemoBooking
import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.TicketType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EventDetailInfoTest {
    private val catalog = TestCatalog.catalog
    private val plain = catalog.event("ev-esports")
    private val offers = mapOf(
        "A-1-1" to SeatOffer(SeatStatus.AVAILABLE, TicketType.STANDARD, 500_000),
        "A-1-2" to SeatOffer(SeatStatus.AVAILABLE, TicketType.VIP, 1_200_000),
        "A-1-3" to SeatOffer(SeatStatus.BOOKED),
        "A-1-4" to SeatOffer(SeatStatus.LOCKED),
    )

    @Test
    fun `own tickets come first, even for a hot or sold-out event`() {
        assertEquals(DetailStatus.Owned(2), EventDetailInfo.status(hot = true, seatsLeft = 0, ownedTickets = 2))
        assertEquals(DetailStatus.Owned(1), EventDetailInfo.status(hot = false, seatsLeft = 10, ownedTickets = 1))
    }

    @Test
    fun `sold out comes before the waiting room`() {
        assertEquals(DetailStatus.SoldOut, EventDetailInfo.status(hot = true, seatsLeft = 0, ownedTickets = 0))
        assertEquals(DetailStatus.SoldOut, EventDetailInfo.status(hot = false, seatsLeft = 0, ownedTickets = 0))
    }

    @Test
    fun `hot event with seats left opens through the waiting room`() {
        assertEquals(DetailStatus.WaitingRoom, EventDetailInfo.status(hot = true, seatsLeft = 5, ownedTickets = 0))
    }

    @Test
    fun `other events are on sale`() {
        assertEquals(DetailStatus.OnSale, EventDetailInfo.status(hot = false, seatsLeft = 5, ownedTickets = 0))
    }

    @Test
    fun `seats left and price range count only seats on sale`() {
        val info = EventDetailInfo.of(plain, offers, emptyList())
        assertEquals(2, info.seatsLeft)
        assertEquals(500_000..1_200_000, info.priceRange)
        assertEquals(0, info.ownedTickets)
        assertEquals(DetailStatus.OnSale, info.status)
    }

    @Test
    fun `no seat on sale means no price range and sold out`() {
        val info = EventDetailInfo.of(plain, offers.filterValues { it.status != SeatStatus.AVAILABLE }, emptyList())
        assertEquals(0, info.seatsLeft)
        assertNull(info.priceRange)
        assertEquals(DetailStatus.SoldOut, info.status)
    }

    @Test
    fun `owned tickets count the seats of this event's bookings only`() {
        val bookings = listOf(
            Booking("B1", plain.id, "Holder", listOf("x-1-1", "x-1-2")),
            Booking("B2", "ev-other", "Holder", listOf("y-1-1")),
        )
        val info = EventDetailInfo.of(plain, offers, bookings)
        assertEquals(2, info.ownedTickets)
        assertEquals(DetailStatus.Owned(2), info.status)
    }

    @Test
    fun `bundled catalog - demo ticket event, hot event, plain event`() {
        val bookings = listOfNotNull(DemoBooking.seed(catalog) { TestCatalog.event(it.id).offers })
        fun infoOf(id: String) = EventDetailInfo.of(catalog.event(id), TestCatalog.event(id).offers, bookings)
        assertEquals(DetailStatus.Owned(1), infoOf("ev-winter").status)
        assertEquals(DetailStatus.WaitingRoom, infoOf("ev-song-am").status)
        assertEquals(DetailStatus.OnSale, infoOf("ev-esports").status)
        // Every listed seat is on sale, so the range starts at the catalog's "from" price.
        catalog.events.forEach { event ->
            assertEquals(event.id, event.priceFromVnd, infoOf(event.id).priceRange?.first)
        }
    }
}
