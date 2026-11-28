package io.github.sotsuba.yotsubastp.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WaitingRoomTest {
    private val t0 = 1_000_000L
    private val ticket = QueueTicket("ev", joinedAtMs = t0, position = 800, total = 10_000)

    private class MemoryStore : QueueStore {
        val tickets = HashMap<String, QueueTicket>()
        override fun load(eventId: String) = tickets[eventId]
        override fun save(ticket: QueueTicket) { tickets[ticket.eventId] = ticket }
        override fun clear(eventId: String) { tickets.remove(eventId) }
        override fun clear() = tickets.clear()
    }

    @Test
    fun `before sale open counts down whole seconds`() {
        assertEquals(QueuePhase.BeforeOpen(7), WaitingRoom.phaseAt(ticket, t0))
        assertEquals(QueuePhase.BeforeOpen(7), WaitingRoom.phaseAt(ticket, t0 + 1))
        assertEquals(QueuePhase.BeforeOpen(1), WaitingRoom.phaseAt(ticket, ticket.opensAtMs - 1))
    }

    @Test
    fun `sale open starts the device check`() {
        assertEquals(QueuePhase.DeviceCheck, WaitingRoom.phaseAt(ticket, ticket.opensAtMs))
        assertEquals(QueuePhase.DeviceCheck, WaitingRoom.phaseAt(ticket, ticket.drawnAtMs - 1))
    }

    @Test
    fun `after the draw the place moves forward to the front`() {
        assertEquals(QueuePhase.InLine(800, 2, 0f), WaitingRoom.phaseAt(ticket, ticket.drawnAtMs))
        val half = WaitingRoom.phaseAt(ticket, ticket.drawnAtMs + WaitingRoom.LINE_MS / 2) as QueuePhase.InLine
        assertEquals(400, half.position)
        assertEquals(1, half.etaMinutes)
        assertEquals(0.5f, half.progress, 1e-6f)
        val last = WaitingRoom.phaseAt(ticket, ticket.admittedAtMs - 1) as QueuePhase.InLine
        assertEquals(1, last.position)
    }

    @Test
    fun `then the account is admitted`() {
        assertEquals(QueuePhase.Admitted, WaitingRoom.phaseAt(ticket, ticket.admittedAtMs))
        assertEquals(QueuePhase.Admitted, WaitingRoom.phaseAt(ticket, ticket.expiresAtMs + 1))
    }

    @Test
    fun `draw is seeded and stays in the first 3 to 15 percent, at least 40`() {
        assertEquals(WaitingRoom.draw("ev", 18_240, t0, Random(7)), WaitingRoom.draw("ev", 18_240, t0, Random(7)))
        repeat(200) { seed ->
            val p = WaitingRoom.draw("ev", 18_240, t0, Random(seed)).position
            assertTrue("$p", p in 547..2736)
        }
        assertEquals(40, WaitingRoom.draw("ev", 100, t0, Random(1)).position)
        assertEquals(10, WaitingRoom.draw("ev", 10, t0, Random(1)).position) // never behind the whole queue
    }

    @Test
    fun `the place belongs to the account - a recreated screen resumes it`() {
        val store = MemoryStore()
        val first = WaitingRoom.resume(store, "ev", 10_000, t0, Random(1))
        // Rotation or process death: a new screen asks again later, with a different random source.
        val again = WaitingRoom.resume(store, "ev", 10_000, t0 + 9_000, Random(99))
        assertEquals(first, again)
        assertEquals(WaitingRoom.phaseAt(first, t0 + 9_000), WaitingRoom.phaseAt(again, t0 + 9_000))
    }

    @Test
    fun `an expired or cleared place means a new draw`() {
        val store = MemoryStore()
        val first = WaitingRoom.resume(store, "ev", 10_000, t0, Random(1))
        val later = WaitingRoom.resume(store, "ev", 10_000, first.expiresAtMs, Random(1))
        assertEquals(first.expiresAtMs, later.joinedAtMs)
        store.clear("ev")
        assertNull(store.load("ev"))
        assertNotEquals(later, WaitingRoom.resume(store, "ev", 10_000, later.joinedAtMs + 1, Random(2)))
    }

    @Test
    fun `each event has its own place`() {
        val store = MemoryStore()
        val a = WaitingRoom.resume(store, "a", 10_000, t0, Random(1))
        val b = WaitingRoom.resume(store, "b", 10_000, t0 + 500, Random(2))
        assertEquals(a, store.load("a"))
        assertEquals(b, store.load("b"))
    }
}
