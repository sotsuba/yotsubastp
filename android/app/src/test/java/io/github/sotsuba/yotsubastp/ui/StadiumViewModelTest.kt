package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.selection.FilterState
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

    @Test fun filterChangesNeverChangeSelection() {
        val vm = vm()
        val layout = vm.uiState.value.layout
        val avail = vm.uiState.value.statuses.filterValues { it == SeatStatus.AVAILABLE }.keys.toList()
        val seats = avail.take(3).also { ids -> ids.forEach { vm.toggle(it) } }.toSet()
        val otherZone = layout.zones.first { z -> layout.seats.first { it.id == seats.first() }.zoneId != z.id }.id

        vm.setZone(otherZone) // selected seats no longer match the filter
        assertEquals(seats, vm.uiState.value.selectedIds)
        vm.setQuery("zzz-no-seat")
        assertEquals(seats, vm.uiState.value.selectedIds)
        assertEquals(0, vm.uiState.value.matchCount)
        vm.clearFilter()
        assertEquals(seats, vm.uiState.value.selectedIds)
    }

    @Test fun filterStateUpdatesMatchCountAndClears() {
        val vm = vm()
        val total = vm.uiState.value.layout.seats.size
        assertEquals(total, vm.uiState.value.matchCount)
        val zone = vm.uiState.value.layout.zones.first().id
        vm.setZone(zone)
        val inZone = vm.uiState.value.layout.seats.count { it.zoneId == zone }
        assertEquals(inZone, vm.uiState.value.matchCount)
        vm.setQuery("zzz-no-seat")
        assertEquals(0, vm.uiState.value.matchCount)
        vm.clearFilter()
        assertTrue(vm.uiState.value.filter.isEmpty)
        assertEquals(total, vm.uiState.value.matchCount)
    }

    @Test fun filterSurvivesRecreationAndDropsUnknownZone() {
        val saved = SavedStateHandle()
        val first = vm(saved)
        val zone = first.uiState.value.layout.zones.first().id
        first.setZone(zone)
        first.setQuery("1")
        assertEquals(FilterState(zone, "1"), vm(saved).uiState.value.filter)
        saved["filter_zone"] = "no-such-zone"
        assertEquals(FilterState(null, "1"), vm(saved).uiState.value.filter)
    }

    @Test fun selectionSurvivesRecreationThroughSavedState() {
        val saved = SavedStateHandle()
        val first = vm(saved)
        val id = first.uiState.value.statuses.entries.first { it.value == SeatStatus.AVAILABLE }.key
        first.toggle(id)
        assertEquals(setOf(id), vm(saved).uiState.value.selectedIds)
    }
}
