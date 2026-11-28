package io.github.sotsuba.yotsubastp.account

import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.events.EventSummary
import io.github.sotsuba.yotsubastp.model.Event
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountOverviewTest {
    private fun summary(id: String, date: String, limit: Int, seatsLeft: Int) = EventSummary(
        Event(id, id, "", "music", date, "19:00", "sky-arena", "Sky Arena", "Hà Nội", emptyList(), "", false, 0, limit, 0, emptyList()),
        seatsLeft = seatsLeft, totalSeats = 250, owned = false,
    )

    @Test fun listsOnlyEventsOnSaleSoonestFirstWithTheirAllowance() {
        val events = listOf(
            summary("ev-late", "2026-12-20", limit = 4, seatsLeft = 10),
            summary("ev-sold-out", "2026-12-01", limit = 4, seatsLeft = 0),
            summary("ev-soon", "2026-12-05", limit = 1, seatsLeft = 3),
        )
        val bookings = listOf(Booking("B1", "ev-late", listOf("104-1-1", "104-1-2")), Booking("B2", "ev-sold-out", listOf("104-1-3")))

        val rows = AccountOverview.onSale(events, bookings)

        assertEquals(listOf("ev-soon", "ev-late"), rows.map { it.event.id })
        assertEquals(Allowance(limit = 1, owned = 0), rows[0].allowance)
        assertEquals(Allowance(limit = 4, owned = 2), rows[1].allowance)
        assertEquals(2, rows[1].allowance.remaining)
    }
}
