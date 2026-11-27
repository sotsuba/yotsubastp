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

    @Test fun clearPriceRangeKeepsHiddenTypesAndSelection() {
        val vm = vm()
        val seat = vm.available().first().also { vm.toggle(it) }
        val bounds = vm.uiState.value.priceBounds!!
        vm.setPriceRange(bounds.minVnd, bounds.minVnd)
        vm.toggleType(TicketType.ACCESSIBLE)
        vm.clearPriceRange()
        assertNull(vm.uiState.value.filter.priceRange)
        assertEquals(setOf(TicketType.ACCESSIBLE), vm.uiState.value.filter.hiddenTypes)
        assertEquals(setOf(seat), vm.uiState.value.selectedIds)
    }

    @Test fun emptyStateWhenNothingMatches() {
        val vm = vm()
        val total = vm.uiState.value.statuses.count { it.value == SeatStatus.AVAILABLE } // only bookable seats count
        assertEquals(total, vm.uiState.value.matchCount)
        TicketType.entries.forEach { vm.toggleType(it) } // booked/locked seats remain, but none of them is a result
        assertEquals(0, vm.uiState.value.matchCount)
        vm.clearFilter()
        assertTrue(vm.uiState.value.filter.isEmpty)
        assertEquals(total, vm.uiState.value.matchCount)
    }

    @Test fun hidingEveryTypeKeepsSelectionAndClearResets() {
        val vm = vm()
        val picked = vm.uiState.value.statuses.filterValues { it == SeatStatus.AVAILABLE }.keys.take(2).onEach { vm.toggle(it) }.toSet()
        TicketType.entries.forEach { vm.toggleType(it) } // selected seats miss the filter: still selected, still in the sheet
        assertEquals(picked, vm.uiState.value.selectedIds)
        assertEquals(picked, vm.uiState.value.selectedSeats.map { it.id }.toSet())
        vm.clearFilter()
        assertTrue(vm.uiState.value.filter.isEmpty)
        assertEquals(picked, vm.uiState.value.selectedIds)
    }

    @Test fun oldSavedStatusFilterIsIgnored() { // key written by builds before M2.22
        val saved = SavedStateHandle()
        saved["filter_hidden_statuses"] = arrayListOf("BOOKED")
        assertTrue(vm(saved).uiState.value.filter.isEmpty)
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
        vm.toggle(a); vm.toggleType(TicketType.ACCESSIBLE)
        vm.toggle(b); vm.toggleType(TicketType.STANDARD); vm.toggle(a); vm.clearFilter(); vm.toggle(a); vm.toggle(a)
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
        val vip = offers.entries.first { it.value.type == TicketType.ACCESSIBLE }.key
        vm.toggle(vip)
        val total = offers.values.count { it.status == SeatStatus.AVAILABLE }
        val vipCount = offers.values.count { it.type == TicketType.ACCESSIBLE && it.status == SeatStatus.AVAILABLE }
        vm.toggleType(TicketType.ACCESSIBLE)
        assertEquals(setOf(TicketType.ACCESSIBLE), vm.uiState.value.filter.hiddenTypes)
        assertEquals(total - vipCount, vm.uiState.value.matchCount)
        assertEquals(setOf(vip), vm.uiState.value.selectedIds)
        vm.toggleType(TicketType.ACCESSIBLE)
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
        val onSale = offers.values.filter { it.type != null && it.status == SeatStatus.AVAILABLE }
        val expected = onSale.count { it.priceVnd <= cheap }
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
        first.toggleType(TicketType.ACCESSIBLE)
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

    /** Random whose doubles are always [value]: 0.99 never loses a hold race, 0.0 always loses it. */
    private fun fixed(value: Double) = object : kotlin.random.Random() {
        override fun nextBits(bitCount: Int) = 0
        override fun nextDouble() = value
    }

    private fun StadiumViewModel.freeSeats() = uiState.value.statuses.filterValues { it == SeatStatus.AVAILABLE }.keys.sorted()

    @Test fun liveInventoryDropsSelectedSeatsThatAreNoLongerOnSale() {
        val vm = vm()
        val (a, b) = vm.freeSeats()
        vm.toggle(a)
        vm.toggle(b)
        val offers = vm.uiState.value.offers.toMutableMap()
        offers[a] = offers.getValue(a).copy(status = SeatStatus.LOCKED)
        assertEquals(listOf(a), vm.applyOffers(offers))
        assertEquals(setOf(b), vm.uiState.value.selectedIds)
        assertEquals(SeatStatus.LOCKED, vm.uiState.value.statusOf(a))
        assertEquals(emptyList<String>(), vm.applyOffers(offers)) // same offers: nothing changes
    }

    @Test fun severalSeatsLostInOneUpdateAreAllInTheNoticeAndNothingIsPickedForTheUser() {
        val vm = vm()
        val (a, b, c) = vm.freeSeats()
        listOf(a, b, c).forEach { vm.toggle(it) }
        val offers = vm.uiState.value.offers.toMutableMap()
        offers[a] = offers.getValue(a).copy(status = SeatStatus.LOCKED)
        offers[b] = offers.getValue(b).copy(status = SeatStatus.LOCKED)
        assertEquals(listOf(a, b), vm.applyOffers(offers).sorted())
        val state = vm.uiState.value
        assertEquals(setOf(c), state.selectedIds) // no silent swap
        assertEquals(listOf(a, b), state.lostSeats.map { it.seatId }.sorted())
        val suggestions = state.lostSeats.mapNotNull { it.suggestion }
        assertEquals(2, suggestions.toSet().size) // two different seats offered
        assertTrue(suggestions.none { it == c || it == a || it == b })
    }

    @Test fun pickInsteadSelectsTheSuggestionAndDismissClearsTheNotice() {
        val vm = vm()
        val (a, b) = vm.freeSeats()
        vm.toggle(a)
        vm.toggle(b)
        vm.applyOffers(vm.uiState.value.offers.toMutableMap().also { it[a] = it.getValue(a).copy(status = SeatStatus.LOCKED); it[b] = it.getValue(b).copy(status = SeatStatus.LOCKED) })
        val first = vm.uiState.value.lostSeats.first { it.seatId == a }
        assertNull(vm.pickInstead(a))
        assertEquals(setOf(first.suggestion), vm.uiState.value.selectedIds)
        assertEquals(listOf(b), vm.uiState.value.lostIds)
        vm.dismissLost()
        assertTrue(vm.uiState.value.lostSeats.isEmpty())
    }

    @Test fun lostNoticeSurvivesRecreation() {
        val saved = SavedStateHandle()
        val vm = vm(saved)
        val a = vm.freeSeats().first()
        vm.toggle(a)
        vm.applyOffers(vm.uiState.value.offers.toMutableMap().also { it[a] = it.getValue(a).copy(status = SeatStatus.LOCKED) })
        assertEquals(listOf(a), vm(saved).uiState.value.lostIds)
    }

    @Test fun holdIsRefusedBeyondWhatTheAccountMayStillBuy() {
        val vm = vm() // featured event: limit 4
        val seats = vm.freeSeats().take(4).onEach { vm.toggle(it) }
        assertEquals(HoldRequest.Refused(owned = 1, allowed = 3), vm.hold(seats, owned = 1, random = fixed(0.99)))
        assertEquals(4, vm.uiState.value.selectedIds.size) // nothing changed
    }

    @Test fun heldSeatsLeaveTheSelection() {
        val vm = vm()
        val seats = vm.freeSeats().take(2)
        seats.forEach { vm.toggle(it) }
        val done = vm.hold(seats, random = fixed(0.99)) as HoldRequest.Done
        assertEquals(seats.toSet(), done.result.held.toSet())
        assertEquals(2, done.requested)
        val state = vm.uiState.value
        assertTrue(state.selectedIds.isEmpty() && state.lostIds.isEmpty() && state.pendingHold == null)
    }

    @Test fun whenEverySeatIsLostTheNoticeOffersNearbySeatsButSelectsNone() {
        val vm = vm()
        val seats = vm.freeSeats().take(2)
        seats.forEach { vm.toggle(it) }
        val done = vm.hold(seats, hot = true, random = fixed(0.0)) as HoldRequest.Done
        assertTrue(done.result.held.isEmpty())
        val state = vm.uiState.value
        assertTrue(state.selectedIds.isEmpty())
        assertEquals(seats.toSet(), state.lostSeats.map { it.seatId }.toSet())
        assertTrue(state.lostSeats.all { it.suggestion != null && it.suggestion !in seats })
        assertNull(state.pendingHold)
    }

    @Test fun aPartialHoldWaitsForTheUserToContinue() {
        val vm = vm()
        val seats = vm.freeSeats().take(4)
        seats.forEach { vm.toggle(it) }
        vm.hold(seats, random = sequence(0.99, 0.0, 0.99, 0.99), expiresAt = 42) // the second seat loses
        val pending = vm.uiState.value.pendingHold!!
        assertEquals(listOf(seats[0], seats[2], seats[3]), pending.held)
        assertEquals(listOf(seats[1]), pending.lost)
        assertEquals(4, pending.requested)
        assertEquals(42L, pending.expiresAtMs)
        assertTrue(vm.uiState.value.lostIds.isEmpty()) // the dialog says it, not the notice
        assertEquals(pending, vm.continueHold())
        assertNull(vm.uiState.value.pendingHold)
        assertTrue(vm.uiState.value.selectedIds.isEmpty())
        assertNull(vm.continueHold()) // decided once
    }

    @Test fun goingBackFromAPartialHoldSelectsTheHeldSeatsAgainAndListsTheLostOne() {
        val vm = vm()
        val seats = vm.freeSeats().take(4)
        seats.forEach { vm.toggle(it) }
        vm.hold(seats, random = sequence(0.99, 0.0, 0.99, 0.99))
        val pending = vm.abandonHold()!!
        assertEquals(pending.held.toSet(), vm.uiState.value.selectedIds)
        assertEquals(listOf(seats[1]), vm.uiState.value.lostIds)
        assertNull(vm.uiState.value.pendingHold)
    }

    @Test fun pendingHoldSurvivesRecreation() {
        val saved = SavedStateHandle()
        val vm = vm(saved)
        val seats = vm.freeSeats().take(2)
        seats.forEach { vm.toggle(it) }
        vm.hold(seats, random = sequence(0.99, 0.0), expiresAt = 7)
        assertEquals(vm.uiState.value.pendingHold, vm(saved).uiState.value.pendingHold)
    }

    @Test fun whileHoldingNoSeatIsPickedOrHeldThatTheUserDidNotChoose() {
        val vm = vm()
        val (a, b, c) = vm.freeSeats()
        vm.toggle(a)
        vm.toggle(b)
        val snapshot = listOf(a, b) // "Hold 2 seats" tapped
        vm.toggle(b) // deselected while holding: not requested
        vm.toggle(c) // selected while holding: stays selected, not held
        val done = vm.hold(snapshot, random = fixed(0.99)) as HoldRequest.Done
        assertEquals(listOf(a), done.result.held)
        assertEquals(setOf(c), vm.uiState.value.selectedIds)
    }

    @Test fun aSeatTakenWhileHoldingIsLostAndReported() {
        val vm = vm()
        val (a, b) = vm.freeSeats()
        vm.toggle(a)
        vm.toggle(b)
        val snapshot = listOf(a, b)
        vm.applyOffers(vm.uiState.value.offers.toMutableMap().also { it[b] = it.getValue(b).copy(status = SeatStatus.LOCKED) })
        val done = vm.hold(snapshot, random = fixed(0.99)) as HoldRequest.Done
        assertEquals(listOf(a), done.result.held)
        assertEquals(listOf(b), done.result.lost.map { it.seatId })
        assertEquals(listOf(b), vm.uiState.value.pendingHold!!.lost)
    }

    private fun StadiumViewModel.hold(snapshot: List<String>, owned: Int = 0, hot: Boolean = false, random: kotlin.random.Random, expiresAt: Long = 0): HoldRequest {
        setOwnedTickets(owned)
        return requestHold(snapshot, hot, random, expiresAt)
    }

    @Test fun ticketsAlreadyBoughtLowerHowManySeatsCanBeSelected() {
        val vm = vm() // featured event: limit 4
        vm.setOwnedTickets(1)
        val seats = vm.freeSeats()
        seats.take(3).forEach { assertNull(vm.toggle(it)) }
        assertEquals(Rejection.LIMIT_REACHED, vm.toggle(seats[3]))
        assertEquals(3, vm.uiState.value.seatsAllowed)
        vm.setOwnedTickets(4)
        assertNull(vm.toggle(seats[0])) // removal is never refused
        assertEquals(Rejection.LIMIT_REACHED, vm.toggle(seats[0]))
    }

    /** Random whose doubles follow [values] in order (one per seat requested). */
    private fun sequence(vararg values: Double) = object : kotlin.random.Random() {
        private var i = 0
        override fun nextBits(bitCount: Int) = 0
        override fun nextDouble() = values[i++]
    }
}
