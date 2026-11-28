package io.github.sotsuba.yotsubastp.account

import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.HoldRules

/**
 * The signed-in buyer as the app sees it (M2.27). Holds no personal data: the phone is masked before it reaches the
 * client. Real accounts come in Phase 04 (ADR 046) behind the same [AccountSource].
 */
data class Account(val id: String, val displayName: String, val maskedPhone: String, val phoneVerified: Boolean)

/** Where the current account comes from: built-in demo data now, the server in Phase 04. */
fun interface AccountSource {
    fun current(): Account
}

/** The one built-in demo account: no sign-in, nothing entered or stored. */
object DemoAccountSource : AccountSource {
    val ACCOUNT = Account(id = "demo", displayName = "Demo buyer", maskedPhone = "•••• 123", phoneVerified = true)

    override fun current(): Account = ACCOUNT
}

/** How many tickets the account may still buy for one event: its [limit] minus the tickets it already [owned]. */
data class Allowance(val limit: Int, val owned: Int) {
    val remaining: Int get() = HoldRules.seatsAllowed(limit, owned)

    /** The allowance once [seats] more tickets are bought (checkout shows the count after paying, e.g. "3/4"). */
    fun afterBuying(seats: Int): Allowance = copy(owned = owned + seats)

    companion object {
        /** Tickets already bought for [eventId] across all bookings count against the event's [limit]. */
        fun of(eventId: String, limit: Int, bookings: List<Booking>): Allowance =
            Allowance(limit, bookings.filter { it.eventId == eventId }.sumOf { it.seatIds.size })
    }
}
