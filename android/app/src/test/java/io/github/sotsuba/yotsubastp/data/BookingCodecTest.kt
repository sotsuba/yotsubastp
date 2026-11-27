package io.github.sotsuba.yotsubastp.data

import io.github.sotsuba.yotsubastp.booking.Booking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingCodecTest {
    @Test
    fun `bookings survive encode and decode, names with quotes and accents included`() {
        val bookings = listOf(
            Booking("B1", "ev-a", "Nguyễn Văn \"A\" | x", listOf("104-1-5", "104-1-6")),
            Booking("B2", "ev-b", "", listOf("FL-A-2-1")),
        )
        assertEquals(bookings, BookingCodec.decode(BookingCodec.encode(bookings)))
    }

    @Test
    fun `nothing stored or broken data gives no bookings, a broken entry is skipped`() {
        assertTrue(BookingCodec.decode(null).isEmpty())
        assertTrue(BookingCodec.decode("not json").isEmpty())
        val text = """[{"id":"B1","eventId":"ev","holderName":"A","seatIds":["104-1-1"]},{"id":"","eventId":"ev","seatIds":["x"]},{"id":"B3","eventId":"ev","seatIds":[]},7]"""
        assertEquals(listOf(Booking("B1", "ev", "A", listOf("104-1-1"))), BookingCodec.decode(text))
    }
}
