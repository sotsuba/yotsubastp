package io.github.sotsuba.yotsubastp.booking

import io.github.sotsuba.yotsubastp.model.SeatId
import java.util.GregorianCalendar
import java.util.TimeZone

/** One seat of a server reservation with the price the server snapshotted when it held it. */
data class ReservedSeat(val seatId: SeatId, val priceVnd: Int)

/**
 * A reservation as the server reports it (`Reservation` in openapi.yaml). [totalVnd] and [items] are the server's
 * numbers: in server mode the client never computes a price. [expiresAtMs] is the deadline in UTC epoch milliseconds.
 */
data class ServerReservation(
    val reservationId: String,
    val eventId: String,
    val status: String,
    val expiresAtMs: Long,
    val totalVnd: Int,
    val items: List<ReservedSeat>,
) {
    /**
     * The hold shown by the map and checkout screens. Its expiry is on the elapsed-realtime clock: the remaining time
     * is taken against [serverNowMs] (the response's `Date`), so a wrong phone clock does not shift the countdown.
     */
    fun toHold(serverNowMs: Long, elapsedNowMs: Long): Hold =
        Hold(eventId, items.map { it.seatId }, elapsedNowMs + (expiresAtMs - serverNowMs).coerceAtLeast(0))
}

/** What one hold request ended in. [Retryable] is the uncertain case: the server may or may not have held the seats. */
sealed interface HoldOutcome {
    data class Held(val reservation: ServerReservation, val serverNowMs: Long) : HoldOutcome

    /** 409 SEAT_UNAVAILABLE: none of the seats was held; [seatIds] are the requested seats that conflicted. */
    data class SeatsTaken(val seatIds: List<SeatId>) : HoldOutcome

    /** Any other definitive answer (4xx): the same request will not succeed by itself. [code] is the error code. */
    data class Rejected(val status: Int, val code: String) : HoldOutcome

    /** No answer (timeout, lost connection) or a retry-later answer (429, 503, REQUEST_IN_PROGRESS, QUOTA_BUSY). */
    data class Retryable(val retryAfterSeconds: Int?) : HoldOutcome
}

/**
 * One user action "hold these seats": the [key] is its Idempotency-Key, fixed for the action. Retrying it, also after
 * the screen was recreated, sends the same key so the server answers with the same reservation instead of a second one.
 */
data class HoldAction(val key: String, val eventId: String, val seatIds: List<SeatId>) {
    /** The same action again only for the same event and seat set (order does not matter); otherwise a new key. */
    fun forSelection(newEventId: String, seats: Collection<SeatId>, newKey: () -> String): HoldAction =
        if (newEventId == eventId && seats.toSet() == seatIds.toSet()) this else HoldAction(newKey(), newEventId, seats.sorted())
}

/** Supplies the session's access token; null when nobody is signed in (sign-in itself is T4.1c.1). */
fun interface AccessTokenProvider {
    fun accessToken(): String?
}

/** ISO-8601 date-times as the server sends them (`2026-11-29T10:15:30.123456Z` or with an offset) to epoch milliseconds. */
object Iso8601 {
    private val pattern = Regex("""(\d{4})-(\d\d)-(\d\d)T(\d\d):(\d\d):(\d\d)(?:\.(\d+))?(Z|[+-]\d\d:\d\d)""")

    fun parseMs(text: String): Long? {
        val m = pattern.matchEntire(text)?.destructured ?: return null
        val (y, mo, d, h, mi, s, frac, zone) = m
        val cal = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(y.toInt(), mo.toInt() - 1, d.toInt(), h.toInt(), mi.toInt(), s.toInt())
        }
        val millis = frac.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        val offsetMs = if (zone == "Z") 0L else {
            val sign = if (zone[0] == '-') -1 else 1
            sign * (zone.substring(1, 3).toLong() * 60 + zone.substring(4, 6).toLong()) * 60_000
        }
        return cal.timeInMillis + millis - offsetMs
    }
}
