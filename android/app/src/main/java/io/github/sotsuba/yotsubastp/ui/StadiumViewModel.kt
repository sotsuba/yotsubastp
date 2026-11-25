package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.data.mock.DefaultStadium
import io.github.sotsuba.yotsubastp.data.mock.MockInventory
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.ZoneId
import io.github.sotsuba.yotsubastp.selection.FilterState
import io.github.sotsuba.yotsubastp.selection.Rejection
import io.github.sotsuba.yotsubastp.selection.SeatSelection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class StadiumViewModel @JvmOverloads constructor(
    private val saved: SavedStateHandle,
    layout: StadiumLayout = DefaultStadium.layout(),
) : ViewModel() {
    private val statuses = MockInventory(layout)

    private val _uiState = MutableStateFlow(
        UiState(layout, statuses, restoreSelection(layout), restoreFilter(layout)),
    )
    val uiState: StateFlow<UiState> = _uiState

    /** Toggles selection of an AVAILABLE seat; returns why it was refused, or null when it worked. */
    fun toggle(id: SeatId): Rejection? {
        SeatSelection.rejection(statuses, id)?.let { return it }
        val state = _uiState.value
        val selected = SeatSelection.toggled(state.selectedIds, id)
        saved[KEY_SELECTED] = ArrayList(selected)
        _uiState.value = state.copy(selectedIds = selected)
        return null
    }

    /** Filter-only changes: selection is never touched. */
    fun setZone(zoneId: ZoneId?) = updateFilter { it.copy(zoneId = zoneId) }

    fun setQuery(query: String) = updateFilter { it.copy(query = query) }

    fun clearFilter() = updateFilter { FilterState() }

    private fun updateFilter(change: (FilterState) -> FilterState) {
        val state = _uiState.value
        val filter = change(state.filter)
        if (filter == state.filter) return
        saved[KEY_ZONE] = filter.zoneId
        saved[KEY_QUERY] = filter.query
        _uiState.value = state.copy(filter = filter)
    }

    private fun restoreFilter(layout: StadiumLayout): FilterState {
        val zone = saved.get<String>(KEY_ZONE)?.takeIf { z -> layout.zones.any { it.id == z } }
        return FilterState(zone, saved.get<String>(KEY_QUERY).orEmpty())
    }

    private fun restoreSelection(layout: StadiumLayout): Set<SeatId> {
        val known = layout.seats.mapTo(HashSet()) { it.id }
        return saved.get<ArrayList<SeatId>>(KEY_SELECTED).orEmpty().filter { it in known && statuses[it] == SeatStatus.AVAILABLE }.toSet()
    }

    private companion object {
        const val KEY_SELECTED = "selected"
        const val KEY_ZONE = "filter_zone"
        const val KEY_QUERY = "filter_query"
    }
}
