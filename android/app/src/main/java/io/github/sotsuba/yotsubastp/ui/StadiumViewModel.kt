package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.data.mock.DefaultStadium
import io.github.sotsuba.yotsubastp.data.mock.MockInventory
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.selection.Rejection
import io.github.sotsuba.yotsubastp.selection.SeatSelection
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class StadiumViewModel @JvmOverloads constructor(
    private val saved: SavedStateHandle,
    layout: StadiumLayout = DefaultStadium.layout(),
) : ViewModel() {
    private val statuses = MockInventory(layout)

    private val _uiState = MutableStateFlow(
        UiState(layout, statuses, restoreSelection(layout)),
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

    private fun restoreSelection(layout: StadiumLayout): Set<SeatId> {
        val known = layout.seats.mapTo(HashSet()) { it.id }
        return saved.get<ArrayList<SeatId>>(KEY_SELECTED).orEmpty().filter { it in known && statuses[it] == SeatStatus.AVAILABLE }.toSet()
    }

    private companion object {
        const val KEY_SELECTED = "selected"
    }
}
