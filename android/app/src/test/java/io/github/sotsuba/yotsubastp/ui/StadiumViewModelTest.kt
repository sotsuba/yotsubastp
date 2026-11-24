package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.selection.Rejection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StadiumViewModelTest {
    private fun vm(saved: SavedStateHandle = SavedStateHandle()) = StadiumViewModel(saved)
    private fun StadiumViewModel.idWith(s: SeatStatus) = uiState.value.statuses.entries.first { it.value == s }.key

    @Test fun toggleTwiceRestoresStateAndLeavesOthersAlone() {
        val vm = vm()
        val (a, b) = vm.uiState.value.statuses.filterValues { it == SeatStatus.AVAILABLE }.keys.toList()
        assertNull(vm.toggle(a))
        assertNull(vm.toggle(b))
        assertEquals(setOf(a, b), vm.uiState.value.selectedIds)
        assertNull(vm.toggle(a))
        assertEquals(setOf(b), vm.uiState.value.selectedIds)
        assertNull(vm.toggle(b))
        assertTrue(vm.uiState.value.selectedIds.isEmpty())
    }

    @Test fun bookedAndLockedAreRejectedAndNotSelected() {
        val vm = vm()
        assertEquals(Rejection.BOOKED, vm.toggle(vm.idWith(SeatStatus.BOOKED)))
        assertEquals(Rejection.LOCKED, vm.toggle(vm.idWith(SeatStatus.LOCKED)))
        assertEquals(Rejection.UNKNOWN_SEAT, vm.toggle("nope"))
        assertTrue(vm.uiState.value.selectedIds.isEmpty())
    }

    @Test fun selectionSurvivesRecreationThroughSavedState() {
        val saved = SavedStateHandle()
        val first = vm(saved)
        val id = first.uiState.value.statuses.entries.first { it.value == SeatStatus.AVAILABLE }.key
        first.toggle(id)
        assertEquals(setOf(id), vm(saved).uiState.value.selectedIds)
    }
}
