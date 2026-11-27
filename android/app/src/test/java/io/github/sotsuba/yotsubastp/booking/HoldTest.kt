package io.github.sotsuba.yotsubastp.booking

import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.TicketType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HoldTest {
    private fun free(price: Int = 500_000) = SeatOffer(SeatStatus.AVAILABLE, TicketType.STANDARD, price)
    private val booked = SeatOffer(SeatStatus.BOOKED)

    /** Section 104: row 1 seats 1..6, row 2 seats 1..3 (pricier); section FL-A row 1 seats 1..2. */
    private val offers = buildMap {
        (1..6).forEach { put("104-1-$it", free()) }
        (1..3).forEach { put("104-2-$it", free(900_000)) }
        (1..2).forEach { put("FL-A-1-$it", free(2_000_000)) }
    }

    /** Random whose doubles are always [value]: 0.99 never loses a race, 0.0 always loses it. */
    private fun fixed(value: Double) = object : Random() {
        override fun nextBits(bitCount: Int) = 0
        override fun nextDouble() = value
    }

    @Test
    fun `free seats that win the race are held`() {
        val result = HoldRules.request(listOf("104-1-2", "104-1-3"), offers, hot = true, random = fixed(0.99))
        assertEquals(listOf("104-1-2", "104-1-3"), result.held)
        assertTrue(result.lost.isEmpty())
    }

    @Test
    fun `a seat no longer on sale is lost even with luck, the others are still held`() {
        val now = offers + ("104-1-3" to booked)
        val result = HoldRules.request(listOf("104-1-2", "104-1-3"), now, hot = false, random = fixed(0.99))
        assertEquals(listOf("104-1-2"), result.held)
        assertEquals(listOf("104-1-3"), result.lost.map { it.seatId })
    }

    @Test
    fun `a lost race suggests the nearest free seat in the same row, never a requested one`() {
        val result = HoldRules.request(listOf("104-1-3", "104-1-4"), offers, hot = true, random = fixed(0.0))
        assertTrue(result.held.isEmpty())
        // 3 → 2 (4 is requested too), then 4 → 5 (2 is already suggested)
        assertEquals(listOf(LostSeat("104-1-3", "104-1-2"), LostSeat("104-1-4", "104-1-5")), result.lost)
    }

    @Test
    fun `conflict chance is higher on hot events`() {
        val hot = HoldRules.request(listOf("104-1-1"), offers, hot = true, random = fixed(0.1))
        val normal = HoldRules.request(listOf("104-1-1"), offers, hot = false, random = fixed(0.1))
        assertTrue(hot.held.isEmpty())
        assertEquals(listOf("104-1-1"), normal.held)
    }

    @Test
    fun `nearest free seat - same row first, then same section by price, never another section`() {
        val rowGone = offers.mapValues { (id, o) -> if (id.startsWith("104-1-") && id != "104-1-6") booked else o }
        assertEquals("104-1-6", HoldRules.nearestFree("104-1-1", rowGone))
        val rowFull = offers.mapValues { (id, o) -> if (id.startsWith("104-1-")) booked else o }
        assertEquals("104-2-1", HoldRules.nearestFree("104-1-1", rowFull))
        val sectionFull = offers.mapValues { (id, o) -> if (id.startsWith("104-")) booked else o }
        assertNull(HoldRules.nearestFree("104-1-1", sectionFull))
        assertEquals("FL-A-1-1", HoldRules.nearestFree("FL-A-1-2", offers))
    }

    @Test
    fun `seats allowed subtract tickets already bought`() {
        assertEquals(4, HoldRules.seatsAllowed(4, 0))
        assertEquals(3, HoldRules.seatsAllowed(4, 1))
        assertEquals(0, HoldRules.seatsAllowed(1, 1))
        assertEquals(0, HoldRules.seatsAllowed(1, 3))
    }

    @Test
    fun `hold countdown in whole seconds, never negative`() {
        val hold = Hold("ev", listOf("104-1-1"), expiresAtMs = 300_000)
        assertEquals(300, hold.secondsLeft(0))
        assertEquals(1, hold.secondsLeft(299_001))
        assertEquals(0, hold.secondsLeft(300_000))
        assertEquals(0, hold.secondsLeft(400_000))
    }

    @Test
    fun `other buyers take one or two seats and stop at the floor`() {
        val available = (1..10).map { "104-1-$it" }
        assertEquals(1, OtherBuyers.take(available, initiallyAvailable = 10, random = fixed(0.9)).size)
        assertEquals(2, OtherBuyers.take(available, initiallyAvailable = 10, random = fixed(0.1)).size)
        assertTrue(OtherBuyers.take(available.take(3), initiallyAvailable = 10, random = fixed(0.1)).isEmpty())
        assertEquals(1, OtherBuyers.take(available.take(4), initiallyAvailable = 10, random = fixed(0.1)).size)
        val seeded = OtherBuyers.take(available, 10, Random(5))
        assertEquals(seeded, OtherBuyers.take(available, 10, Random(5)))
        assertTrue(seeded.all { it in available })
    }

    @Test
    fun `inventory changes lock held and taken seats and book bought ones, keeping type and price`() {
        val changes = InventoryChanges(takenByOthers = setOf("104-1-1"), heldByMe = setOf("104-1-2"), boughtByMe = setOf("104-2-1"))
        val result = changes.applyTo(offers)
        assertEquals(SeatStatus.LOCKED, result.getValue("104-1-1").status)
        assertEquals(SeatStatus.LOCKED, result.getValue("104-1-2").status)
        assertEquals(SeatStatus.BOOKED, result.getValue("104-2-1").status)
        assertEquals(900_000, result.getValue("104-2-1").priceVnd)
        assertEquals(SeatStatus.AVAILABLE, result.getValue("104-1-3").status)
        assertSame(offers, InventoryChanges().applyTo(offers))
    }

    @Test
    fun `the last minute starts at 60 seconds left and ends when the hold runs out`() {
        val hold = Hold("ev", listOf("104-1-1"), expiresAtMs = 300_000)
        assertFalse(hold.inLastMinute(239_000)) // 61 s left
        assertTrue(hold.inLastMinute(240_000)) // 60 s
        assertTrue(hold.inLastMinute(299_001)) // 1 s
        assertFalse(hold.inLastMinute(300_000)) // over: the expiry dialog, not a warning
        assertEquals("ev@300000", hold.alertId)
    }
}
