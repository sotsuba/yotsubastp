package io.github.sotsuba.yotsubastp.booking

import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.SectionTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BookingTest {
    private val catalog = TestCatalog.catalog

    @Test
    fun `demo booking is one booked lower-tier seat at the earliest event without a waiting room`() {
        val booking = assertNotNull(DemoBooking.seed(catalog) { TestCatalog.event(it.id).offers })
        assertEquals("ev-winter", booking.eventId)
        assertEquals(1, booking.seatIds.size)
        val seat = booking.seatIds.single()
        assertEquals(SeatStatus.BOOKED, TestCatalog.event("ev-winter").offers.getValue(seat).status)
        val venue = catalog.venue(catalog.event("ev-winter").venueId)
        assertEquals(SectionTier.LOWER, Tickets.seatOf(venue, seat)!!.tier)
    }

    @Test
    fun `demo booking is deterministic`() {
        val inventory = { e: io.github.sotsuba.yotsubastp.model.Event -> TestCatalog.event(e.id).offers }
        assertEquals(DemoBooking.seed(catalog, inventory), DemoBooking.seed(catalog, inventory))
    }

    @Test
    fun `no booked seat means no demo booking`() {
        assertNull(DemoBooking.seed(catalog) { emptyMap() })
    }

    @Test
    fun `gate is the nearest by angle`() {
        val venue = catalog.venue("sky-arena")
        val gates = venue.gates.sortedBy { it.angleDeg }
        venue.sections.forEach { section ->
            val angle = Tickets.sectionAngle(venue, section)
            val expected = gates.minBy { kotlin.math.abs(it.angleDeg - angle) }
            assertEquals(section.id, expected, Tickets.gateFor(venue, section))
        }
    }

    @Test
    fun `gate wraps around the circle in a venue in the round`() {
        val venue = catalog.venue("orbit-dome")
        val gate = { id: String -> Tickets.gateFor(venue, venue.sections.first { it.id == id })!!.id }
        assertEquals("B", gate("108")) // 315 deg is next to the gate at -45 deg
        assertEquals("A", gate("CS-B")) // 200 deg is next to the gate at -135 deg
        assertEquals("D", gate("CS-A")) // 160 deg
    }

    @Test
    fun `ticket seat splits the id and finds the gate`() {
        val venue = catalog.venue("sky-arena")
        val section = venue.sections.first { it.tier == SectionTier.LOWER }
        val seat = Tickets.seatOf(venue, "${section.id}-2-3")!!
        assertEquals(section.id, seat.section)
        assertEquals(2, seat.row)
        assertEquals(3, seat.number)
        assertEquals(Tickets.gateFor(venue, section)!!.id, seat.gateId)
        assertNull(Tickets.seatOf(venue, "nope-1-1"))
    }

    private fun <T> assertNotNull(value: T?): T {
        org.junit.Assert.assertNotNull(value)
        return value!!
    }
}
