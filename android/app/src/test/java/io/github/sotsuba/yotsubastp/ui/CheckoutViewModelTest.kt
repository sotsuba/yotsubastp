package io.github.sotsuba.yotsubastp.ui

import androidx.lifecycle.SavedStateHandle
import io.github.sotsuba.yotsubastp.booking.Hold
import io.github.sotsuba.yotsubastp.ui.checkout.CheckoutViewModel
import io.github.sotsuba.yotsubastp.ui.checkout.ReleaseReason
import io.github.sotsuba.yotsubastp.ui.checkout.SeatHolds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutViewModelTest {
    private val hold = Hold("ev", listOf("104-1-1", "104-1-2"), expiresAtMs = 300_000)

    private class FakeHolds : SeatHolds {
        val log = ArrayList<String>()
        override fun hold(hold: Hold) { log += "hold" }
        override fun release(hold: Hold, reason: ReleaseReason) { log += "release:$reason" }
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
}
