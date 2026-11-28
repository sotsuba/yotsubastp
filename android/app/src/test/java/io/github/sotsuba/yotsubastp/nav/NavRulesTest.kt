package io.github.sotsuba.yotsubastp.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavRulesTest {
    @Test
    fun `screens are pushed on top of Events`() {
        assertEquals(NavOp.Push(Route.Tickets), NavRules.open(emptyList(), Route.Tickets))
        assertEquals(NavOp.Push(Route.EventDetail("ev-a")), NavRules.open(listOf(Route.SeatMap("ev-a")), Route.EventDetail("ev-a")))
        assertEquals(NavOp.Push(Route.Tickets), NavRules.open(listOf(Route.SeatMap("ev-a")), Route.Tickets))
    }

    @Test
    fun `opening the screen already on top does nothing`() {
        assertEquals(NavOp.None, NavRules.open(listOf(Route.Tickets), Route.Tickets))
        assertEquals(NavOp.None, NavRules.open(listOf(Route.SeatMap("ev-a")), Route.SeatMap("ev-a")))
    }

    @Test
    fun `opening Events pops to the root`() {
        assertEquals(NavOp.ToRoot, NavRules.open(listOf(Route.SeatMap("ev-a"), Route.Tickets), Route.Events))
        assertEquals(NavOp.ToRoot, NavRules.open(emptyList(), Route.Events))
    }

    @Test
    fun `a map is pushed when no map is open`() {
        assertEquals(NavOp.Push(Route.SeatMap("ev-a")), NavRules.open(emptyList(), Route.SeatMap("ev-a")))
    }

    @Test
    fun `a map already on the stack is popped back to, keeping its selection`() {
        val stack = listOf(Route.SeatMap("ev-a"), Route.EventDetail("ev-a"))
        assertEquals(NavOp.PopTo(Route.SeatMap("ev-a")), NavRules.open(stack, Route.SeatMap("ev-a")))
    }

    @Test
    fun `another map replaces the stack, so there is only ever one map`() {
        val stack = listOf(Route.SeatMap("ev-a"), Route.Tickets)
        assertEquals(NavOp.ResetAndPush(Route.SeatMap("ev-b")), NavRules.open(stack, Route.SeatMap("ev-b")))
    }

    @Test
    fun `after a purchase the stack is cleared to Events and the new pass opens over it`() {
        assertEquals(NavOp.ResetAndPush(Route.Pass("B1", purchased = true)), NavRules.afterPurchase("B1"))
    }

    @Test
    fun `back on the map collapses the sheet first, then leaves the map`() {
        assertEquals(MapBack.COLLAPSE_SHEET, NavRules.backOnMap(sheetExpanded = true))
        assertEquals(MapBack.LEAVE, NavRules.backOnMap(sheetExpanded = false))
    }

    @Test
    fun `routes survive encode and decode`() {
        listOf(Route.SeatMap("ev-a"), Route.Events, Route.EventDetail("ev-b"), Route.Tickets, Route.Account, Route.WaitingRoom("ev-c"), Route.Checkout("ev-d", listOf("104-1-5", "FL-A-2-1"), 123_456L), Route.Checkout("ev-e", listOf("104-1-5"), 9L, requested = 4), Route.Pass("BX1"), Route.Pass("BX2", purchased = true)).forEach {
            assertEquals(it, Route.decode(it.encode()))
        }
    }

    @Test
    fun `a checkout route saved before the requested count existed still decodes`() {
        assertEquals(Route.Checkout("ev", listOf("a", "b"), 5L, requested = 2), Route.decode("checkout:ev|a,b|5"))
    }

    @Test
    fun `malformed routes decode to null`() {
        listOf("", "map", "map:", "detail:", "events:x", "nope", "checkout:ev|a", "checkout:ev||1", "checkout:ev|a|soon", "checkout:ev|a,b|1|1", "checkout:ev|a|1|x", "checkout:ev|a|1|2|3", "pass:", "pass:B1|0", "pass:B1|1|1").forEach { assertNull(it, Route.decode(it)) }
    }

    @Test
    fun `picking an event opens its map, hot events go through the waiting room`() {
        assertEquals(Route.SeatMap("ev-a"), NavRules.pick("ev-a", hot = false))
        assertEquals(Route.WaitingRoom("ev-hot"), NavRules.pick("ev-hot", hot = true))
    }

    @Test
    fun `the waiting room is pushed and the map replaces it`() {
        assertEquals(NavOp.Push(Route.WaitingRoom("ev-hot")), NavRules.open(emptyList(), Route.WaitingRoom("ev-hot")))
        val stack = listOf(Route.EventDetail("ev-hot"), Route.WaitingRoom("ev-hot"))
        assertEquals(NavOp.ReplaceTop(Route.SeatMap("ev-hot")), NavRules.open(stack, Route.SeatMap("ev-hot")))
    }

    @Test
    fun `the waiting room of an event whose map is open pops back to that map`() {
        val stack = listOf(Route.SeatMap("ev-hot"), Route.EventDetail("ev-hot"))
        assertEquals(NavOp.PopTo(Route.SeatMap("ev-hot")), NavRules.open(stack, Route.WaitingRoom("ev-hot")))
    }

    @Test
    fun `detail opened from Events goes on to the seats, and back returns to the detail`() {
        val stack = listOf(Route.EventDetail("ev-a"))
        assertEquals(NavOp.Push(Route.SeatMap("ev-a")), NavRules.open(stack, NavRules.pick("ev-a", hot = false)))
        assertEquals(NavOp.Push(Route.WaitingRoom("ev-hot")), NavRules.open(listOf(Route.EventDetail("ev-hot")), NavRules.pick("ev-hot", hot = true)))
    }
}
