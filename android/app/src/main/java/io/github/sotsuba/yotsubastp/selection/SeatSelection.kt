package io.github.sotsuba.yotsubastp.selection

import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus

enum class Rejection { UNKNOWN_SEAT, BOOKED, LOCKED, LIMIT_REACHED }

/** Pure selection rules: only AVAILABLE seats can be selected, and at most `limit` at once. */
object SeatSelection {
    /**
     * Why [id] cannot be toggled, or null when it can. Removing a selected seat is always allowed; adding one is
     * refused with [Rejection.LIMIT_REACHED] once [selected] holds [limit] seats.
     */
    fun rejection(
        statuses: Map<SeatId, SeatStatus>,
        id: SeatId,
        selected: Set<SeatId> = emptySet(),
        limit: Int = Int.MAX_VALUE,
    ): Rejection? = when (statuses[id]) {
        null -> Rejection.UNKNOWN_SEAT
        SeatStatus.BOOKED -> Rejection.BOOKED
        SeatStatus.LOCKED -> Rejection.LOCKED
        SeatStatus.AVAILABLE -> if (id !in selected && selected.size >= limit) Rejection.LIMIT_REACHED else null
    }

    /** [selected] with [id] added, or removed if it was already there. */
    fun toggled(selected: Set<SeatId>, id: SeatId): Set<SeatId> =
        if (id in selected) selected - id else selected + id
}
