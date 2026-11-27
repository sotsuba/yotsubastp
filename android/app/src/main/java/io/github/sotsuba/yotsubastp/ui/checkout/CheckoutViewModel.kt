package io.github.sotsuba.yotsubastp.ui.checkout

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.CheckoutForm
import io.github.sotsuba.yotsubastp.booking.CheckoutSession
import io.github.sotsuba.yotsubastp.booking.FormError
import io.github.sotsuba.yotsubastp.booking.Hold
import io.github.sotsuba.yotsubastp.booking.PayMethod
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Why held seats went back on sale. */
enum class ReleaseReason { LEFT, EXPIRED }

/** The simulated server's hold and purchase operations, behind an interface so the ViewModel runs in JVM tests. */
interface SeatHolds {
    /** Holds the seats if each is still free or already held for this account; false (nothing held) otherwise. */
    fun hold(hold: Hold): Boolean
    fun release(hold: Hold, reason: ReleaseReason)

    /** The payment went through: store [booking] (idempotent by id); its seats are now bought, no longer held. */
    fun buy(booking: Booking)
}

/** What the form shows: the values, the errors shown so far (after a Pay tap), and whether a payment is running. */
data class CheckoutUi(val form: CheckoutForm, val shownErrors: Set<FormError> = emptySet(), val paying: Boolean = false)

/** Result of tapping Pay. */
enum class PayStart {
    /** The form has errors; they are now shown. */
    INVALID,

    /** Payment started: call [CheckoutViewModel.completePayment] when the (simulated) payment answers. */
    STARTED,

    /** A payment is already running or done: a second tap books nothing more. */
    ALREADY,

    /** The hold ran out or was released: nothing to pay for. */
    CLOSED,
}

/**
 * Hold + checkout of one [Hold]. The hold comes from the route (fragment arguments), so it survives rotation and
 * process death; on creation the seats are held again if the hold is still open (the in-memory simulation may have
 * been lost). Seats go back exactly once: on expiry ([expireIfDue]) or when the screen is left for good ([onCleared]:
 * back, up, or the stack being reset), never once paid. Paying is idempotent ([CheckoutSession.submit]): the booking
 * id is fixed by the first Pay tap and kept in [saved], so a second tap or a resume after process death books once.
 */
class CheckoutViewModel(
    private val saved: SavedStateHandle,
    val hold: Hold,
    private val holds: SeatHolds,
    nowMs: Long,
) : ViewModel() {
    var session = CheckoutSession(hold, saved[KEY_BOOKING_ID], saved[KEY_PAID] ?: false, saved[KEY_RELEASED] ?: false)
        private set

    private val _ui = MutableStateFlow(
        CheckoutUi(
            CheckoutForm(
                name = saved[KEY_NAME] ?: "",
                email = saved[KEY_EMAIL] ?: "",
                method = saved.get<String>(KEY_METHOD)?.let { m -> PayMethod.entries.firstOrNull { it.name == m } } ?: PayMethod.CARD,
                agreed = saved[KEY_AGREED] ?: false,
            ),
            shownErrors = saved.get<ArrayList<String>>(KEY_ERRORS).orEmpty().mapNotNull { e -> FormError.entries.firstOrNull { it.name == e } }.toSet(),
        ).let { it.copy(paying = session.paymentPending) },
    )
    val ui: StateFlow<CheckoutUi> = _ui

    /** True once the seats are known to be held in this process (the simulation forgets holds on process death). */
    private var heldHere = false

    init {
        if (session.open(nowMs)) heldHere = holds.hold(hold)
    }

    fun secondsLeft(nowMs: Long): Int = hold.secondsLeft(nowMs)

    /** True when a Pay tap was accepted but the payment has not answered yet (also after rotation or process death). */
    val paymentPending: Boolean get() = session.paymentPending

    fun setName(value: String) = updateForm(FormError.NAME_MISSING) { it.copy(name = value) }

    fun setEmail(value: String) = updateForm(FormError.EMAIL_INVALID) { it.copy(email = value) }

    fun setMethod(value: PayMethod) = updateForm(null) { it.copy(method = value) }

    fun setAgreed(value: Boolean) = updateForm(FormError.NOT_AGREED) { it.copy(agreed = value) }

    /** Pay: checks the form, then fixes the booking id once ([newId] is called at most once per checkout). */
    fun pay(nowMs: Long, newId: () -> String): PayStart {
        if (session.paid || session.bookingId != null) return PayStart.ALREADY
        val errors = _ui.value.form.errors()
        if (errors.isNotEmpty()) {
            setUi(_ui.value.copy(shownErrors = errors))
            return PayStart.INVALID
        }
        if (!session.open(nowMs)) return PayStart.CLOSED
        session = session.submit(nowMs, newId)
        saved[KEY_BOOKING_ID] = session.bookingId
        setUi(_ui.value.copy(paying = true))
        return PayStart.STARTED
    }

    /**
     * The payment answered: stores the booking once and returns it; null if no payment was pending, or if the seats
     * are no longer held and cannot be held again (a payment resumed after process death past the hold time, with the
     * seats taken meanwhile): then the checkout is released and the screen shows the expiry dialog.
     */
    fun completePayment(): Booking? {
        if (!session.paymentPending) return null
        if (!heldHere && !holds.hold(hold)) {
            release(ReleaseReason.EXPIRED)
            return null
        }
        heldHere = true
        val booking = Booking(requireNotNull(session.bookingId), hold.eventId, _ui.value.form.name.trim(), hold.seatIds)
        holds.buy(booking)
        session = session.completed()
        saved[KEY_PAID] = true
        setUi(_ui.value.copy(paying = false))
        return booking
    }

    /** True when the hold has run out (the screen then shows the expiry dialog); releases the seats the first time. */
    fun expireIfDue(nowMs: Long): Boolean {
        // A payment accepted in time is not cut off by the clock (prototype: the countdown stops at Pay).
        if (session.paid || session.bookingId != null || !session.expired(nowMs)) return false
        release(ReleaseReason.EXPIRED)
        return true
    }

    /** Leaving without paying gives the seats back. Public for tests; the framework calls it through [onCleared]. */
    fun leave() = release(ReleaseReason.LEFT)

    override fun onCleared() = leave()

    private fun release(reason: ReleaseReason) {
        if (session.released || session.paid) return
        heldHere = false
        session = session.release()
        saved[KEY_RELEASED] = true
        holds.release(hold, reason)
    }

    private fun updateForm(clears: FormError?, change: (CheckoutForm) -> CheckoutForm) {
        val ui = _ui.value
        val form = change(ui.form)
        if (form == ui.form) return
        saved[KEY_NAME] = form.name
        saved[KEY_EMAIL] = form.email
        saved[KEY_METHOD] = form.method.name
        saved[KEY_AGREED] = form.agreed
        setUi(ui.copy(form = form, shownErrors = if (clears == null) ui.shownErrors else ui.shownErrors - clears))
    }

    private fun setUi(ui: CheckoutUi) {
        saved[KEY_ERRORS] = ArrayList(ui.shownErrors.map { it.name })
        _ui.value = ui
    }

    private val CheckoutSession.paymentPending: Boolean get() = bookingId != null && !paid && !released

    private companion object {
        const val KEY_BOOKING_ID = "booking_id"
        const val KEY_PAID = "paid"
        const val KEY_RELEASED = "released"
        const val KEY_NAME = "form_name"
        const val KEY_EMAIL = "form_email"
        const val KEY_METHOD = "form_method"
        const val KEY_AGREED = "form_agreed"
        const val KEY_ERRORS = "form_errors"
    }
}
