package io.github.sotsuba.yotsubastp.ui.checkout

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.booking.CheckoutSession
import io.github.sotsuba.yotsubastp.booking.Hold

/** Why held seats went back on sale. */
enum class ReleaseReason { LEFT, EXPIRED }

/** The simulated server's hold operations, behind an interface so the ViewModel runs in JVM tests. */
interface SeatHolds {
    fun hold(hold: Hold)
    fun release(hold: Hold, reason: ReleaseReason)
}

/**
 * Hold + checkout of one [Hold]. The hold comes from the route (fragment arguments), so it survives rotation and
 * process death; on creation the seats are held again if the hold is still open (the in-memory simulation may have
 * been lost). Seats go back exactly once: on expiry ([expireIfDue]) or when the screen is left for good ([onCleared]:
 * back, up, or the stack being reset). Released/paid flags are kept in [saved].
 */
class CheckoutViewModel(
    private val saved: SavedStateHandle,
    val hold: Hold,
    private val holds: SeatHolds,
    nowMs: Long,
) : ViewModel() {
    var session = CheckoutSession(hold, saved[KEY_BOOKING_ID], saved[KEY_PAID] ?: false, saved[KEY_RELEASED] ?: false)
        private set

    init {
        if (session.open(nowMs)) holds.hold(hold)
    }

    fun secondsLeft(nowMs: Long): Int = hold.secondsLeft(nowMs)

    /** True when the hold has run out (the screen then shows the expiry dialog); releases the seats the first time. */
    fun expireIfDue(nowMs: Long): Boolean {
        if (session.paid || !session.expired(nowMs)) return false
        release(ReleaseReason.EXPIRED)
        return true
    }

    /** Leaving without paying gives the seats back. Public for tests; the framework calls it through [onCleared]. */
    fun leave() = release(ReleaseReason.LEFT)

    override fun onCleared() = leave()

    private fun release(reason: ReleaseReason) {
        if (session.released || session.paid) return
        session = session.release()
        saved[KEY_RELEASED] = true
        holds.release(hold, reason)
    }

    private companion object {
        const val KEY_BOOKING_ID = "booking_id"
        const val KEY_PAID = "paid"
        const val KEY_RELEASED = "released"
    }
}
