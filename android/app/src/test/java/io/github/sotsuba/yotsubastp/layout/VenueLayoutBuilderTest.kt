package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.SeatShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VenueLayoutBuilderTest {
    private val venue = TestCatalog.catalog.venue("sky-arena")
    private val layout = VenueLayoutBuilder.build(venue)

    @Test fun seatCountMatchesTheVenueAndStaysWithinTheExamRange() {
        assertEquals(venue.sections.sumOf { it.rowSeats.sum() }, layout.seats.size)
        assertTrue("R01: 150..250 objects, got ${layout.seats.size}", layout.seats.size in 150..250)
    }

    @Test fun layoutPassesTheValidator() = LayoutValidator.check(layout) // unique ids, zones known, in bounds, no overlaps

    @Test fun seatsAreCirclesWithLabelEqualToId() {
        assertTrue(layout.seats.all { it.shape == SeatShape.CIRCLE })
        assertTrue(layout.seats.all { it.label == it.id })
        assertTrue(layout.seats.all { kotlin.math.abs(it.bounds.width - 2 * venue.seatRadius) < 1e-3f })
        assertTrue(layout.seats.all { kotlin.math.abs(it.bounds.height - it.bounds.width) < 1e-3f }) // square bounds
        val seat = layout.seats.first { it.id == "101-2-3" }
        assertEquals("lower", seat.zoneId)
    }

    @Test fun firstSeatSitsWhereThePrototypePutsIt() {
        val b = layout.seats.first { it.id == "FL-A-1-1" }.bounds
        assertEquals(330f, (b.left + b.right) / 2f, 0.01f)
        assertEquals(150f, (b.top + b.bottom) / 2f, 0.01f)
    }

    @Test fun zonesAreTheTiersInOrder() {
        assertEquals(listOf("floor", "lower", "upper"), layout.zones.map { it.id })
        assertEquals(listOf("Floor", "Lower", "Upper"), layout.zones.map { it.name })
        assertEquals(setOf("floor", "lower", "upper"), layout.seats.map { it.zoneId }.toSet())
    }

    @Test fun sectionsStageAndBoundsComeFromTheVenue() {
        assertEquals(19, layout.sections.size)
        assertEquals(venue.sections.map { it.id }, layout.sections.map { it.id })
        assertNotNull(layout.stage)
        assertEquals(venue.bounds, layout.worldBounds)
        assertEquals("sky-arena", layout.id)
        assertTrue(layout.sections.all { s -> layout.zones.any { it.id == s.zoneId } })
    }

    @Test fun everySeatBelongsToASectionLabeledByItsId() {
        val sectionIds = layout.sections.map { it.id }.toSet()
        assertTrue(layout.seats.all { seat -> sectionIds.any { seat.id.startsWith("$it-") } })
    }

    @Test fun gatesAreOnTheGateRadiusAndInsideTheWorld() {
        assertEquals(venue.gates.map { it.id }, layout.gates.map { it.id })
        for (g in layout.gates) {
            val dx = g.center.x - venue.center.x
            val dy = g.center.y - venue.center.y
            assertEquals(venue.gateRadius.toDouble(), Math.sqrt((dx * dx + dy * dy).toDouble()), 0.01)
            assertTrue(g.center.x in layout.worldBounds.left..layout.worldBounds.right)
            assertTrue(g.center.y in layout.worldBounds.top..layout.worldBounds.bottom)
        }
    }
}
