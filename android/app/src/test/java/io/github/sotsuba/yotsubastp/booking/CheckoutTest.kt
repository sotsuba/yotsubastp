package io.github.sotsuba.yotsubastp.booking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutTest {
    private val ok = CheckoutForm(name = "Nguyễn Văn A", email = "a@example.com", agreed = true)

    @Test
    fun `a complete form has no errors`() {
        assertEquals(emptySet<FormError>(), ok.errors())
        assertEquals(emptySet<FormError>(), ok.copy(email = "  a@example.com ").errors())
    }

    @Test
    fun `each missing field is reported`() {
        assertEquals(setOf(FormError.NAME_MISSING, FormError.EMAIL_INVALID, FormError.NOT_AGREED), CheckoutForm().errors())
        assertEquals(setOf(FormError.NAME_MISSING), ok.copy(name = "   ").errors())
        assertEquals(setOf(FormError.NOT_AGREED), ok.copy(agreed = false).errors())
    }

    @Test
    fun `email needs one at sign, a dot in the domain and no spaces`() {
        listOf("a", "a@b", "a@b.", "@b.c", "a b@c.d", "a@b c.d", "a@@b.c").forEach {
            assertEquals(it, setOf(FormError.EMAIL_INVALID), ok.copy(email = it).errors())
        }
        listOf("a@b.c", "first.last@mail.example.vn").forEach { assertTrue(it, ok.copy(email = it).errors().isEmpty()) }
    }

    @Test
    fun `price breakdown adds a 5 percent fee rounded to 1,000 VND`() {
        val one = PriceBreakdown.of(listOf(550_000), 0.05f)
        assertEquals(550_000, one.subtotalVnd)
        assertEquals(28_000, one.feeVnd) // 27,500 rounds up
        assertEquals(578_000, one.totalVnd)
        val two = PriceBreakdown.of(listOf(1_060_000, 780_000), 0.05f)
        assertEquals(1_840_000, two.subtotalVnd)
        assertEquals(92_000, two.feeVnd)
        assertEquals(1_932_000, two.totalVnd)
        assertEquals(0, PriceBreakdown.of(emptyList(), 0.05f).totalVnd)
    }

    @Test
    fun `seat groups by section and row, consecutive numbers as a range`() {
        val groups = SeatGroup.of(listOf("104-1-6", "104-1-5", "FL-A-2-1", "104-1-8", "bad"))
        assertEquals(listOf(SeatGroup("104", 1, listOf(5, 6, 8)), SeatGroup("FL-A", 2, listOf(1))), groups)
        assertEquals("5, 6, 8", groups[0].numbersText)
        assertEquals("1", groups[1].numbersText)
        assertEquals("5–7", SeatGroup("104", 1, listOf(5, 6, 7)).numbersText)
    }

    private val hold = Hold("ev", listOf("104-1-1"), expiresAtMs = 300_000)

    @Test
    fun `paying twice keeps the first booking id`() {
        var ids = 0
        val newId = { "B${++ids}" }
        val first = CheckoutSession(hold).submit(1_000, newId)
        val second = first.submit(2_000, newId)
        assertEquals("B1", second.bookingId)
        assertEquals(1, ids)
        assertTrue(second.completed().paid)
    }

    @Test
    fun `a booking id is stored only once`() {
        val booking = Booking("B1", "ev", "A", listOf("104-1-1"))
        val once = Bookings.withBooking(emptyList(), booking)
        assertEquals(once, Bookings.withBooking(once, booking))
        assertEquals(2, Bookings.withBooking(once, booking.copy(id = "B2")).size)
    }

    @Test
    fun `no payment after expiry or release`() {
        assertNull(CheckoutSession(hold).submit(300_000) { "B1" }.bookingId)
        assertNull(CheckoutSession(hold).release().submit(1_000) { "B1" }.bookingId)
        assertFalse(CheckoutSession(hold).completed().paid) // nothing was submitted
    }

    @Test
    fun `a paid checkout is never released, a released one is never paid`() {
        val paid = CheckoutSession(hold).submit(1_000) { "B1" }.completed()
        assertFalse(paid.release().released)
        val released = CheckoutSession(hold).submit(1_000) { "B1" }.release()
        assertFalse(released.completed().paid)
        assertTrue(CheckoutSession(hold).open(299_999))
        assertFalse(CheckoutSession(hold).open(300_000))
    }
}
