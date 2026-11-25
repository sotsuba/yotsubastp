package io.github.sotsuba.yotsubastp.selection

import io.github.sotsuba.yotsubastp.model.Seat
import io.github.sotsuba.yotsubastp.model.ZoneId

/**
 * Local view filter: zone chip + seat-label search. Never touches selection or inventory.
 * [zoneId] null = all zones; blank [query] = no text filter.
 */
data class FilterState(val zoneId: ZoneId? = null, val query: String = "") {
    val isEmpty: Boolean get() = zoneId == null && query.isBlank()

    fun matches(seat: Seat): Boolean =
        (zoneId == null || seat.zoneId == zoneId) &&
            (query.isBlank() || seat.label.contains(query.trim(), ignoreCase = true))
}
