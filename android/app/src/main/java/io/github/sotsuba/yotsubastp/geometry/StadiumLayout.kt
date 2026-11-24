package io.github.sotsuba.yotsubastp.geometry

/** Immutable physical layout of a venue. Contains no inventory, pricing or selection state. */
data class StadiumLayout(
    val id: String,
    val worldBounds: WorldRect,
    val field: WorldRect,
    val zones: List<Zone>,
    val zoneAreas: Map<ZoneId, WorldRect>,
    val aisles: List<WorldRect>,
    val seats: List<Seat>,
)
