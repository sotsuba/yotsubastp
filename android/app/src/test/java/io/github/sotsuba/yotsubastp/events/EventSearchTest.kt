package io.github.sotsuba.yotsubastp.events

import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventSearchTest {
    private val events = TestCatalog.catalog.events

    private fun ids(query: String, category: String = EventSearch.ALL) = EventSearch.filter(events, query, category).map { it.id }

    @Test
    fun `no query and all categories lists every event, soonest first`() {
        assertEquals(listOf("ev-song-am", "ev-winter", "ev-neon", "ev-esports", "ev-hoops"), ids(""))
    }

    @Test
    fun `category keeps only its events`() {
        assertEquals(listOf("ev-song-am", "ev-neon"), ids("", "music"))
        assertEquals(listOf("ev-hoops"), ids("", "sports"))
    }

    @Test
    fun `search ignores case and vietnamese accents`() {
        assertEquals(listOf("ev-winter"), ids("GIAO HUONG"))
        assertEquals(listOf("ev-winter"), ids("giao hưởng"))
        assertEquals(listOf("ev-winter"), ids("dong")) // "Đông"
    }

    @Test
    fun `search covers the subtitle and trims spaces`() {
        val subtitle = TestCatalog.catalog.event("ev-song-am").subtitle
        assertTrue("ev-song-am" in ids("  ${subtitle.take(8)}  "))
    }

    @Test
    fun `query and category combine`() {
        assertEquals(emptyList<String>(), ids("giao huong", "music"))
    }

    @Test
    fun `nothing matches gives an empty list`() {
        assertEquals(emptyList<String>(), ids("zzz no such event"))
    }

    @Test
    fun `almost sold out under 45 percent of the venue`() {
        val event = events.first()
        assertTrue(EventSummary(event, seatsLeft = 112, totalSeats = 250, owned = false).almostSoldOut)
        assertFalse(EventSummary(event, seatsLeft = 113, totalSeats = 250, owned = false).almostSoldOut)
    }
}
