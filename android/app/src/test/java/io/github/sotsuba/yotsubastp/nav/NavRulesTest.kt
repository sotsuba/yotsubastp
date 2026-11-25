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
    fun `after a purchase the stack is cleared to the map`() {
        assertEquals(NavOp.ResetTo(Route.SeatMap("ev-a")), NavRules.afterPurchase("ev-a"))
    }

    @Test
    fun `back on the map collapses the sheet first, then exits`() {
        assertEquals(MapBack.COLLAPSE_SHEET, NavRules.backOnMap(sheetExpanded = true))
        assertEquals(MapBack.EXIT, NavRules.backOnMap(sheetExpanded = false))
    }

    @Test
    fun `routes survive encode and decode`() {
        listOf(Route.SeatMap("ev-a"), Route.Events, Route.EventDetail("ev-b"), Route.Tickets).forEach {
            assertEquals(it, Route.decode(it.encode()))
        }
    }

    @Test
    fun `malformed routes decode to null`() {
        listOf("", "map", "map:", "detail:", "events:x", "nope").forEach { assertNull(it, Route.decode(it)) }
    }
}
