package io.github.sotsuba.yotsubastp.model

/**
 * Immutable physical layout of a venue. Contains no inventory, pricing or selection state.
 * [sections] and [stage] are optional drawing aids (empty for the plain grid layouts); [zoneAreas] may be empty too.
 */
data class StadiumLayout(
    val id: String,
    val worldBounds: WorldRect,
    val field: WorldRect,
    val zones: List<Zone>,
    val zoneAreas: Map<ZoneId, WorldRect>,
    val aisles: List<WorldRect>,
    val seats: List<Seat>,
    val sections: List<LayoutSection> = emptyList(),
    val stage: Stage? = null,
    val gates: List<LayoutGate> = emptyList(),
)
