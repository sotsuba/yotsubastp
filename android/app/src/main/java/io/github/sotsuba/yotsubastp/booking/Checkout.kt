package io.github.sotsuba.yotsubastp.booking

import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatParts
import kotlin.math.roundToInt

enum class PayMethod { CARD, WALLET, QR }

enum class FormError { NAME_MISSING, EMAIL_INVALID, NOT_AGREED }

/** Checkout form (prototype): name as on the ID card, email for the tickets, payment method (sandbox), consent. */
data class CheckoutForm(
    val name: String = "",
    val email: String = "",
    val method: PayMethod = PayMethod.CARD,
    val agreed: Boolean = false,
) {
    fun errors(): Set<FormError> = buildSet {
        if (name.isBlank()) add(FormError.NAME_MISSING)
        if (!EMAIL.matches(email.trim())) add(FormError.EMAIL_INVALID)
        if (!agreed) add(FormError.NOT_AGREED)
    }

    private companion object {
        /** Same check as the prototype: something@something.something, no spaces. */
        val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    }
}

/** Ticket prices + service fee (rate of the subtotal, rounded to the nearest 1,000 VND like the prototype) = total. */
data class PriceBreakdown(val subtotalVnd: Int, val feeVnd: Int) {
    val totalVnd: Int get() = subtotalVnd + feeVnd

    companion object {
        private const val ROUND_VND = 1_000

        fun of(pricesVnd: List<Int>, feeRate: Float): PriceBreakdown {
            val subtotal = pricesVnd.sum()
            val fee = (subtotal * feeRate.toDouble() / ROUND_VND).roundToInt() * ROUND_VND
            return PriceBreakdown(subtotal, fee)
        }
    }
}

/** Seats of one row of one section, for summaries such as "Section 104 · Row 1 · Seats 5–6". */
data class SeatGroup(val section: String, val row: Int, val numbers: List<Int>) {
    /** Consecutive numbers as a range ("5–7"), otherwise a list ("5, 8"). */
    val numbersText: String
        get() = if (numbers.size > 1 && numbers.zipWithNext().all { (a, b) -> b == a + 1 }) {
            "${numbers.first()}–${numbers.last()}"
        } else {
            numbers.joinToString(", ")
        }

    companion object {
        /** Groups by section and row in first-seen order; numbers sorted. Ids that do not parse are skipped. */
        fun of(seatIds: List<SeatId>): List<SeatGroup> =
            seatIds.mapNotNull(SeatParts::parse)
                .groupBy { it.section to it.row }
                .map { (key, parts) -> SeatGroup(key.first, key.second, parts.map { it.number }.sorted()) }
    }
}

/**
 * One checkout of a [Hold]. Paying is idempotent: the first submit fixes the booking id, so a second tap (or a
 * resubmit after process death) books under the same id, and [Bookings.withBooking] never stores an id twice.
 * A paid checkout is never released; a released one can no longer be paid.
 */
data class CheckoutSession(val hold: Hold, val bookingId: String? = null, val paid: Boolean = false, val released: Boolean = false) {
    fun expired(nowMs: Long): Boolean = hold.secondsLeft(nowMs) == 0

    /** True while the seats are still held and nothing was paid. */
    fun open(nowMs: Long): Boolean = !paid && !released && !expired(nowMs)

    /** Starts payment once: later calls keep the first booking id. No effect once paid, released or expired. */
    fun submit(nowMs: Long, newId: () -> String): CheckoutSession =
        if (bookingId != null || !open(nowMs)) this else copy(bookingId = newId())

    fun completed(): CheckoutSession = if (bookingId == null || released) this else copy(paid = true)

    /** Back or expiry: the seats go back on sale, unless they were paid for. */
    fun release(): CheckoutSession = if (paid) this else copy(released = true)
}

object Bookings {
    /** [bookings] plus [booking], unless a booking with the same id is already there (pay is idempotent). */
    fun withBooking(bookings: List<Booking>, booking: Booking): List<Booking> =
        if (bookings.any { it.id == booking.id }) bookings else bookings + booking
}
