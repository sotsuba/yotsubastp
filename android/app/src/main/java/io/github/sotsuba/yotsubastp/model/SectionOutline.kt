package io.github.sotsuba.yotsubastp.model

/** Outline of a section, in world units. The renderer turns it into a cached Path; no android types here. */
sealed interface SectionOutline {
    data class RoundedRect(val rect: WorldRect, val radius: Float) : SectionOutline

    /**
     * Band between [innerRadius] and [outerRadius] around [center], from [startDeg] to [endDeg].
     * Angles follow the catalog: 0 = straight down (+y), positive toward +x ((cx + r sin a, cy + r cos a)).
     */
    data class ArcBand(
        val center: WorldPoint,
        val startDeg: Float,
        val endDeg: Float,
        val innerRadius: Float,
        val outerRadius: Float,
    ) : SectionOutline
}

/** A drawn section (block of seats) of a layout: its zone, label and outline. */
data class LayoutSection(
    val id: String,
    val zoneId: ZoneId,
    val label: String,
    val outline: SectionOutline,
    val labelAt: WorldPoint,
)

/** What sits in the middle of the venue: a performance stage, or a sports court (drawn with its markings). */
enum class StageKind { STAGE, COURT }

data class Stage(val rect: WorldRect, val label: String, val kind: StageKind = StageKind.STAGE)

/** Entrance gate: [id] drawn at [center]. */
data class LayoutGate(val id: String, val center: WorldPoint)
