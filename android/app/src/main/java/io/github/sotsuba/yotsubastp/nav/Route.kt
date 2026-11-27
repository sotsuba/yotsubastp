package io.github.sotsuba.yotsubastp.nav

/**
 * Screens of the app. The seat map is the hub: it is the root of the back stack and every other screen is opened
 * from it and pops back to it. Pure Kotlin; [encode]/[decode] carry a route in a fragment's arguments.
 */
sealed interface Route {
    data class SeatMap(val eventId: String) : Route
    data object Events : Route
    data class EventDetail(val eventId: String) : Route
    data object Tickets : Route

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
        is Pass -> "$PASS:$bookingId" + if (purchased) "|1" else ""
        is WaitingRoom -> "$QUEUE:$eventId"
        is Checkout -> "$CHECKOUT:$eventId|${seatIds.joinToString(",")}|$expiresAtMs|$requested"
    }

    companion object {
        private const val MAP = "map"
        private const val EVENTS = "events"
        private const val DETAIL = "detail"
        private const val TICKETS = "tickets"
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
                else -> null
            }
        }
    }
}

/** What the navigator does with the back stack. */
sealed interface NavOp {
    /** Open [route] on top of the current screen; back returns to it. */
    data class Push(val route: Route) : NavOp

    /** Drop every screen above the map and show [map] (switching event). */
    data class ResetTo(val map: Route.SeatMap) : NavOp

    /** Drop every screen above the map, show [map], then open [top] over it (after a purchase: tickets, back → map). */
    data class ResetAndPush(val map: Route.SeatMap, val top: Route) : NavOp

    /** Nothing to do (e.g. the screen is already on top: a double tap must not stack it twice). */
    data object None : NavOp
}

/** Result of picking an event on the Events screen. */
sealed interface Pick {
    /** Go to [route] now. */
    data class Go(val route: Route) : Pick

    /** Seats are selected for another event: ask first; on OK go to [route] (the old map and its selection are dropped). */
    data class Confirm(val route: Route) : Pick
}

/** What system back does on the seat map. */
enum class MapBack { COLLAPSE_SHEET, EXIT }

object NavRules {
    /** Cold start: the map of the last chosen event, or the featured event the first time (or if it no longer exists). */
    fun start(remembered: String?, eventIds: Collection<String>, featuredId: String): Route.SeatMap =
        Route.SeatMap(remembered?.takeIf { it in eventIds } ?: featuredId)

    /** Opening [target] while [current] is on top. A map route always resets the stack: the map is never stacked. */
    fun open(current: Route?, target: Route): NavOp = when {
        target is Route.SeatMap -> NavOp.ResetTo(target)
        target == current -> NavOp.None
        else -> NavOp.Push(target)
    }

    /** After a purchase the stack is cleared to the map of the event bought for, and the new pass opens over it. */
    fun afterPurchase(eventId: String, bookingId: String): NavOp =
        NavOp.ResetAndPush(Route.SeatMap(eventId), Route.Pass(bookingId, purchased = true))

    /**
     * Picking event [eventId] on the Events screen while the map shows [mapEventId] with [selectedCount] seats selected.
     * The same event returns to its map as it was. Another event: hot events go through the waiting room first;
     * a non-empty selection (it belongs to the old event) is only dropped after the user confirms.
     */
    fun pick(eventId: String, hot: Boolean, mapEventId: String?, selectedCount: Int): Pick {
        if (eventId == mapEventId) return Pick.Go(Route.SeatMap(eventId))
        val route = if (hot) Route.WaitingRoom(eventId) else Route.SeatMap(eventId)
        return if (selectedCount > 0) Pick.Confirm(route) else Pick.Go(route)
    }

    /** Back on the map collapses an expanded sheet first, then leaves the app. */
    fun backOnMap(sheetExpanded: Boolean): MapBack = if (sheetExpanded) MapBack.COLLAPSE_SHEET else MapBack.EXIT
}
