package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.model.LayoutGate
import io.github.sotsuba.yotsubastp.model.LayoutSection
import io.github.sotsuba.yotsubastp.model.Seat
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatShape
import io.github.sotsuba.yotsubastp.model.SectionTier
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.Venue
import io.github.sotsuba.yotsubastp.model.WorldRect
import io.github.sotsuba.yotsubastp.model.Zone
import io.github.sotsuba.yotsubastp.model.ZoneCategory

/**
 * Turns a catalog [Venue] into the [StadiumLayout] the map draws. Zones are the venue's tiers (Floor / Lower / Upper):
 * the filter chips come from them, while sections (with outline and label) carry the physical blocks.
 * A seat is a circle of the venue's seat radius; its id and label are "section-row-number", e.g. "101-2-5".
 */
object VenueLayoutBuilder {
    fun seatId(sectionId: String, row: Int, number: Int): SeatId = "$sectionId-$row-$number"

    fun build(venue: Venue): StadiumLayout {
        val zones = SectionTier.entries
            .filter { tier -> venue.sections.any { it.tier == tier } }
            .map { tier -> Zone(tier.zoneId(), tier.zoneName(), tier.zoneCategory()) }
        val r = venue.seatRadius
        val seats = buildList {
            for (section in venue.sections) {
                for (row in 1..section.rowSeats.size) {
                    for (n in 1..section.rowSeats[row - 1]) {
                        val c = SectionGeometry.seatCenter(venue, section, row, n)
                        val id = seatId(section.id, row, n)
                        add(Seat(id, id, section.tier.zoneId(), WorldRect(c.x - r, c.y - r, c.x + r, c.y + r), SeatShape.CIRCLE))
                    }
                }
            }
        }
        return StadiumLayout(
            id = venue.id,
            worldBounds = venue.bounds,
            field = venue.stage?.rect ?: WorldRect(0f, 0f, 0f, 0f),
            zones = zones,
            zoneAreas = emptyMap(), // sections are drawn individually; tiers are not rectangles
            aisles = emptyList(),
            seats = seats,
            sections = venue.sections.map {
                LayoutSection(it.id, it.tier.zoneId(), it.label, SectionGeometry.outline(venue, it), SectionGeometry.labelPos(venue, it))
            },
            stage = venue.stage,
            gates = venue.gates.map { LayoutGate(it.id, SectionGeometry.point(venue, it.angleDeg, venue.gateRadius)) },
        )
    }

    private fun SectionTier.zoneId() = name.lowercase()

    // Fallback names; the UI shows localized names by zone id (TicketCardAdapter, PassFragment).
    private fun SectionTier.zoneName() = when (this) {
        SectionTier.FLOOR -> "Floor"
        SectionTier.LOWER -> "Lower"
        SectionTier.UPPER -> "Upper"
    }

    private fun SectionTier.zoneCategory() = when (this) {
        SectionTier.FLOOR -> ZoneCategory.STANDING
        SectionTier.LOWER, SectionTier.UPPER -> ZoneCategory.STANDARD
    }
}
