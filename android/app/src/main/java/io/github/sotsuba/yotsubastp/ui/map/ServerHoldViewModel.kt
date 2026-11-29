package io.github.sotsuba.yotsubastp.ui.map

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.booking.AccessTokenProvider
import io.github.sotsuba.yotsubastp.booking.HoldAction
import io.github.sotsuba.yotsubastp.booking.HoldOutcome
import io.github.sotsuba.yotsubastp.data.ReservationApi
import io.github.sotsuba.yotsubastp.model.SeatId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/** What the hold button shows in server mode. */
sealed interface ServerHoldUi {
    data object Idle : ServerHoldUi

    /** The request is running (or being retried): disable the button, show progress. */
    data object Pending : ServerHoldUi

    /** No answer yet; the seats may already be held. Offer "Try again": it resends the same action. */
    data class Uncertain(val retryAfterSeconds: Int?) : ServerHoldUi

    /** The server answered for good: held (go to checkout with its id, total and expiry), conflict or rejection. */
    data class Done(val outcome: HoldOutcome) : ServerHoldUi
}

/**
 * Server-mode "hold seats" of one event. The current [HoldAction] (its Idempotency-Key and seats) lives in [saved], so
 * it survives rotation and process death: the same selection keeps the same key until the action ends with a definitive
 * answer, a retry after an uncertain outcome reuses it, and a changed selection starts a new action with a new key.
 */
class ServerHoldViewModel(
    private val saved: SavedStateHandle,
    private val api: ReservationApi,
    private val tokens: AccessTokenProvider,
    private val newKey: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {
    private val _ui = MutableStateFlow<ServerHoldUi>(ServerHoldUi.Idle)
    val ui: StateFlow<ServerHoldUi> = _ui

    private var running = false

    /** The unfinished action, if any (uncertain or interrupted by recreation). */
    val pending: HoldAction?
        get() = saved.get<String>(KEY_KEY)?.let { HoldAction(it, saved[KEY_EVENT] ?: "", saved[KEY_SEATS] ?: emptyList()) }

    /** Runs the action for [seats]; ignored while one is running. Call again after Uncertain to retry. */
    suspend fun hold(eventId: String, seats: Collection<SeatId>) {
        if (running) return
        val action = (pending ?: HoldAction(newKey(), eventId, seats.sorted())).forSelection(eventId, seats, newKey)
        saved[KEY_KEY] = action.key
        saved[KEY_EVENT] = action.eventId
        saved[KEY_SEATS] = ArrayList(action.seatIds)
        val token = tokens.accessToken()
        if (token == null) { // not signed in: nothing was sent, so the action is not pending
            clear()
            _ui.value = ServerHoldUi.Done(HoldOutcome.Rejected(401, "UNAUTHENTICATED"))
            return
        }
        running = true
        _ui.value = ServerHoldUi.Pending
        try {
            when (val outcome = api.create(action, token)) {
                is HoldOutcome.Retryable -> _ui.value = ServerHoldUi.Uncertain(outcome.retryAfterSeconds) // keep the key
                else -> {
                    clear() // a definitive answer ends the action; the next tap is a new one
                    _ui.value = ServerHoldUi.Done(outcome)
                }
            }
        } finally {
            running = false
            // Cancelled mid-flight (screen left): the outcome is unknown, so offer a retry with the same key.
            if (_ui.value == ServerHoldUi.Pending) _ui.value = ServerHoldUi.Uncertain(null)
        }
    }

    /** The user left the result (checkout opened or notice dismissed). */
    fun consume() {
        if (_ui.value is ServerHoldUi.Done) _ui.value = ServerHoldUi.Idle
    }

    private fun clear() {
        saved.remove<String>(KEY_KEY)
        saved.remove<String>(KEY_EVENT)
        saved.remove<List<SeatId>>(KEY_SEATS)
    }

    private companion object {
        const val KEY_KEY = "hold.key"
        const val KEY_EVENT = "hold.event"
        const val KEY_SEATS = "hold.seats"
    }
}
