package io.github.sotsuba.yotsubastp.data

import android.content.Context
import io.github.sotsuba.yotsubastp.booking.InventoryChanges
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * The simulated server's view of each event's seats for this app process: the catalog inventory plus seats other
 * buyers took, seats held for this account ([InventoryChanges]) and seats it bought ([BookingRepository]).
 * Takeovers and holds live in memory (a restart starts a fresh simulation); bookings are the user's own data.
 */
object LiveInventory {
    private val changes = MutableStateFlow<Map<String, InventoryChanges>>(emptyMap())

    /** Current seats of [eventId] over its catalog inventory [base]; emits on every change. */
    fun offers(context: Context, eventId: String, base: Map<SeatId, SeatOffer>): Flow<Map<SeatId, SeatOffer>> =
        combine(changes.map { it[eventId] ?: InventoryChanges() }.distinctUntilChanged(), BookingRepository.flow(context)) { ch, _ ->
            withBought(context, eventId, ch).applyTo(base)
        }

    fun snapshot(context: Context, eventId: String, base: Map<SeatId, SeatOffer>): Map<SeatId, SeatOffer> =
        withBought(context, eventId, changes.value[eventId] ?: InventoryChanges()).applyTo(base)

    fun takenByOthers(eventId: String, seats: Collection<SeatId>) = update(eventId) { it.copy(takenByOthers = it.takenByOthers + seats) }

    fun hold(eventId: String, seats: Collection<SeatId>) = update(eventId) { it.copy(heldByMe = it.heldByMe + seats) }

    /** Holds [seats] if each is still on sale or already held by this account; otherwise holds nothing. */
    fun tryHold(context: Context, eventId: String, seats: Collection<SeatId>, base: Map<SeatId, SeatOffer>): Boolean {
        val mine = changes.value[eventId]?.heldByMe.orEmpty()
        val offers = snapshot(context, eventId, base)
        if (seats.any { it !in mine && offers[it]?.status != SeatStatus.AVAILABLE }) return false
        hold(eventId, seats)
        return true
    }

    fun release(eventId: String, seats: Collection<SeatId>) = update(eventId) { it.copy(heldByMe = it.heldByMe - seats.toSet()) }

    private fun update(eventId: String, change: (InventoryChanges) -> InventoryChanges) =
        changes.update { it + (eventId to change(it[eventId] ?: InventoryChanges())) }

    private fun withBought(context: Context, eventId: String, changes: InventoryChanges) =
        changes.copy(boughtByMe = BookingRepository.bookings(context).filter { it.eventId == eventId }.flatMapTo(HashSet()) { it.seatIds })
}
