package io.github.sotsuba.yotsubastp.selection

import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.TicketType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterStateTest {
    private fun offer(type: TicketType?, price: Int, status: SeatStatus = SeatStatus.AVAILABLE) = SeatOffer(status, type, price)

    @Test fun emptyFilterMatchesEverySeat() {
        val f = FilterState()
        assertTrue(f.isEmpty)
        assertTrue(f.matches(offer(TicketType.ACCESSIBLE, 1_000_000)))
        assertTrue(f.matches(offer(null, 0, SeatStatus.BOOKED)))
        assertTrue(f.matches(offer(null, 0, SeatStatus.LOCKED)))
    }

    @Test fun hiddenTypeDimsOnlySeatsOfThatType() {
        val f = FilterState(hiddenTypes = setOf(TicketType.ACCESSIBLE))
        assertFalse(f.isEmpty)
        assertFalse(f.matches(offer(TicketType.ACCESSIBLE, 1_000_000)))
        assertTrue(f.matches(offer(TicketType.STANDARD, 300_000)))
        assertTrue(f.matches(offer(null, 0, SeatStatus.BOOKED))) // booked seats have no type: never hidden by it
    }

    @Test fun priceRangeIsInclusiveAndIgnoresSeatsNotOnSale() {
        val f = FilterState(priceRange = PriceRange(300_000, 500_000))
        assertFalse(f.isEmpty)
        assertTrue(f.matches(offer(TicketType.STANDARD, 300_000)))
        assertTrue(f.matches(offer(TicketType.STANDARD, 500_000)))
        assertFalse(f.matches(offer(TicketType.STANDARD, 299_999)))
        assertFalse(f.matches(offer(TicketType.ACCESSIBLE, 1_000_000)))
        assertTrue(f.matches(offer(null, 0, SeatStatus.LOCKED)))
    }

    @Test fun typeAndPriceMustBothMatchAndSeatsNotOnSaleAlwaysMatch() {
        val f = FilterState(
            hiddenTypes = setOf(TicketType.ACCESSIBLE),
            priceRange = PriceRange(0, 400_000),
        )
        assertTrue(f.matches(offer(TicketType.STANDARD, 300_000)))
        assertFalse(f.matches(offer(TicketType.ACCESSIBLE, 300_000)))
        assertFalse(f.matches(offer(TicketType.STANDARD, 450_000)))
        assertTrue(f.matches(offer(null, 0, SeatStatus.LOCKED)))
        assertTrue(f.matches(offer(null, 0, SeatStatus.BOOKED)))
    }
}
