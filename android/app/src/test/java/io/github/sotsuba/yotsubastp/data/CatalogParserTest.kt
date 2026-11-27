package io.github.sotsuba.yotsubastp.data

import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.ArcSection
import io.github.sotsuba.yotsubastp.model.GridSection
import io.github.sotsuba.yotsubastp.model.TicketType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogParserTest {
    private val catalog = TestCatalog.catalog

    @Test fun readsTopLevelCounts() {
        assertEquals(5, catalog.events.size)
        assertEquals(2, catalog.venues.size)
        assertEquals(5, catalog.categories.size)
        assertEquals("VND", catalog.currency)
        assertEquals(5, catalog.holdMinutes)
        assertEquals(0.05f, catalog.serviceFeeRate, 0f)
    }

    @Test fun venueHasGridAndArcSections() {
        val venue = catalog.venue("sky-arena")
        assertEquals("sky-arena", venue.id)
        assertEquals(19, venue.sections.size)
        assertEquals(3, venue.sections.count { it is GridSection })
        assertEquals(16, venue.sections.count { it is ArcSection })
        assertEquals(4, venue.gates.size)
        assertEquals("SÂN KHẤU", venue.stage?.label)
        assertEquals(7f, venue.seatRadius, 0f)
        // sections agree with their own row counts
        for (s in venue.sections) assertTrue(s.id, s.rowSeats.isNotEmpty() && s.rowSeats.all { it > 0 })
    }

    @Test fun readsAnEventAndItsListings() {
        val winter = catalog.event("ev-winter")
        assertEquals("Giao hưởng Mùa Đông", winter.title)
        assertEquals("2026-12-24", winter.date)
        assertEquals("20:00", winter.time)
        assertEquals("sky-arena", winter.venueId)
        assertEquals(2, winter.colors.size)
        assertEquals(winter.listings.minOf { it.priceVnd }, winter.priceFromVnd)
        val first = winter.listings.first()
        assertTrue(first.id.startsWith("ev-winter-L"))
        assertTrue(first.count in 2..8 && first.row >= 1 && first.priceVnd > 0)
        assertTrue(winter.listings.any { it.type == TicketType.ACCESSIBLE })
    }

    @Test fun purchaseLimitIsPerEventAndHotEventsAreOne() {
        assertEquals("ev-winter", catalog.featuredEventId)
        assertEquals(4, catalog.event("ev-winter").purchaseLimit)
        for (e in catalog.events) assertEquals(e.id, if (e.hot) 1 else 4, e.purchaseLimit)
        assertTrue(catalog.event("ev-song-am").hot)
        assertEquals(18240, catalog.event("ev-song-am").queueSize)
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownEventThrows() {
        catalog.event("nope")
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownSectionKindThrows() {
        val json = """{"currency":"VND","serviceFeeRate":0.05,"holdMinutes":5,"categories":[],"events":[],
            "venues":[{"id":"v","name":"V","center":[0,0],"seatR":1,"bounds":[0,0,10,10],
            "sections":[{"id":"x","tier":"floor","kind":"blob","rowSeats":[1]}]}]}"""
        CatalogParser.parse(json)
    }
}
