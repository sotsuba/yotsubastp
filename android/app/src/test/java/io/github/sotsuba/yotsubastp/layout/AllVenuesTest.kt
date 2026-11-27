package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.data.InventoryBuilder
import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.StageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every bundled venue, not only the featured one: each event may draw a different layout. */
class AllVenuesTest {
    private val catalog = TestCatalog.catalog
    private val layouts = catalog.venues.associate { it.id to VenueLayoutBuilder.build(it) }

    @Test fun everyVenueStaysWithinTheExamRangeAndPassesTheValidator() {
        for ((id, layout) in layouts) {
            assertTrue("$id R01: 150..250 objects, got ${layout.seats.size}", layout.seats.size in 150..250)
            LayoutValidator.check(layout)
        }
    }

    @Test fun noSeatSitsOnTheStageOrCourt() {
        for ((id, layout) in layouts) {
            val stage = layout.stage?.rect ?: continue
            for (seat in layout.seats) {
                val b = seat.bounds
                val overlaps = b.left < stage.right && stage.left < b.right && b.top < stage.bottom && stage.top < b.bottom
                assertFalse("$id: seat ${seat.id} overlaps the stage", overlaps)
            }
        }
    }

    @Test fun everyEventsListingsNameSeatsOfItsVenue() {
        for (event in catalog.events) {
            val layout = layouts.getValue(event.venueId)
            assertEquals(event.id, layout.seats.size, InventoryBuilder.build(layout, event).size) // throws on unknown seats
            assertEquals(event.id, catalog.venue(event.venueId).name, event.venueName)
        }
    }

    @Test fun basketballIsPlayedOnACourtInTheRound() {
        val venue = catalog.venue(catalog.event("ev-hoops").venueId)
        assertEquals(StageKind.COURT, venue.stage?.kind)
        assertEquals(StageKind.STAGE, catalog.venue("sky-arena").stage?.kind)
        val center = venue.center
        val stage = venue.stage!!.rect
        assertEquals(center.x, (stage.left + stage.right) / 2f, 0.01f)
        assertEquals(center.y, (stage.top + stage.bottom) / 2f, 0.01f)
        val layout = layouts.getValue(venue.id)
        // seats on all four sides of the court
        assertTrue(layout.seats.any { it.bounds.bottom < stage.top })
        assertTrue(layout.seats.any { it.bounds.top > stage.bottom })
        assertTrue(layout.seats.any { it.bounds.right < stage.left })
        assertTrue(layout.seats.any { it.bounds.left > stage.right })
    }
}
