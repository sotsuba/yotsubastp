package io.github.sotsuba.yotsubastp.selection

import io.github.sotsuba.yotsubastp.fixtures.TinyLayout
import io.github.sotsuba.yotsubastp.model.SeatStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterStateTest {
    private val seats = TinyLayout.layout().seats // left: L-1..L-6, right: R-1..R-6
    private fun FilterState.labels(status: SeatStatus = SeatStatus.AVAILABLE) =
        seats.filter { matches(it, status) }.map { it.label }

    @Test fun hiddenStatusMissesOnlyThatStatus() {
        val f = FilterState(hiddenStatuses = setOf(SeatStatus.BOOKED))
        assertFalse(f.isEmpty)
        assertTrue(f.labels(SeatStatus.BOOKED).isEmpty())
        assertEquals(12, f.labels(SeatStatus.AVAILABLE).size)
        assertEquals(12, f.labels(SeatStatus.LOCKED).size)
    }

    @Test fun hiddenStatusCombinesWithZoneAndQuery() {
        val f = FilterState(zoneId = "left", query = "-1", hiddenStatuses = setOf(SeatStatus.LOCKED))
        assertEquals(listOf("L-1"), f.labels(SeatStatus.AVAILABLE))
        assertTrue(f.labels(SeatStatus.LOCKED).isEmpty())
    }

    @Test fun emptyFilterMatchesEverySeat() {
        assertTrue(FilterState().isEmpty)
        assertEquals(12, FilterState().labels().size)
    }

    @Test fun zoneMatchesOnlyThatZone() {
        assertEquals(listOf("L-1", "L-2", "L-3", "L-4", "L-5", "L-6"), FilterState(zoneId = "left").labels())
    }

    @Test fun queryMatchesLabelCaseInsensitively() {
        assertEquals(listOf("R-1"), FilterState(query = "r-1").labels())
        assertEquals(listOf("L-1", "R-1"), FilterState(query = "-1").labels())
    }

    @Test fun queryIsTrimmedAndBlankQueryMatchesAll() {
        assertEquals(listOf("R-1"), FilterState(query = "  R-1 ").labels())
        assertEquals(12, FilterState(query = "   ").labels().size)
        assertTrue(FilterState(query = "   ").isEmpty)
    }

    @Test fun zoneAndQueryBothMustMatch() {
        assertEquals(listOf("L-1"), FilterState(zoneId = "left", query = "-1").labels())
        assertTrue(FilterState(zoneId = "left", query = "R-").labels().isEmpty())
    }

    @Test fun nothingMatchesUnknownZoneOrQuery() {
        assertTrue(FilterState(zoneId = "nope").labels().isEmpty())
        assertTrue(FilterState(query = "zzz").labels().isEmpty())
        assertFalse(FilterState(zoneId = "nope").isEmpty)
    }
}
