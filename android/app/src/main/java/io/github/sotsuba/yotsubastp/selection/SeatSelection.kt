package io.github.sotsuba.yotsubastp.selection

import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus

enum class Rejection { UNKNOWN_SEAT, BOOKED, LOCKED }

/** Pure selection rules: only AVAILABLE seats can be selected. */
object SeatSelection {
    /** Why [id] cannot be selected, or null when it can. */
    fun rejection(statuses: Map<SeatId, SeatStatus>, id: SeatId): Rejection? = when (statuses[id]) {
        null -> Rejection.UNKNOWN_SEAT
        SeatStatus.BOOKED -> Rejection.BOOKED
        SeatStatus.LOCKED -> Rejection.LOCKED
        SeatStatus.AVAILABLE -> null
    }

    /** [selected] with [id] added, or removed if it was already there. */
    fun toggled(selected: Set<SeatId>, id: SeatId): Set<SeatId> =
        if (id in selected) selected - id else selected + id
}
