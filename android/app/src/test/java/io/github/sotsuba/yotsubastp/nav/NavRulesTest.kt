package io.github.sotsuba.yotsubastp.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavRulesTest {
    private val ids = listOf("ev-a", "ev-b", "ev-featured")

    @Test
    fun `cold start opens the featured event the first time`() {
        assertEquals(Route.SeatMap("ev-featured"), NavRules.start(null, ids, "ev-featured"))
    }

    @Test
    fun `cold start opens the remembered event`() {
        assertEquals(Route.SeatMap("ev-b"), NavRules.start("ev-b", ids, "ev-featured"))
    }

    @Test
    fun `a remembered event that no longer exists falls back to the featured event`() {
        assertEquals(Route.SeatMap("ev-featured"), NavRules.start("ev-gone", ids, "ev-featured"))
    }

    @Test
    fun `events, detail and tickets are pushed on top of the map`() {
        val map = Route.SeatMap("ev-a")
        assertEquals(NavOp.Push(Route.Events), NavRules.open(map, Route.Events))
        assertEquals(NavOp.Push(Route.EventDetail("ev-a")), NavRules.open(map, Route.EventDetail("ev-a")))
        assertEquals(NavOp.Push(Route.Tickets), NavRules.open(map, Route.Tickets))
    }

    @Test
    fun `opening the screen already on top does nothing`() {
        assertEquals(NavOp.None, NavRules.open(Route.Events, Route.Events))
    }

    @Test
    fun `opening a map always resets the stack to it`() {
        assertEquals(NavOp.ResetTo(Route.SeatMap("ev-b")), NavRules.open(Route.Events, Route.SeatMap("ev-b")))
        assertEquals(NavOp.ResetTo(Route.SeatMap("ev-a")), NavRules.open(Route.SeatMap("ev-a"), Route.SeatMap("ev-a")))
    }

    @Test
    fun `after a purchase the stack is cleared to the map and the new pass opens over it`() {
        assertEquals(NavOp.ResetAndPush(Route.SeatMap("ev-a"), Route.Pass("B1", purchased = true)), NavRules.afterPurchase("ev-a", "B1"))
    }

    @Test
    fun `back on the map collapses the sheet first, then exits`() {
        assertEquals(MapBack.COLLAPSE_SHEET, NavRules.backOnMap(sheetExpanded = true))
        assertEquals(MapBack.EXIT, NavRules.backOnMap(sheetExpanded = false))
    }

    @Test
    fun `routes survive encode and decode`() {
        listOf(Route.SeatMap("ev-a"), Route.Events, Route.EventDetail("ev-b"), Route.Tickets, Route.WaitingRoom("ev-c"), Route.Checkout("ev-d", listOf("104-1-5", "FL-A-2-1"), 123_456L), Route.Checkout("ev-e", listOf("104-1-5"), 9L, requested = 4), Route.Pass("BX1"), Route.Pass("BX2", purchased = true)).forEach {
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
    fun `picking the event already on the map returns to it, even with seats selected`() {
        assertEquals(Pick.Go(Route.SeatMap("ev-a")), NavRules.pick("ev-a", hot = false, mapEventId = "ev-a", selectedCount = 2))
        assertEquals(Pick.Go(Route.SeatMap("ev-a")), NavRules.pick("ev-a", hot = true, mapEventId = "ev-a", selectedCount = 1))
    }

    @Test
    fun `switching event without a selection goes straight there`() {
        assertEquals(Pick.Go(Route.SeatMap("ev-b")), NavRules.pick("ev-b", hot = false, mapEventId = "ev-a", selectedCount = 0))
    }

    @Test
    fun `switching event with seats selected asks first`() {
        assertEquals(Pick.Confirm(Route.SeatMap("ev-b")), NavRules.pick("ev-b", hot = false, mapEventId = "ev-a", selectedCount = 2))
    }

    @Test
    fun `hot events go through the waiting room, after the confirmation when needed`() {
        assertEquals(Pick.Go(Route.WaitingRoom("ev-hot")), NavRules.pick("ev-hot", hot = true, mapEventId = "ev-a", selectedCount = 0))
        assertEquals(Pick.Confirm(Route.WaitingRoom("ev-hot")), NavRules.pick("ev-hot", hot = true, mapEventId = "ev-a", selectedCount = 3))
    }

    @Test
    fun `the waiting room is pushed and leaving it opens the map fresh`() {
        assertEquals(NavOp.Push(Route.WaitingRoom("ev-hot")), NavRules.open(Route.Events, Route.WaitingRoom("ev-hot")))
        assertEquals(NavOp.ResetTo(Route.SeatMap("ev-hot")), NavRules.open(Route.WaitingRoom("ev-hot"), Route.SeatMap("ev-hot")))
    }
}
