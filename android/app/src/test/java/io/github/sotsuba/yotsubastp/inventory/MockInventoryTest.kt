package io.github.sotsuba.yotsubastp.inventory

import io.github.sotsuba.yotsubastp.geometry.DefaultStadium
import io.github.sotsuba.yotsubastp.geometry.TinyLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MockInventoryTest {
    private val layout = DefaultStadium.layout()

    @Test
    fun sameSeedGivesSameMap() =
        assertEquals(MockInventory(layout, 7), MockInventory(layout, 7))

    @Test
    fun differentSeedGivesDifferentMap() =
        assertNotEquals(MockInventory(layout, 1), MockInventory(layout, 2))

    @Test
    fun coversEverySeatOfAnyLayout() {
        assertEquals(layout.seats.map { it.id }.toSet(), MockInventory(layout).keys)
        val tiny = TinyLayout.layout()
        assertEquals(tiny.seats.map { it.id }.toSet(), MockInventory(tiny).keys)
    }

    @Test
    fun ratiosAreRoughlyAsDecided() {
        val counts = MockInventory(layout).values.groupingBy { it }.eachCount()
        val total = layout.seats.size.toDouble()
        val booked = (counts[SeatStatus.BOOKED] ?: 0) / total
        val locked = (counts[SeatStatus.LOCKED] ?: 0) / total
        assertTrue("booked=$booked", booked in 0.18..0.32)
        assertTrue("locked=$locked", locked in 0.02..0.09)
    }
}
