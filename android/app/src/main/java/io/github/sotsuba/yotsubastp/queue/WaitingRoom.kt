package io.github.sotsuba.yotsubastp.queue

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * One account's place in an event's virtual waiting room (simulated, like the prototype's queue screen).
 * Everything follows from the join time and the drawn [position], so the phase at any moment is a pure function
 * ([WaitingRoom.phaseAt]) and the place survives rotation, recreation and process death once the ticket is stored.
 * Times are wall-clock milliseconds.
 */
data class QueueTicket(val eventId: String, val joinedAtMs: Long, val position: Int, val total: Int) {
    val opensAtMs: Long get() = joinedAtMs + WaitingRoom.OPEN_DELAY_MS
    val drawnAtMs: Long get() = opensAtMs + WaitingRoom.DEVICE_CHECK_MS
    val admittedAtMs: Long get() = drawnAtMs + WaitingRoom.LINE_MS

    /** After this the turn is over: the account must queue again. */
    val expiresAtMs: Long get() = admittedAtMs + WaitingRoom.TURN_MS
}

sealed interface QueuePhase {
    /** Sale has not opened: everyone who joins now is in the draw. */
    data class BeforeOpen(val secondsLeft: Int) : QueuePhase

    /** Sale opened: automatic device check before the draw. */
    data object DeviceCheck : QueuePhase

    /** Drawn: [position] in line (1 = next), about [etaMinutes] to wait; [progress] 0..1 from the draw to the turn. */
    data class InLine(val position: Int, val etaMinutes: Int, val progress: Float) : QueuePhase

    /** The account's turn: it may pick seats until the ticket expires. */
    data object Admitted : QueuePhase
}

/** Where tickets live: per account and event, not per screen. */
interface QueueStore {
    fun load(eventId: String): QueueTicket?
    fun save(ticket: QueueTicket)
    fun clear(eventId: String)

    /** Forgets every place (demo reset, T2.27.4). */
    fun clear()
}

object WaitingRoom {
    const val OPEN_DELAY_MS = 7_000L
    const val DEVICE_CHECK_MS = 1_400L
    const val LINE_MS = 11_000L
    const val TURN_MS = 10 * 60_000L
    const val ADMITTED_PER_MINUTE = 400
    const val MIN_POSITION = 40
    const val DEFAULT_QUEUE = 5_000 // an event without a queue size in the catalog

    /** Random draw at sale open (prototype): a place in the first 3–15% of [total], at least [MIN_POSITION]. */
    fun draw(eventId: String, total: Int, joinedAtMs: Long, random: Random): QueueTicket {
        val size = total.coerceAtLeast(1)
        val position = (size * (0.03 + random.nextDouble() * 0.12)).roundToInt().coerceAtLeast(MIN_POSITION).coerceIn(1, size)
        return QueueTicket(eventId, joinedAtMs, position, size)
    }

    /** The account's live ticket for [eventId], or a new one (joined at [nowMs]) when none is stored or it expired. */
    fun resume(store: QueueStore, eventId: String, total: Int, nowMs: Long, random: Random): QueueTicket =
        store.load(eventId)?.takeIf { nowMs in it.joinedAtMs until it.expiresAtMs }
            ?: draw(eventId, total, nowMs, random).also(store::save)

    fun phaseAt(ticket: QueueTicket, nowMs: Long): QueuePhase = when {
        nowMs < ticket.opensAtMs -> QueuePhase.BeforeOpen(ceil((ticket.opensAtMs - nowMs) / 1000.0).toInt())
        nowMs < ticket.drawnAtMs -> QueuePhase.DeviceCheck
        nowMs < ticket.admittedAtMs -> {
            val progress = (nowMs - ticket.drawnAtMs).toFloat() / LINE_MS
            val position = (ticket.position * (1 - progress)).roundToInt().coerceAtLeast(1)
            QueuePhase.InLine(position, ceil(position.toDouble() / ADMITTED_PER_MINUTE).toInt(), progress)
        }
        else -> QueuePhase.Admitted
    }
}
