package io.github.sotsuba.yotsubastp.selection

import org.junit.Assert.assertEquals
import org.junit.Test

class TapFeedbackTest {
    @Test
    fun `a toggle that worked confirms, a refused one rejects, a tap on no seat is silent`() {
        assertEquals(TapFeedback.CONFIRM, TapFeedback.of(null))
        listOf(Rejection.BOOKED, Rejection.LOCKED, Rejection.LIMIT_REACHED).forEach { assertEquals(TapFeedback.REJECT, TapFeedback.of(it)) }
        assertEquals(TapFeedback.NONE, TapFeedback.of(Rejection.UNKNOWN_SEAT))
    }
}
