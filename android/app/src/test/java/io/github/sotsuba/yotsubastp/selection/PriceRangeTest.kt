package io.github.sotsuba.yotsubastp.selection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceRangeTest {
    @Test fun enclosingRoundsOutToFiftyThousandSteps() {
        assertEquals(PriceRange(150_000, 1_000_000), PriceRange.enclosing(listOf(1_000_000, 150_000, 320_000)))
        assertEquals(PriceRange(300_000, 350_000), PriceRange.enclosing(listOf(300_000, 310_000)))
        assertEquals(PriceRange(250_000, 300_000), PriceRange.enclosing(listOf(250_000)))
    }

    @Test fun enclosingIsAtLeastOneStepWideAndNullWhenEmpty() {
        val r = PriceRange.enclosing(listOf(300_000))!!
        assertEquals(PriceRange.STEP_VND, r.maxVnd - r.minVnd)
        assertNull(PriceRange.enclosing(emptyList()))
    }

    @Test fun containsAndCovers() {
        val r = PriceRange(100_000, 200_000)
        assertTrue(100_000 in r && 200_000 in r)
        assertFalse(99_999 in r || 200_001 in r)
        assertTrue(r.covers(PriceRange(100_000, 200_000)))
        assertFalse(r.covers(PriceRange(100_000, 250_000)))
    }
}
