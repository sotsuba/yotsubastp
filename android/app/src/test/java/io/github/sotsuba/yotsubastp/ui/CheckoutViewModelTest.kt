package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.FormError
import io.github.sotsuba.yotsubastp.booking.Hold
import io.github.sotsuba.yotsubastp.booking.PayMethod
import io.github.sotsuba.yotsubastp.ui.checkout.CheckoutViewModel
import io.github.sotsuba.yotsubastp.ui.checkout.PayStart
import io.github.sotsuba.yotsubastp.ui.checkout.ReleaseReason
import io.github.sotsuba.yotsubastp.ui.checkout.SeatHolds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutViewModelTest {
    private val hold = Hold("ev", listOf("104-1-1", "104-1-2"), expiresAtMs = 300_000)

    private class FakeHolds : SeatHolds {
        val log = ArrayList<String>()
        var free = true
        override fun hold(hold: Hold): Boolean { log += "hold"; return free }
        override fun release(hold: Hold, reason: ReleaseReason) { log += "release:$reason" }
        val bought = ArrayList<Booking>()
        override fun buy(booking: Booking) { log += "buy"; bought += booking }
    }

    private fun CheckoutViewModel.fillIn() {
        setName("  Nguyễn Văn A ")
        setEmail("a@example.com")
        setMethod(PayMethod.WALLET)
        setAgreed(true)
    }

    @Test
    fun `seats are held on creation and the countdown follows the clock`() {
        val holds = FakeHolds()
        val vm = CheckoutViewModel(SavedStateHandle(), hold, holds, nowMs = 0)
        assertEquals(listOf("hold"), holds.log)
        assertEquals(300, vm.secondsLeft(0))
        assertEquals(60, vm.secondsLeft(240_000))
    }

    @Test
    fun `expiry releases the seats once`() {
        val holds = FakeHolds()
        val vm = CheckoutViewModel(SavedStateHandle(), hold, holds, nowMs = 0)
        assertFalse(vm.expireIfDue(299_999))
        assertTrue(vm.expireIfDue(300_000))
        assertTrue(vm.expireIfDue(301_000)) // still expired: the screen keeps showing it
        vm.leave()
        assertEquals(listOf("hold", "release:EXPIRED"), holds.log)
    }

    @Test
    fun `leaving gives the seats back once`() {
        val holds = FakeHolds()
        val vm = CheckoutViewModel(SavedStateHandle(), hold, holds, nowMs = 0)
        vm.leave()
        vm.leave()
        assertEquals(listOf("hold", "release:LEFT"), holds.log)
    }

    @Test
    fun `recreated after process death - holds again while open, never after release or expiry`() {
        val saved = SavedStateHandle()
        val first = FakeHolds()
        CheckoutViewModel(saved, hold, first, nowMs = 0)
        val again = FakeHolds()
        CheckoutViewModel(saved, hold, again, nowMs = 10_000)
        assertEquals(listOf("hold"), again.log)

        val expired = FakeHolds()
        CheckoutViewModel(SavedStateHandle(), hold, expired, nowMs = 300_000)
        assertTrue(expired.log.isEmpty())

        val releasedState = SavedStateHandle()
        CheckoutViewModel(releasedState, hold, FakeHolds(), nowMs = 0).leave()
        val afterRelease = FakeHolds()
        CheckoutViewModel(releasedState, hold, afterRelease, nowMs = 1_000)
        assertTrue(afterRelease.log.isEmpty())
    }

    @Test
    fun `pay with an empty form shows every error and books nothing`() {
        val holds = FakeHolds()
        val vm = CheckoutViewModel(SavedStateHandle(), hold, holds, nowMs = 0)
        assertEquals(PayStart.INVALID, vm.pay(0) { error("no id for an invalid form") })
        assertEquals(setOf(FormError.NAME_MISSING, FormError.EMAIL_INVALID, FormError.NOT_AGREED), vm.ui.value.shownErrors)
        assertFalse(vm.ui.value.paying)
        vm.setName("A")
        vm.setAgreed(true)
        assertEquals(setOf(FormError.EMAIL_INVALID), vm.ui.value.shownErrors) // fixing a field clears its error
        assertEquals(listOf("hold"), holds.log)
    }

    @Test
    fun `tapping pay twice books once`() {
        val holds = FakeHolds()
        val vm = CheckoutViewModel(SavedStateHandle(), hold, holds, nowMs = 0)
        vm.fillIn()
        var ids = 0
        assertEquals(PayStart.STARTED, vm.pay(1_000) { "B${++ids}" })
        assertEquals(PayStart.ALREADY, vm.pay(1_100) { "B${++ids}" })
        assertTrue(vm.ui.value.paying)
        val booking = vm.completePayment()
        assertEquals(Booking("B1", "ev", "Nguyễn Văn A", hold.seatIds), booking)
        assertNull(vm.completePayment())
        assertEquals(PayStart.ALREADY, vm.pay(1_200) { "B${++ids}" })
        assertEquals(1, ids)
        assertEquals(listOf(booking), holds.bought)
        vm.leave() // a paid hold is never released
        assertEquals(listOf("hold", "buy"), holds.log)
    }

    @Test
    fun `a payment started before process death finishes once with the same id and form`() {
        val saved = SavedStateHandle()
        val first = CheckoutViewModel(saved, hold, FakeHolds(), nowMs = 0)
        first.fillIn()
        first.pay(1_000) { "B1" }
        val holds = FakeHolds()
        val again = CheckoutViewModel(saved, hold, holds, nowMs = 2_000)
        assertTrue(again.paymentPending)
        assertEquals(PayMethod.WALLET, again.ui.value.form.method)
        assertEquals("B1", again.completePayment()?.id)
        val after = CheckoutViewModel(saved, hold, FakeHolds(), nowMs = 3_000)
        assertFalse(after.paymentPending)
        assertNull(after.completePayment())
    }

    @Test
    fun `the clock does not cut off a payment already accepted, but no payment starts after expiry`() {
        val holds = FakeHolds()
        val vm = CheckoutViewModel(SavedStateHandle(), hold, holds, nowMs = 0)
        vm.fillIn()
        vm.pay(299_000) { "B1" }
        assertFalse(vm.expireIfDue(301_000))
        assertTrue(vm.completePayment() != null)

        val late = CheckoutViewModel(SavedStateHandle(), hold, FakeHolds(), nowMs = 0)
        late.fillIn()
        assertEquals(PayStart.CLOSED, late.pay(300_000) { "B2" })
        assertFalse(late.paymentPending)
    }

    @Test
    fun `a payment resumed after the hold time books only if the seats can still be held`() {
        val saved = SavedStateHandle()
        CheckoutViewModel(saved, hold, FakeHolds(), nowMs = 0).apply { fillIn(); pay(299_000) { "B1" } }

        val taken = FakeHolds().apply { free = false }
        val late = CheckoutViewModel(saved, hold, taken, nowMs = 400_000) // process death, back after the hold time
        assertTrue(taken.log.isEmpty()) // not re-held at creation: the hold is over
        assertNull(late.completePayment())
        assertTrue(late.session.released)
        assertEquals(listOf("hold", "release:EXPIRED"), taken.log)

        val savedFree = SavedStateHandle()
        CheckoutViewModel(savedFree, hold, FakeHolds(), nowMs = 0).apply { fillIn(); pay(299_000) { "B2" } }
        val free = FakeHolds()
        assertEquals("B2", CheckoutViewModel(savedFree, hold, free, nowMs = 400_000).completePayment()?.id)
        assertEquals(listOf("hold", "buy"), free.log)
    }
}
