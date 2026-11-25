package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.selection.FilterState
import io.github.sotsuba.yotsubastp.selection.Rejection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StadiumViewModelTest {
    private fun vm(saved: SavedStateHandle = SavedStateHandle()) = StadiumViewModel(saved, TestCatalog.featured())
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

    @Test fun hiddenStatusDimsSeatsLeavesSelectionAndClearResets() {
        val vm = vm()
        val state0 = vm.uiState.value
        val picked = state0.statuses.filterValues { it == SeatStatus.AVAILABLE }.keys.take(2).onEach { vm.toggle(it) }.toSet()
        val booked = state0.statuses.count { it.value == SeatStatus.BOOKED }

        vm.toggleStatus(SeatStatus.BOOKED)
        assertEquals(setOf(SeatStatus.BOOKED), vm.uiState.value.filter.hiddenStatuses)
        assertEquals(state0.layout.seats.size - booked, vm.uiState.value.matchCount)
        vm.toggleStatus(SeatStatus.AVAILABLE) // selected seats are AVAILABLE: still selected, still in the sheet
        assertEquals(picked, vm.uiState.value.selectedIds)
        assertEquals(picked, vm.uiState.value.selectedSeats.map { it.id }.toSet())

        vm.toggleStatus(SeatStatus.BOOKED) // toggling again shows it
        assertEquals(setOf(SeatStatus.AVAILABLE), vm.uiState.value.filter.hiddenStatuses)
        vm.clearFilter()
        assertTrue(vm.uiState.value.filter.isEmpty)
        assertEquals(picked, vm.uiState.value.selectedIds)
    }

    @Test fun hiddenStatusesSurviveRecreation() {
        val saved = SavedStateHandle()
        vm(saved).toggleStatus(SeatStatus.LOCKED)
        assertEquals(setOf(SeatStatus.LOCKED), vm(saved).uiState.value.filter.hiddenStatuses)
        saved["filter_hidden_statuses"] = arrayListOf("NOT_A_STATUS", "BOOKED")
        assertEquals(setOf(SeatStatus.BOOKED), vm(saved).uiState.value.filter.hiddenStatuses)
    }

    @Test fun selectionSurvivesRecreationThroughSavedState() {
        val saved = SavedStateHandle()
        val first = vm(saved)
        val id = first.uiState.value.statuses.entries.first { it.value == SeatStatus.AVAILABLE }.key
        first.toggle(id)
        assertEquals(setOf(id), vm(saved).uiState.value.selectedIds)
    }

    @Test fun selectedSeatsAreOrderedPricedByTheirListingAndTotalled() {
        val data = TestCatalog.featured()
        val vm = StadiumViewModel(SavedStateHandle(), data)
        val layout = data.layout
        val avail = data.offers.filterValues { it.status == SeatStatus.AVAILABLE }.keys
        val picks = layout.zones.map { z -> layout.seats.first { it.zoneId == z.id && it.id in avail } }
        picks.reversed().forEach { vm.toggle(it.id) } // selected out of order
        val state = vm.uiState.value
        assertEquals(picks.map { it.id }, state.selectedSeats.map { it.id }) // layout order
        assertEquals(picks.map { data.offers.getValue(it.id).priceVnd }, state.selectedSeats.map { it.priceVnd })
        assertTrue(state.selectedSeats.all { it.priceVnd > 0 })
        assertEquals(picks.sumOf { data.offers.getValue(it.id).priceVnd }, state.totalVnd)
    }

    @Test fun noDuplicatesAfterToggleFilterClearSequences() {
        val vm = vm()
        val avail = vm.uiState.value.statuses.filterValues { it == SeatStatus.AVAILABLE }.keys.toList()
        val (a, b) = avail
        vm.toggle(a); vm.setZone(vm.uiState.value.layout.zones.last().id)
        vm.toggle(b); vm.setQuery("x"); vm.toggle(a); vm.clearFilter(); vm.toggle(a); vm.toggle(a)
        val ids = vm.uiState.value.selectedSeats.map { it.id }
        assertEquals(ids.toSet().size, ids.size)
        assertEquals(vm.uiState.value.selectedIds, ids.toSet())
        assertEquals(setOf(b), ids.toSet()) // a: on, off, on, off; b: on
        assertEquals(vm.uiState.value.selectedSeats.sumOf { it.priceVnd }, vm.uiState.value.totalVnd)
    }
}
