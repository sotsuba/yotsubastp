package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.geometry.DefaultStadium
import io.github.sotsuba.yotsubastp.geometry.SeatId
import io.github.sotsuba.yotsubastp.geometry.StadiumLayout
import io.github.sotsuba.yotsubastp.inventory.MockInventory
import io.github.sotsuba.yotsubastp.inventory.SeatStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Rejection { UNKNOWN_SEAT, BOOKED, LOCKED }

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
        val state = _uiState.value
        when (statuses[id]) {
            null -> return Rejection.UNKNOWN_SEAT
            SeatStatus.BOOKED -> return Rejection.BOOKED
            SeatStatus.LOCKED -> return Rejection.LOCKED
            SeatStatus.AVAILABLE -> Unit
        }
        val selected = if (id in state.selectedIds) state.selectedIds - id else state.selectedIds + id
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
