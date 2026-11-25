package io.github.sotsuba.yotsubastp.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeatPartsTest {
    @Test fun parsesPlainAndDashedSectionIds() {
        assertEquals(SeatParts("101", 2, 5), SeatParts.parse("101-2-5"))
        assertEquals(SeatParts("FL-A", 1, 12), SeatParts.parse("FL-A-1-12"))
    }

    @Test fun rejectsIdsThatAreNotSectionRowNumber() {
        assertNull(SeatParts.parse("L-1")) // only two parts: no section left
        assertNull(SeatParts.parse("abc"))
        assertNull(SeatParts.parse("101-x-5"))
        assertNull(SeatParts.parse("-2-5"))
    }
}
