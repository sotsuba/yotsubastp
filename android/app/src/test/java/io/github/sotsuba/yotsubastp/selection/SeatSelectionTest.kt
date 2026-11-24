package io.github.sotsuba.yotsubastp.selection

import io.github.sotsuba.yotsubastp.model.SeatStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeatSelectionTest {
    private val statuses = mapOf("a" to SeatStatus.AVAILABLE, "b" to SeatStatus.BOOKED, "l" to SeatStatus.LOCKED)

    @Test fun onlyAvailableSeatsAreAccepted() {
        assertNull(SeatSelection.rejection(statuses, "a"))
        assertEquals(Rejection.BOOKED, SeatSelection.rejection(statuses, "b"))
        assertEquals(Rejection.LOCKED, SeatSelection.rejection(statuses, "l"))
        assertEquals(Rejection.UNKNOWN_SEAT, SeatSelection.rejection(statuses, "x"))
    }

    @Test fun toggledAddsThenRemovesAndLeavesOthers() {
        val once = SeatSelection.toggled(setOf("z"), "a")
        assertEquals(setOf("z", "a"), once)
        assertEquals(setOf("z"), SeatSelection.toggled(once, "a"))
    }
}
