package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.SectionOutline
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Expected values come from the prototype itself: its `V.seat/outline/labelPos` run in node over the same data.json. */
class SectionGeometryTest {
    private val venue = TestCatalog.catalog.venue("sky-arena")
    private fun section(id: String) = venue.sections.first { it.id == id }
    private val tol = 0.01f

    private fun assertSeat(id: String, row: Int, n: Int, x: Float, y: Float) {
        val c = SectionGeometry.seatCenter(venue, section(id), row, n)
        assertEquals("$id/$row/$n x", x, c.x, tol)
        assertEquals("$id/$row/$n y", y, c.y, tol)
    }

    @Test fun gridSeatsMatchPrototype() {
        assertSeat("FL-A", 1, 1, 330f, 150f)
        assertSeat("FL-B", 3, 6, 545f, 186f)
        assertSeat("FL-C", 2, 3, 616f, 168f)
    }

    @Test fun arcSeatsMatchPrototype() {
        assertSeat("101", 1, 1, 256.586f, 226.831f)
        assertSeat("101", 3, 5, 196.059f, 170.989f)
        assertSeat("104", 2, 3, 500f, 400f) // middle section, middle seat: straight below the center
        assertSeat("205", 2, 3, 499.965f, 510f)
        assertSeat("209", 2, 5, 878.858f, 238.322f)
    }

    @Test fun seatsOfARowAreSeatGapApartAlongTheArc() {
        val s = section("101")
        val a = SectionGeometry.seatCenter(venue, s, 2, 2)
        val b = SectionGeometry.seatCenter(venue, s, 2, 3)
        val chord = kotlin.math.hypot(a.x - b.x, a.y - b.y)
        assertEquals(18f, chord, 0.1f) // seatGap 18, small angle: chord ≈ arc
    }

    @Test fun gridOutlineMatchesPrototypePath() {
        val o = SectionGeometry.outline(venue, section("FL-B")) as SectionOutline.RoundedRect
        assertEquals(WorldRect(445f, 140f, 555f, 196f), o.rect)
        assertEquals(8f, o.radius, 0f)
    }

    @Test fun arcOutlineMatchesPrototypePath() {
        val o = SectionGeometry.outline(venue, section("101")) as SectionOutline.ArcBand
        assertEquals(WorldPoint(500f, 110f), o.center)
        assertEquals(-83f, o.startDeg, 0f)
        assertEquals(-61f, o.endDeg, 0f)
        assertEquals(261f, o.innerRadius, 0f)
        assertEquals(319f, o.outerRadius, 0f)
        val upper = SectionGeometry.outline(venue, section("205")) as SectionOutline.ArcBand
        assertEquals(371f, upper.innerRadius, 0f)
        assertEquals(409f, upper.outerRadius, 0f)
    }

    @Test fun labelPositionsMatchPrototype() {
        assertEquals(WorldPoint(500f, 212f), SectionGeometry.labelPos(venue, section("FL-B")))
        val l101 = SectionGeometry.labelPos(venue, section("101"))
        assertEquals(180.445f, l101.x, tol)
        assertEquals(213.83f, l101.y, tol)
        val l205 = SectionGeometry.labelPos(venue, section("205"))
        assertEquals(499.963f, l205.x, tol)
        assertEquals(536f, l205.y, tol)
    }

    @Test fun rowAndSeatOutOfRangeAreRejected() {
        val s = section("101")
        assertTrue(runCatching { SectionGeometry.seatCenter(venue, s, 0, 1) }.isFailure)
        assertTrue(runCatching { SectionGeometry.seatCenter(venue, s, 1, s.rowSeats[0] + 1) }.isFailure)
        assertTrue(runCatching { SectionGeometry.seatCenter(venue, s, s.rowSeats.size + 1, 1) }.isFailure)
    }
}
