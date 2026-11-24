package io.github.sotsuba.yotsubastp.ui

import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout

/** Everything the map needs to draw: immutable layout, inventory, and the local selection. */
data class UiState(
    val layout: StadiumLayout,
    val statuses: Map<SeatId, SeatStatus>,
    val selectedIds: Set<SeatId>,
)
