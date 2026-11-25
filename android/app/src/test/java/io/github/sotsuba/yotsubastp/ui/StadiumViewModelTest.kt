package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.SeatParts
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.TicketType
import io.github.sotsuba.yotsubastp.selection.PriceRange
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
        val seats = vm.available().take(3).also { ids -> ids.forEach { vm.toggle(it) } }.toSet()
        val bounds = vm.uiState.value.priceBounds!!

        vm.setPriceRange(bounds.minVnd, bounds.minVnd) // selected seats may fall outside the range
        assertEquals(seats, vm.uiState.value.selectedIds)
        TicketType.entries.forEach { vm.toggleType(it) } // every type hidden: nothing on sale matches
        assertEquals(seats, vm.uiState.value.selectedIds)
        vm.clearFilter()
        assertEquals(seats, vm.uiState.value.selectedIds)
    }

    @Test fun emptyStateWhenNothingMatches() {
        val vm = vm()
        val total = vm.uiState.value.layout.seats.size
        assertEquals(total, vm.uiState.value.matchCount)
        TicketType.entries.forEach { vm.toggleType(it) }
        SeatStatus.entries.forEach { vm.toggleStatus(it) }
        assertEquals(0, vm.uiState.value.matchCount)
        vm.clearFilter()
        assertTrue(vm.uiState.value.filter.isEmpty)
        assertEquals(total, vm.uiState.value.matchCount)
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
        vm.toggle(a); vm.toggleType(TicketType.VIP)
        vm.toggle(b); vm.toggleStatus(SeatStatus.BOOKED); vm.toggle(a); vm.clearFilter(); vm.toggle(a); vm.toggle(a)
        val ids = vm.uiState.value.selectedSeats.map { it.id }
        assertEquals(ids.toSet().size, ids.size)
        assertEquals(vm.uiState.value.selectedIds, ids.toSet())
        assertEquals(setOf(b), ids.toSet()) // a: on, off, on, off; b: on
        assertEquals(vm.uiState.value.selectedSeats.sumOf { it.priceVnd }, vm.uiState.value.totalVnd)
    }

    private fun StadiumViewModel.available() = uiState.value.statuses.filterValues { it == SeatStatus.AVAILABLE }.keys.toList()

    @Test fun purchaseLimitRefusesTheSeatBeyondItButAllowsRemoval() {
        val vm = vm() // featured event: limit 4
        val limit = vm.uiState.value.purchaseLimit
        assertEquals(4, limit)
        val seats = vm.available().take(limit + 1)
        seats.take(limit).forEach { assertNull(vm.toggle(it)) }
        assertEquals(Rejection.LIMIT_REACHED, vm.toggle(seats.last()))
        assertEquals(seats.take(limit).toSet(), vm.uiState.value.selectedIds)
        assertNull(vm.toggle(seats.first())) // remove one ...
        assertNull(vm.toggle(seats.last())) // ... and there is room again
        assertEquals(limit, vm.uiState.value.selectedIds.size)
    }

    @Test fun hotEventAllowsOneSeat() {
        val hot = TestCatalog.catalog.events.first { it.hot }
        val vm = StadiumViewModel(SavedStateHandle(), TestCatalog.event(hot.id))
        val (a, b) = vm.available()
        assertNull(vm.toggle(a))
        assertEquals(Rejection.LIMIT_REACHED, vm.toggle(b))
    }

    @Test fun lastTappedSeatIsTheChipUntilItIsDeselected() {
        val vm = vm()
        val (a, b) = vm.available()
        assertNull(vm.uiState.value.focusedSeat)
        vm.toggle(a)
        vm.toggle(b)
        assertEquals(SeatParts.parse(b), vm.uiState.value.focusedSeat)
        vm.toggle(b) // deselect the focused seat: no chip, not the previous one
        assertNull(vm.uiState.value.focusedSeat)
        vm.toggle(a)
        assertNull(vm.uiState.value.focusedSeat)
    }

    @Test fun refusedTapDoesNotMoveTheChip() {
        val vm = vm()
        val a = vm.available().first()
        vm.toggle(a)
        vm.toggle(vm.idWith(SeatStatus.BOOKED))
        assertEquals(SeatParts.parse(a), vm.uiState.value.focusedSeat)
    }

    @Test fun hiddenTypeDimsThatTypeOnlyAndKeepsSelection() {
        val vm = vm()
        val offers = vm.uiState.value.offers
        val vip = offers.entries.first { it.value.type == TicketType.VIP }.key
        vm.toggle(vip)
        val total = vm.uiState.value.layout.seats.size
        val vipCount = offers.values.count { it.type == TicketType.VIP }
        vm.toggleType(TicketType.VIP)
        assertEquals(setOf(TicketType.VIP), vm.uiState.value.filter.hiddenTypes)
        assertEquals(total - vipCount, vm.uiState.value.matchCount)
        assertEquals(setOf(vip), vm.uiState.value.selectedIds)
        vm.toggleType(TicketType.VIP)
        assertEquals(total, vm.uiState.value.matchCount)
        vm.toggleType(TicketType.STANDARD)
        vm.clearFilter()
        assertTrue(vm.uiState.value.filter.isEmpty)
    }

    @Test fun priceRangeDimsSeatsOutsideItAndFullRangeClearsIt() {
        val vm = vm()
        val bounds = vm.uiState.value.priceBounds!!
        val offers = vm.uiState.value.offers
        val cheap = bounds.minVnd + PriceRange.STEP_VND
        vm.setPriceRange(bounds.minVnd, cheap)
        assertEquals(PriceRange(bounds.minVnd, cheap), vm.uiState.value.filter.priceRange)
        val onSale = offers.values.filter { it.type != null }
        val expected = vm.uiState.value.layout.seats.size - onSale.count { it.priceVnd > cheap }
        assertEquals(expected, vm.uiState.value.matchCount)
        vm.setPriceRange(bounds.maxVnd, bounds.minVnd) // swapped thumbs, full range
        assertNull(vm.uiState.value.filter.priceRange)
        assertTrue(vm.uiState.value.filter.isEmpty)
    }

    @Test fun priceRangeAndHiddenTypesSurviveRecreationAndClearResets() {
        val saved = SavedStateHandle()
        val first = vm(saved)
        val bounds = first.uiState.value.priceBounds!!
        first.setPriceRange(bounds.minVnd, bounds.minVnd + PriceRange.STEP_VND)
        first.toggleType(TicketType.RESALE)
        val restored = vm(saved)
        assertEquals(first.uiState.value.filter, restored.uiState.value.filter)
        restored.clearFilter()
        assertTrue(vm(saved).uiState.value.filter.isEmpty)
    }

    @Test fun lastTappedSurvivesRecreation() {
        val saved = SavedStateHandle()
        val first = vm(saved)
        val a = first.available().first()
        first.toggle(a)
        assertEquals(SeatParts.parse(a), vm(saved).uiState.value.focusedSeat)
    }
}
