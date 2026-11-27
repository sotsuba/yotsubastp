package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.booking.HoldResult
import io.github.sotsuba.yotsubastp.booking.HoldRules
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

    /** Request sent: [result] says what was held and lost; [suggested] are the nearby seats now selected instead. */
    data class Done(val result: HoldResult, val suggested: List<SeatId>) : HoldRequest
}

class StadiumViewModel(
    private val saved: SavedStateHandle,
    data: EventData,
) : ViewModel() {
    private val layout = data.layout

    /** The event's catalog inventory; the live one (holds, other buyers, purchases) arrives through [applyOffers]. */
    val baseOffers: Map<SeatId, SeatOffer> = data.offers

    private val _uiState = MutableStateFlow(
        UiState(layout, data.offers, restoreSelection(layout), restoreFilter(), data.purchaseLimit, saved[KEY_LAST_TAPPED]),
    )
    val uiState: StateFlow<UiState> = _uiState

    /**
     * Toggles selection of an AVAILABLE seat; returns why it was refused (booked, locked, or the event's purchase
     * limit reached), or null when it worked. Removing a seat is never refused.
     */
    fun toggle(id: SeatId): Rejection? {
        val state = _uiState.value
        SeatSelection.rejection(state.statuses, id, state.selectedIds, state.purchaseLimit)?.let { return it }
        val selected = SeatSelection.toggled(state.selectedIds, id)
        saved[KEY_LAST_TAPPED] = id
        setState(state.copy(selectedIds = selected, lastTappedId = id))
        return null
    }

    /**
     * New live inventory. Selected seats that are no longer AVAILABLE (another buyer took them) leave the selection,
     * so the sheet never lists a seat that cannot be bought (R11); they are returned so the screen can say so.
     */
    fun applyOffers(offers: Map<SeatId, SeatOffer>): List<SeatId> {
        val state = _uiState.value
        if (offers == state.offers) return emptyList()
        val dropped = state.selectedIds.filter { offers[it]?.status != SeatStatus.AVAILABLE }
        setState(state.copy(offers = offers, selectedIds = state.selectedIds - dropped.toSet()))
        return dropped
    }

    /** Selects the nearest free seat to [lostSeat] if the purchase limit allows; returns it, or null. */
    fun selectNearest(lostSeat: SeatId): SeatId? {
        val state = _uiState.value
        if (state.selectedIds.size >= state.purchaseLimit) return null
        val seat = HoldRules.nearestFree(lostSeat, state.offers, state.selectedIds) ?: return null
        setState(state.copy(selectedIds = state.selectedIds + seat, lastTappedId = seat))
        return seat
    }

    /**
     * "Hold seats": requests the selected seats from the simulated server (partial holds, [HoldRules.request]).
     * Refused when the selection exceeds what the account may still buy ([ownedTickets] count against the limit).
     * Held and lost seats leave the selection; if nothing was held, the nearest free seats are selected instead.
     */
    fun requestHold(ownedTickets: Int, hot: Boolean, random: Random): HoldRequest {
        val state = _uiState.value
        val allowed = HoldRules.seatsAllowed(state.purchaseLimit, ownedTickets)
        if (state.selectedIds.isEmpty() || state.selectedIds.size > allowed) return HoldRequest.Refused(ownedTickets, allowed)
        val requested = state.selectedSeats.map { it.id } // layout order
        val result = HoldRules.request(requested, state.offers, hot, random)
        val suggested = if (result.held.isEmpty()) result.lost.mapNotNull { it.suggestion }.take(allowed) else emptyList()
        setState(state.copy(selectedIds = suggested.toSet(), lastTappedId = suggested.firstOrNull()))
        return HoldRequest.Done(result, suggested)
    }

    private fun setState(state: UiState) {
        saved[KEY_SELECTED] = ArrayList(state.selectedIds)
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

    private companion object {
        const val KEY_SELECTED = "selected"
        const val KEY_HIDDEN_TYPES = "filter_hidden_types"
        const val KEY_PRICE_MIN = "filter_price_min"
        const val KEY_PRICE_MAX = "filter_price_max"
        const val KEY_LAST_TAPPED = "last_tapped"
        const val NO_PRICE = -1
    }
}
