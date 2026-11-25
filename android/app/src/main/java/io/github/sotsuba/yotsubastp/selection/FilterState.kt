package io.github.sotsuba.yotsubastp.selection

import io.github.sotsuba.yotsubastp.model.Seat
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.ZoneId

/**
 * Local view filter: zone chip + seat-label search + statuses hidden from the legend. Never touches selection or inventory.
 * [zoneId] null = all zones; blank [query] = no text filter; empty [hiddenStatuses] = every status shown.
 */
data class FilterState(
    val zoneId: ZoneId? = null,
    val query: String = "",
    val hiddenStatuses: Set<SeatStatus> = emptySet(),
) {
    val isEmpty: Boolean get() = zoneId == null && query.isBlank() && hiddenStatuses.isEmpty()

    fun matches(seat: Seat, status: SeatStatus): Boolean =
        status !in hiddenStatuses &&
            (zoneId == null || seat.zoneId == zoneId) &&
            (query.isBlank() || seat.label.contains(query.trim(), ignoreCase = true))
}
