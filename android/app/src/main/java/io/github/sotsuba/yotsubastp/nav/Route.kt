package io.github.sotsuba.yotsubastp.nav

/**
 * Screens of the app. Events is the start screen and the root of the back stack (never on it); every other screen,
 * the seat map included, is pushed on top. Pure Kotlin; [encode]/[decode] carry a route in a fragment's arguments and
 * name its back stack entry.
 */
sealed interface Route {
    data class SeatMap(val eventId: String) : Route
    data object Events : Route
    data class EventDetail(val eventId: String) : Route
    data object Tickets : Route
    data object Account : Route

    /** The passes of one booking (QR, route to the seat); [purchased] = opened right after paying (success header). */
    data class Pass(val bookingId: String, val purchased: Boolean = false) : Route
    data class WaitingRoom(val eventId: String) : Route

    /**
     * Hold + checkout for [seatIds] of [eventId], held until [expiresAtMs] (elapsed-realtime clock). [requested] is how
     * many seats the hold asked for: more than [seatIds] after a partial hold the user chose to continue with ("3/4").
     */
    data class Checkout(val eventId: String, val seatIds: List<String>, val expiresAtMs: Long, val requested: Int = seatIds.size) : Route

    fun encode(): String = when (this) {
        is SeatMap -> "$MAP:$eventId"
        Events -> EVENTS
        is EventDetail -> "$DETAIL:$eventId"
        Tickets -> TICKETS
        Account -> ACCOUNT
        is Pass -> "$PASS:$bookingId" + if (purchased) "|1" else ""
        is WaitingRoom -> "$QUEUE:$eventId"
        is Checkout -> "$CHECKOUT:$eventId|${seatIds.joinToString(",")}|$expiresAtMs|$requested"
    }

    companion object {
        private const val MAP = "map"
        private const val EVENTS = "events"
        private const val DETAIL = "detail"
        private const val TICKETS = "tickets"
        private const val ACCOUNT = "account"
        private const val PASS = "pass"
        private const val QUEUE = "queue"
        private const val CHECKOUT = "checkout"

        fun decode(value: String): Route? {
            val name = value.substringBefore(':')
            val arg = value.substringAfter(':', "")
            return when (name) {
                MAP -> arg.takeIf { it.isNotEmpty() }?.let(::SeatMap)
                DETAIL -> arg.takeIf { it.isNotEmpty() }?.let(::EventDetail)
                QUEUE -> arg.takeIf { it.isNotEmpty() }?.let(::WaitingRoom)
                // 3 parts: saved by builds before "requested" existed (a back stack restored after an update).
                CHECKOUT -> arg.split('|').takeIf { (it.size == 3 || it.size == 4) && it[0].isNotEmpty() && it[1].isNotEmpty() }?.let { parts ->
                    val (event, seats, until) = parts
                    val ids = seats.split(',')
                    val requested = parts.getOrNull(3)?.let { asked -> asked.toIntOrNull()?.takeIf { it >= ids.size } ?: return null } ?: ids.size
                    until.toLongOrNull()?.let { Checkout(event, ids, it, requested) }
                }
                PASS -> arg.split('|').takeIf { it[0].isNotEmpty() && it.size <= 2 && (it.size == 1 || it[1] == "1") }
                    ?.let { Pass(it[0], purchased = it.size == 2) }
                EVENTS -> Events.takeIf { arg.isEmpty() }
                TICKETS -> Tickets.takeIf { arg.isEmpty() }
                ACCOUNT -> Account.takeIf { arg.isEmpty() }
                else -> null
            }
        }
    }
}

/** What the navigator does with the back stack. */
sealed interface NavOp {
    /** Open [route] on top of the current screen; back returns to it. */
    data class Push(val route: Route) : NavOp

    /** Pop back to [route], which is already on the back stack (e.g. detail → the map it was opened from). */
    data class PopTo(val route: Route) : NavOp

    /** Replace the screen on top with [route] (waiting room → map: back must not return to the line). */
    data class ReplaceTop(val route: Route) : NavOp

    /** Drop every screen above Events. */
    data object ToRoot : NavOp

    /** Drop every screen above Events, then open [top] over it (purchase → pass; a map of another event). */
    data class ResetAndPush(val top: Route) : NavOp

    /** Nothing to do (e.g. the screen is already on top: a double tap must not stack it twice). */
    data object None : NavOp
}

/** What system back does on the seat map. */
enum class MapBack { COLLAPSE_SHEET, LEAVE }

object NavRules {
    /**
     * Opening [target] over [stack] (the routes above Events, top last). Events pops to the root. A map already on
     * the stack is popped back to; a map of another event replaces the stack, so there is never more than one map; a
     * map opened from the waiting room replaces it; otherwise the map is pushed (detail → map, back → detail). The
     * waiting room of an event whose map is already open pops back to that map: the user is past the line.
     */
    fun open(stack: List<Route>, target: Route): NavOp = when {
        target == Route.Events -> NavOp.ToRoot
        target == stack.lastOrNull() -> NavOp.None
        target is Route.SeatMap -> when {
            target in stack -> NavOp.PopTo(target)
            stack.any { it is Route.SeatMap } -> NavOp.ResetAndPush(target)
            stack.lastOrNull() is Route.WaitingRoom -> NavOp.ReplaceTop(target)
            else -> NavOp.Push(target)
        }
        target is Route.WaitingRoom && Route.SeatMap(target.eventId) in stack -> NavOp.PopTo(Route.SeatMap(target.eventId))
        else -> NavOp.Push(target)
    }

    /** After a purchase the stack is cleared to Events and the new pass opens over it. */
    fun afterPurchase(bookingId: String): NavOp = NavOp.ResetAndPush(Route.Pass(bookingId, purchased = true))

    /** "Choose seats" on an event's detail: hot events go through the waiting room first, others open their map. */
    fun pick(eventId: String, hot: Boolean): Route = if (hot) Route.WaitingRoom(eventId) else Route.SeatMap(eventId)

    /** Back on the map collapses an expanded sheet first, then leaves the map (pops to the screen under it). */
    fun backOnMap(sheetExpanded: Boolean): MapBack = if (sheetExpanded) MapBack.COLLAPSE_SHEET else MapBack.LEAVE
}
