package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.model.ArcSection
import io.github.sotsuba.yotsubastp.model.GridSection
import io.github.sotsuba.yotsubastp.model.Section
import io.github.sotsuba.yotsubastp.model.SectionOutline
import io.github.sotsuba.yotsubastp.model.Venue
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure port of the prototype's `V` helpers (design/prototype/prototype.html): where seats, outlines and labels are.
 * Math runs in Double and is rounded to Float once, so results match the prototype to ~1e-3.
 */
object SectionGeometry {
    private const val GRID_OUTLINE_PAD = 10f // outline extends this far above the first row and below the last
    private const val GRID_CORNER = 8f
    private const val ARC_OUTLINE_PAD = 9f // radial margin around the first and last row
    private const val LABEL_OFFSET = 26f // label sits this far past the last row

    /** Point at [deg] (0 = straight down, positive toward +x) and distance [radius] from the venue center. */
    fun point(venue: Venue, deg: Float, radius: Float): WorldPoint = polar(venue, deg.toDouble(), radius.toDouble())

    /** Center of seat [n] of [row] (both 1-based). Seat 1 is on the viewer's left when facing the stage. */
    fun seatCenter(venue: Venue, section: Section, row: Int, n: Int): WorldPoint {
        require(row in 1..section.rowSeats.size) { "Section ${section.id} has no row $row" }
        val count = section.rowSeats[row - 1]
        require(n in 1..count) { "Section ${section.id} row $row has no seat $n" }
        return when (section) {
            is GridSection -> {
                val span = ((count - 1) * section.gap).toDouble()
                WorldPoint(
                    (section.x + section.width / 2.0 - span / 2.0 + (n - 1) * section.gap).toFloat(),
                    section.y + (row - 1) * section.gap,
                )
            }
            is ArcSection -> {
                val radius = section.innerRadius + (row - 1) * section.rowGap.toDouble()
                val stepDeg = section.seatGap / radius * 180.0 / PI
                val mid = (section.startDeg + section.endDeg) / 2.0
                polar(venue, mid + ((count - 1) / 2.0 - (n - 1)) * stepDeg, radius)
            }
        }
    }

    fun outline(venue: Venue, section: Section): SectionOutline = when (section) {
        is GridSection -> {
            val height = (section.rowSeats.size - 1) * section.gap + 2 * GRID_OUTLINE_PAD
            SectionOutline.RoundedRect(
                WorldRect(section.x, section.y - GRID_OUTLINE_PAD, section.x + section.width, section.y - GRID_OUTLINE_PAD + height),
                GRID_CORNER,
            )
        }
        is ArcSection -> SectionOutline.ArcBand(
            center = venue.center,
            startDeg = section.startDeg,
            endDeg = section.endDeg,
            innerRadius = section.innerRadius - ARC_OUTLINE_PAD,
            outerRadius = lastRowRadius(section) + ARC_OUTLINE_PAD,
        )
    }

    fun labelPos(venue: Venue, section: Section): WorldPoint = when (section) {
        is GridSection -> WorldPoint(
            section.x + section.width / 2f,
            section.y + (section.rowSeats.size - 1) * section.gap + LABEL_OFFSET,
        )
        is ArcSection -> point(venue, (section.startDeg + section.endDeg) / 2f, lastRowRadius(section) + LABEL_OFFSET)
    }

    private fun lastRowRadius(section: ArcSection) = section.innerRadius + (section.rowSeats.size - 1) * section.rowGap

    private fun polar(venue: Venue, deg: Double, radius: Double): WorldPoint {
        val a = deg * PI / 180.0
        return WorldPoint((venue.center.x + radius * sin(a)).toFloat(), (venue.center.y + radius * cos(a)).toFloat())
    }
}
