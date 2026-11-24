package io.github.sotsuba.yotsubastp.fixtures

import io.github.sotsuba.yotsubastp.layout.GridStand
import io.github.sotsuba.yotsubastp.layout.buildStand
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import io.github.sotsuba.yotsubastp.model.Zone
import io.github.sotsuba.yotsubastp.model.ZoneCategory

/** Landscape 300 x 200 world, 2 zones, 12 seats: proves nothing assumes the default venue. */
object TinyLayout {
    fun layout(): StadiumLayout {
        val left = Zone("left", "Left", ZoneCategory.STANDARD)
        val right = Zone("right", "Right", ZoneCategory.VIP)
        val stands = listOf(
            GridStand(left, WorldPoint(20f, 65f), 3, 2, 40f, 30f, "L"),
            GridStand(right, WorldPoint(170f, 65f), 3, 2, 40f, 30f, "R"),
        )
        return StadiumLayout(
            id = "tiny",
            worldBounds = WorldRect(0f, 0f, 300f, 200f),
            field = WorldRect(135f, 65f, 165f, 135f),
            zones = stands.map { it.zone },
            zoneAreas = stands.associate { it.zone.id to it.area },
            aisles = emptyList(),
            seats = stands.flatMap(::buildStand),
        )
    }
}
