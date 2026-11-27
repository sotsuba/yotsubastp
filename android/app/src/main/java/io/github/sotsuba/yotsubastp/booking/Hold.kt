package io.github.sotsuba.yotsubastp.booking

import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatParts
import io.github.sotsuba.yotsubastp.model.SeatStatus
import kotlin.math.abs
import kotlin.random.Random

/** Seats the (simulated) server holds for this account until [expiresAtMs] (elapsed-realtime clock), no extension. */
data class Hold(val eventId: String, val seatIds: List<SeatId>, val expiresAtMs: Long) {
    fun secondsLeft(nowMs: Long): Int = ((expiresAtMs - nowMs + 999) / 1000).toInt().coerceAtLeast(0)

    /** In the last minute but not over yet: the moment to warn (T2.23.5); also when the screen first opens in it. */
    fun inLastMinute(nowMs: Long): Boolean = secondsLeft(nowMs) in 1..LAST_MINUTE_SECONDS

    /** Identifies this hold for once-only alerts; the same after rotation or a re-hold after process death. */
    val alertId: String get() = "$eventId@$expiresAtMs"

    companion object {
        const val LAST_MINUTE_SECONDS = 60
    }
}

/** A seat that lost the race, with the nearest free seat to try instead (null when the section has none left). */
data class LostSeat(val seatId: SeatId, val suggestion: SeatId?)

/**
 * A partial hold waiting for the user's decision (T2.18.7): [held] are held until [expiresAtMs], [lost] went to another
 * buyer first, out of [requested] seats asked for. The user continues to checkout with [held] or goes back to pick
 * seats (the held ones are released and selected again).
 */
data class PendingHold(val held: List<SeatId>, val lost: List<SeatId>, val requested: Int, val expiresAtMs: Long)

/** Outcome of one hold request: the seats now held for the account and the ones another buyer got first. */
data class HoldResult(val held: List<SeatId>, val lost: List<LostSeat>)

/**
 * Hold requests against the simulated server. Each seat is requested on its own (user, 2026-11-27: partial holds):
 * a seat that is no longer AVAILABLE, or that loses a simulated race, is lost; the others are held.
 */
object HoldRules {
    /** Chance that another buyer gets a still-free seat first (prototype: 20% on hot events, 3% otherwise). */
    const val CONFLICT_HOT = 0.2
    const val CONFLICT_NORMAL = 0.03

    fun request(selected: List<SeatId>, offers: Map<SeatId, SeatOffer>, hot: Boolean, random: Random): HoldResult {
        val chance = if (hot) CONFLICT_HOT else CONFLICT_NORMAL
        val held = ArrayList<SeatId>()
        val lostIds = ArrayList<SeatId>()
        for (id in selected) {
            val free = offers[id]?.status == SeatStatus.AVAILABLE
            if (free && random.nextDouble() >= chance) held += id else lostIds += id
        }
        // A suggestion is never a seat being held now, one still selected, or one already suggested.
        val taken = HashSet(selected)
        val lost = lostIds.map { id ->
            LostSeat(id, nearestFree(id, offers, taken)?.also { taken += it })
        }
        return HoldResult(held, lost)
    }

    /**
     * Nearest AVAILABLE seat to [seatId] (prototype `suggest`): same row of the same section by seat number first,
     * then the same section by closest price (then row, then number). Null when the section has nothing free.
     */
    fun nearestFree(seatId: SeatId, offers: Map<SeatId, SeatOffer>, exclude: Set<SeatId> = emptySet()): SeatId? {
        val from = SeatParts.parse(seatId) ?: return null
        val price = offers[seatId]?.priceVnd ?: 0
        val candidates = offers.entries
            .filter { (id, offer) -> offer.status == SeatStatus.AVAILABLE && id != seatId && id !in exclude }
            .mapNotNull { (id, offer) -> SeatParts.parse(id)?.takeIf { it.section == from.section }?.let { Triple(id, it, offer) } }
        candidates.filter { it.second.row == from.row }.minWithOrNull(compareBy({ abs(it.second.number - from.number) }, { it.second.number }))
            ?.let { return it.first }
        return candidates.minWithOrNull(
            compareBy({ abs(it.third.priceVnd - price) }, { abs(it.second.row - from.row) }, { abs(it.second.number - from.number) }, { it.first }),
        )?.first
    }

    /** How many more seats this account may hold for an event: the event's limit minus tickets it already bought. */
    fun seatsAllowed(purchaseLimit: Int, ownedTickets: Int): Int = (purchaseLimit - ownedTickets).coerceAtLeast(0)
}

/**
 * Other buyers on a hot event (simulated, prototype `liveTick`): every tick they take one seat, sometimes two, from the
 * seats still on sale, but never below [FLOOR_SHARE] of the seats on sale at the start, so a demo never sells out.
 */
object OtherBuyers {
    const val TICK_MS = 1_600L
    const val SECOND_SEAT_CHANCE = 0.4
    const val FLOOR_SHARE = 0.3

    fun take(available: List<SeatId>, initiallyAvailable: Int, random: Random): List<SeatId> {
        val floor = (initiallyAvailable * FLOOR_SHARE).toInt()
        val room = available.size - floor
        if (room <= 0) return emptyList()
        val count = minOf(room, if (random.nextDouble() < SECOND_SEAT_CHANCE) 2 else 1)
        return available.shuffled(random).take(count)
    }
}

/**
 * This session's changes to an event's inventory on top of the catalog's: seats other buyers took, seats held for
 * this account and seats it bought. Held and taken seats show as LOCKED, bought ones as BOOKED; type and price stay.
 */
data class InventoryChanges(
    val takenByOthers: Set<SeatId> = emptySet(),
    val heldByMe: Set<SeatId> = emptySet(),
    val boughtByMe: Set<SeatId> = emptySet(),
) {
    fun applyTo(base: Map<SeatId, SeatOffer>): Map<SeatId, SeatOffer> {
        if (takenByOthers.isEmpty() && heldByMe.isEmpty() && boughtByMe.isEmpty()) return base
        return base.mapValues { (id, offer) ->
            when (id) {
                in boughtByMe -> offer.copy(status = SeatStatus.BOOKED)
                in heldByMe, in takenByOthers -> offer.copy(status = SeatStatus.LOCKED)
                else -> offer
            }
        }
    }
}
