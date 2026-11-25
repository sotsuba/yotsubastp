package io.github.sotsuba.yotsubastp.ui

import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.selection.FilterState

/** Everything the map needs to draw: immutable layout, inventory, the local selection and the local filter. */
data class UiState(
    val layout: StadiumLayout,
    val statuses: Map<SeatId, SeatStatus>,
    val selectedIds: Set<SeatId>,
    val filter: FilterState = FilterState(),
) {
    /** Seats matching [filter]; 0 drives the empty state. */
    val matchCount: Int = layout.seats.count(filter::matches)
}
