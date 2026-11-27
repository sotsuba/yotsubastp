package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.booking.HoldResult
import io.github.sotsuba.yotsubastp.booking.HoldRules
import io.github.sotsuba.yotsubastp.booking.PendingHold
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.TicketType
import io.github.sotsuba.yotsubastp.selection.FilterState
import io.github.sotsuba.yotsubastp.selection.PriceRange
import io.github.sotsuba.yotsubastp.selection.Rejection
import io.github.sotsuba.yotsubastp.selection.SeatSelection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

/** Result of "Hold seats". */
sealed interface HoldRequest {
    /** Nothing requested: the account already has [owned] tickets and may hold only [allowed] more. */
    data class Refused(val owned: Int, val allowed: Int) : HoldRequest

    /**
     * Request sent: [result] says what was held and lost out of [requested] seats. Every seat held → checkout; none →
     * the lost seats are in the notice ([UiState.lostSeats]); some → [UiState.pendingHold] waits for the user.
     */
    data class Done(val result: HoldResult, val requested: Int) : HoldRequest
}

class StadiumViewModel(
    private val saved: SavedStateHandle,
    data: EventData,
) : ViewModel() {
    private val layout = data.layout

    /** The event's catalog inventory; the live one (holds, other buyers, purchases) arrives through [applyOffers]. */
    val baseOffers: Map<SeatId, SeatOffer> = data.offers

    private val _uiState = MutableStateFlow(
        UiState(
            layout, data.offers, restoreSelection(layout), restoreFilter(), data.purchaseLimit, saved[KEY_LAST_TAPPED],
            lostIds = saved.get<ArrayList<SeatId>>(KEY_LOST).orEmpty(), pendingHold = restorePendingHold(),
        ),
    )
    val uiState: StateFlow<UiState> = _uiState

    /**
     * Toggles selection of an AVAILABLE seat; returns why it was refused (booked, locked, or no more seats allowed:
     * the event's limit minus tickets already bought), or null when it worked. Removing a seat is never refused.
     */
    fun toggle(id: SeatId): Rejection? {
        val state = _uiState.value
        SeatSelection.rejection(state.statuses, id, state.selectedIds, state.seatsAllowed)?.let { return it }
        val selected = SeatSelection.toggled(state.selectedIds, id)
        saved[KEY_LAST_TAPPED] = id
        setState(state.copy(selectedIds = selected, lastTappedId = id))
        return null
    }

    /**
     * New live inventory. Selected seats that are no longer AVAILABLE (another buyer took them) leave the selection,
     * so the sheet never lists a seat that cannot be bought (R11). They join the lost-seat notice, all of them, and are
     * returned so the screen can flash them. Nothing is selected in their place: the notice offers a nearby seat.
     */
    fun applyOffers(offers: Map<SeatId, SeatOffer>): List<SeatId> {
        val state = _uiState.value
        if (offers == state.offers) return emptyList()
        val dropped = state.selectedIds.filter { offers[it]?.status != SeatStatus.AVAILABLE }
        setState(state.copy(offers = offers, selectedIds = state.selectedIds - dropped.toSet(), lostIds = (state.lostIds + dropped).distinct()))
        return dropped
    }

    /** "Pick X instead" on the notice: selects the suggestion for [lostSeat] (if the limit allows) and drops it from the notice. */
    fun pickInstead(lostSeat: SeatId): Rejection? {
        val state = _uiState.value
        val suggestion = state.lostSeats.firstOrNull { it.seatId == lostSeat }?.suggestion ?: return Rejection.UNKNOWN_SEAT
        SeatSelection.rejection(state.statuses, suggestion, state.selectedIds, state.seatsAllowed)?.let { return it }
        setState(state.copy(selectedIds = state.selectedIds + suggestion, lastTappedId = suggestion, lostIds = state.lostIds - lostSeat))
        saved[KEY_LAST_TAPPED] = suggestion
        return null
    }

    fun dismissLost() {
        val state = _uiState.value
        if (state.lostIds.isNotEmpty()) setState(state.copy(lostIds = emptyList()))
    }

    /**
     * "Hold seats" (partial holds, [HoldRules.request]) for [snapshot], the seats selected when the button was tapped;
     * a seat deselected meanwhile is not requested, one taken meanwhile is requested and lost. Refused when that is more
     * than the account may still buy ([UiState.seatsAllowed]). Requested seats leave the selection and
     * the notice now shows this hold's losses only. A partial result waits in [UiState.pendingHold] (held until
     * [expiresAtMs]) for [continueHold] or [abandonHold].
     */
    fun requestHold(snapshot: List<SeatId>, hot: Boolean, random: Random, expiresAtMs: Long): HoldRequest {
        val state = _uiState.value
        val requested = snapshot.filter { it in state.selectedIds || it in state.lostIds }
        if (requested.isEmpty() || requested.size > state.seatsAllowed) return HoldRequest.Refused(state.ownedTickets, state.seatsAllowed)
        val result = HoldRules.request(requested, state.offers, hot, random)
        val lost = result.lost.map { it.seatId }
        val partial = result.held.isNotEmpty() && lost.isNotEmpty()
        setState(
            state.copy(
                selectedIds = state.selectedIds - requested.toSet(),
                lostIds = if (result.held.isEmpty()) lost else emptyList(),
                pendingHold = if (partial) PendingHold(result.held, lost, requested.size, expiresAtMs) else null,
            ),
        )
        return HoldRequest.Done(result, requested.size)
    }

    /**
     * Tickets already bought for this event (from the bookings, also after a purchase). Selected seats beyond the new
     * allowance stay selected (removal is never refused); adding more and holding are refused.
     */
    fun setOwnedTickets(count: Int) {
        val state = _uiState.value
        if (state.ownedTickets != count) _uiState.value = state.copy(ownedTickets = count)
    }

    /** "Continue with N": the pending hold goes to checkout as it is. */
    fun continueHold(): PendingHold? {
        val state = _uiState.value
        val pending = state.pendingHold ?: return null
        setState(state.copy(pendingHold = null))
        return pending
    }

    /**
     * "Back to pick seats": the held seats are selected again (release them in the inventory first, so they are
     * on sale) and the lost ones go to the notice with their suggestions.
     */
    fun abandonHold(): PendingHold? {
        val state = _uiState.value
        val pending = state.pendingHold ?: return null
        setState(state.copy(selectedIds = state.selectedIds + pending.held, lostIds = pending.lost, pendingHold = null))
        return pending
    }

    private fun setState(state: UiState) {
        saved[KEY_SELECTED] = ArrayList(state.selectedIds)
        saved[KEY_LOST] = ArrayList(state.lostIds)
        val pending = state.pendingHold
        saved[KEY_PENDING_HELD] = pending?.let { ArrayList(it.held) }
        saved[KEY_PENDING_LOST] = pending?.let { ArrayList(it.lost) }
        saved[KEY_PENDING_REQUESTED] = pending?.requested
        saved[KEY_PENDING_EXPIRES] = pending?.expiresAtMs
        _uiState.value = state
    }

    /** Filter-only changes below: selection is never touched. */
    /** Legend toggle for a ticket type; selected seats stay full color. */
    fun toggleType(type: TicketType) = updateFilter {
        it.copy(hiddenTypes = if (type in it.hiddenTypes) it.hiddenTypes - type else it.hiddenTypes + type)
    }

    /** Slider: dims seats on sale outside [minVnd]..[maxVnd]. A range that covers every price clears the criterion. */
    fun setPriceRange(minVnd: Int, maxVnd: Int) {
        val bounds = _uiState.value.priceBounds ?: return
        val range = PriceRange(minOf(minVnd, maxVnd), maxOf(minVnd, maxVnd))
        updateFilter { it.copy(priceRange = range.takeUnless { r -> r.covers(bounds) }) }
    }

    /** Price chip ×: drops the price criterion only; the legend's hidden types stay. */
    fun clearPriceRange() = updateFilter { it.copy(priceRange = null) }

    fun clearFilter() = updateFilter { FilterState() }

    private fun updateFilter(change: (FilterState) -> FilterState) {
        val state = _uiState.value
        val filter = change(state.filter)
        if (filter == state.filter) return
        saved[KEY_HIDDEN_TYPES] = ArrayList(filter.hiddenTypes.map { it.name })
        saved[KEY_PRICE_MIN] = filter.priceRange?.minVnd ?: NO_PRICE
        saved[KEY_PRICE_MAX] = filter.priceRange?.maxVnd ?: NO_PRICE
        _uiState.value = state.copy(filter = filter)
    }

    private fun restoreFilter(): FilterState {
        val hiddenTypes = saved.get<ArrayList<String>>(KEY_HIDDEN_TYPES).orEmpty()
        val min = saved.get<Int>(KEY_PRICE_MIN) ?: NO_PRICE
        val max = saved.get<Int>(KEY_PRICE_MAX) ?: NO_PRICE
        return FilterState(
            TicketType.entries.filterTo(HashSet()) { it.name in hiddenTypes },
            if (min != NO_PRICE && max != NO_PRICE && min <= max) PriceRange(min, max) else null,
        )
    }

    private fun restoreSelection(layout: StadiumLayout): Set<SeatId> {
        val known = layout.seats.mapTo(HashSet()) { it.id }
        return saved.get<ArrayList<SeatId>>(KEY_SELECTED).orEmpty().filter { it in known && baseOffers[it]?.status == SeatStatus.AVAILABLE }.toSet()
    }

    private fun restorePendingHold(): PendingHold? {
        val held = saved.get<ArrayList<SeatId>>(KEY_PENDING_HELD) ?: return null
        val lost = saved.get<ArrayList<SeatId>>(KEY_PENDING_LOST) ?: return null
        val requested = saved.get<Int>(KEY_PENDING_REQUESTED) ?: return null
        val expires = saved.get<Long>(KEY_PENDING_EXPIRES) ?: return null
        return PendingHold(held, lost, requested, expires)
    }

    private companion object {
        const val KEY_SELECTED = "selected"
        const val KEY_LOST = "lost"
        const val KEY_PENDING_HELD = "pending_held"
        const val KEY_PENDING_LOST = "pending_lost"
        const val KEY_PENDING_REQUESTED = "pending_requested"
        const val KEY_PENDING_EXPIRES = "pending_expires"
        const val KEY_HIDDEN_TYPES = "filter_hidden_types"
        const val KEY_PRICE_MIN = "filter_price_min"
        const val KEY_PRICE_MAX = "filter_price_max"
        const val KEY_LAST_TAPPED = "last_tapped"
        const val NO_PRICE = -1
    }
}
