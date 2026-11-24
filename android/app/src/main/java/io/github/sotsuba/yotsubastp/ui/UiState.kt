package io.github.sotsuba.yotsubastp.ui

import io.github.sotsuba.yotsubastp.geometry.SeatId
import io.github.sotsuba.yotsubastp.geometry.StadiumLayout
import io.github.sotsuba.yotsubastp.inventory.SeatStatus

/** Everything the map needs to draw: immutable layout, inventory, and the local selection. */
data class UiState(
    val layout: StadiumLayout,
    val statuses: Map<SeatId, SeatStatus>,
    val selectedIds: Set<SeatId>,
)
