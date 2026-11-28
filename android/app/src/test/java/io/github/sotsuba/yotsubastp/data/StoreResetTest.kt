package io.github.sotsuba.yotsubastp.data

import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.fixtures.MemoryPrefs
import io.github.sotsuba.yotsubastp.queue.QueueTicket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Demo reset (T2.27.4): each store forgets everything on clear() and keeps working afterwards. */
class StoreResetTest {
    @Test fun bookingStoreClearsBookingsAndRemovesTheDemoTicketForGood() {
        val store = BookingStore(MemoryPrefs())
        store.add(Booking("B1", "ev-a", listOf("104-1-1")))
        store.add(Booking("B2", "ev-b", listOf("FL-A-1-1", "FL-A-1-2")))
        assertEquals(2, store.stored().size)
        assertFalse(store.seedRemoved)

        store.clear()

        assertEquals(emptyList<Booking>(), store.stored())
        assertTrue(store.seedRemoved)
        store.add(Booking("B3", "ev-a", listOf("104-1-2"))) // buying again after a reset
        assertEquals(listOf("B3"), store.stored().map { it.id })
        assertTrue(store.seedRemoved)
    }

    @Test fun queueStoreForgetsEveryPlace() {
        val store = PrefsQueueStore(MemoryPrefs())
        store.save(QueueTicket("ev-a", 1_000L, 12, 5_000))
        store.save(QueueTicket("ev-b", 2_000L, 7, 900))

        store.clear()

        assertNull(store.load("ev-a"))
        assertNull(store.load("ev-b"))
        store.save(QueueTicket("ev-a", 3_000L, 4, 100))
        assertEquals(QueueTicket("ev-a", 3_000L, 4, 100), store.load("ev-a"))
    }

    @Test fun alertMarksForgetEveryFiredAlert() {
        val marks = PrefsAlertMarks(MemoryPrefs())
        marks.add("TURN:ev-a@1000")
        marks.add("HOLD_LAST_MINUTE:h1")

        marks.clear()

        assertFalse(marks.has("TURN:ev-a@1000"))
        assertFalse(marks.has("HOLD_LAST_MINUTE:h1"))
    }
}
