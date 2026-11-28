package io.github.sotsuba.yotsubastp.account

import io.github.sotsuba.yotsubastp.booking.Booking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountTest {
    private val bookings = listOf(
        Booking("B1", "ev-a", listOf("104-1-1")),
        Booking("B2", "ev-a", listOf("104-1-2", "104-1-3")),
        Booking("B3", "ev-b", listOf("FL-A-1-1")),
    )

    @Test fun noTicketsOwnedLeavesTheFullLimit() {
        assertEquals(Allowance(4, 0), Allowance.of("ev-c", 4, bookings))
        assertEquals(4, Allowance.of("ev-c", 4, bookings).remaining)
    }

    @Test fun ticketsOwnedForTheEventCountAcrossBookings() {
        val allowance = Allowance.of("ev-a", 4, bookings)
        assertEquals(3, allowance.owned)
        assertEquals(1, allowance.remaining)
    }

    @Test fun allOwnedOrMoreLeavesNothing() {
        assertEquals(0, Allowance.of("ev-b", 1, bookings).remaining)
        assertEquals(0, Allowance.of("ev-a", 2, bookings).remaining) // 3 owned over a limit of 2
    }

    @Test fun buyingCountsTheNewTicketsAgainstTheLimit() {
        val after = Allowance.of("ev-a", 4, bookings).afterBuying(1)
        assertEquals(Allowance(4, 4), after)
        assertEquals(0, after.remaining)
        assertEquals(Allowance(1, 0), Allowance(1, 0).afterBuying(0))
    }

    @Test fun demoAccountIsVerifiedAndShowsOnlyAMaskedPhone() {
        val account = DemoAccountSource.current()
        assertTrue(account.phoneVerified)
        assertTrue(account.maskedPhone.startsWith("••••"))
        assertFalse(account.maskedPhone.count(Char::isDigit) > 3)
    }
}
