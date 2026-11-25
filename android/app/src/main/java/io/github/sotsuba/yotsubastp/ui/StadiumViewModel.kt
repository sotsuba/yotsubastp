package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.TicketType
import io.github.sotsuba.yotsubastp.selection.FilterState
import io.github.sotsuba.yotsubastp.selection.PriceRange
import io.github.sotsuba.yotsubastp.selection.Rejection
import io.github.sotsuba.yotsubastp.selection.SeatSelection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class StadiumViewModel(
    private val saved: SavedStateHandle,
    data: EventData,
) : ViewModel() {
    private val layout = data.layout
    private val statuses = data.offers.mapValues { it.value.status }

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
        SeatSelection.rejection(statuses, id, state.selectedIds, state.purchaseLimit)?.let { return it }
        val selected = SeatSelection.toggled(state.selectedIds, id)
        saved[KEY_SELECTED] = ArrayList(selected)
        saved[KEY_LAST_TAPPED] = id
        _uiState.value = state.copy(selectedIds = selected, lastTappedId = id)
        return null
    }

    /** Filter-only changes below: selection is never touched. */
    /** Legend toggle: hides (dims) or shows seats with [status]. Selected seats stay full color. */
    fun toggleStatus(status: SeatStatus) = updateFilter {
        it.copy(hiddenStatuses = if (status in it.hiddenStatuses) it.hiddenStatuses - status else it.hiddenStatuses + status)
    }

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
        saved[KEY_HIDDEN] = ArrayList(filter.hiddenStatuses.map { it.name })
        saved[KEY_HIDDEN_TYPES] = ArrayList(filter.hiddenTypes.map { it.name })
        saved[KEY_PRICE_MIN] = filter.priceRange?.minVnd ?: NO_PRICE
        saved[KEY_PRICE_MAX] = filter.priceRange?.maxVnd ?: NO_PRICE
        _uiState.value = state.copy(filter = filter)
    }

    private fun restoreFilter(): FilterState {
        val hidden = saved.get<ArrayList<String>>(KEY_HIDDEN).orEmpty()
        val hiddenTypes = saved.get<ArrayList<String>>(KEY_HIDDEN_TYPES).orEmpty()
        val min = saved.get<Int>(KEY_PRICE_MIN) ?: NO_PRICE
        val max = saved.get<Int>(KEY_PRICE_MAX) ?: NO_PRICE
        return FilterState(
            SeatStatus.entries.filterTo(HashSet()) { it.name in hidden },
            TicketType.entries.filterTo(HashSet()) { it.name in hiddenTypes },
            if (min != NO_PRICE && max != NO_PRICE && min <= max) PriceRange(min, max) else null,
        )
    }

    private fun restoreSelection(layout: StadiumLayout): Set<SeatId> {
        val known = layout.seats.mapTo(HashSet()) { it.id }
        return saved.get<ArrayList<SeatId>>(KEY_SELECTED).orEmpty().filter { it in known && statuses[it] == SeatStatus.AVAILABLE }.toSet()
    }

    private companion object {
        const val KEY_SELECTED = "selected"
        const val KEY_HIDDEN = "filter_hidden_statuses"
        const val KEY_HIDDEN_TYPES = "filter_hidden_types"
        const val KEY_PRICE_MIN = "filter_price_min"
        const val KEY_PRICE_MAX = "filter_price_max"
        const val KEY_LAST_TAPPED = "last_tapped"
        const val NO_PRICE = -1
    }
}
