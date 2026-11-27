package io.github.sotsuba.yotsubastp.data

import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.TicketType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryBuilderTest {
    @Test fun everySeatHasAnOfferAndAvailableSeatsAreExactlyTheListedOnes() {
        for (event in TestCatalog.catalog.events) {
            val data = TestCatalog.event(event.id)
            assertEquals(data.layout.seats.map { it.id }.toSet(), data.offers.keys)
            val available = data.offers.values.count { it.status == SeatStatus.AVAILABLE }
            assertEquals(event.id, event.listings.sumOf { it.count }, available)
        }
    }

    @Test fun listedSeatsCarryTheListingsTypeAndPrice() {
        val data = TestCatalog.featured()
        val listing = data.event.listings.first()
        for (n in listing.start until listing.start + listing.count) {
            val offer = data.offers.getValue("${listing.sectionId}-${listing.row}-$n")
            assertEquals(SeatStatus.AVAILABLE, offer.status)
            assertEquals(listing.type, offer.type)
            assertEquals(listing.priceVnd, offer.priceVnd)
        }
    }

    @Test fun unlistedSeatsAreBookedOrLockedWithoutTypeOrPrice() {
        val data = TestCatalog.featured()
        val unlisted = data.offers.values.filter { it.status != SeatStatus.AVAILABLE }
        assertTrue(unlisted.isNotEmpty())
        assertTrue(unlisted.all { it.type == null && it.priceVnd == 0 })
        assertTrue(unlisted.any { it.status == SeatStatus.BOOKED })
        assertTrue(unlisted.any { it.status == SeatStatus.LOCKED })
        assertTrue(unlisted.count { it.status == SeatStatus.LOCKED } < unlisted.count { it.status == SeatStatus.BOOKED })
    }

    @Test fun sameEventSameInventoryDifferentEventsDiffer() {
        assertEquals(TestCatalog.featured().offers, TestCatalog.featured().offers)
        assertTrue(TestCatalog.event("ev-neon").offers != TestCatalog.event("ev-hoops").offers)
    }

    @Test fun featuredEventHasEveryTicketTypeAvailable() {
        val types = TestCatalog.featured().offers.values.mapNotNull { it.type }.toSet()
        assertTrue(types.containsAll(listOf(TicketType.STANDARD, TicketType.ACCESSIBLE)))
        assertNotNull(TestCatalog.featured().offers["101-1-1"])
        assertNull(TestCatalog.featured().offers["999-1-1"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun listingForUnknownSeatIsADataError() {
        val data = TestCatalog.featured()
        val broken = data.event.copy(listings = listOf(data.event.listings.first().copy(sectionId = "NOPE")))
        InventoryBuilder.build(data.layout, broken)
    }

    @Test(expected = IllegalArgumentException::class)
    fun seatListedTwiceIsADataError() {
        val data = TestCatalog.featured()
        val first = data.event.listings.first()
        InventoryBuilder.build(data.layout, data.event.copy(listings = listOf(first, first.copy(id = "dup"))))
    }
}
