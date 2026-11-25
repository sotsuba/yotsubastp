package io.github.sotsuba.yotsubastp.fixtures

import io.github.sotsuba.yotsubastp.layout.GridStand
import io.github.sotsuba.yotsubastp.layout.buildStand
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import io.github.sotsuba.yotsubastp.model.Zone
import io.github.sotsuba.yotsubastp.model.ZoneCategory

/** Plain rectangular grid fixture (the old exam layout): 700 x 1000 portrait world, vertical field, 200 square seats. */
object GridStadium {
    private const val PITCH = 40f
    private const val SEAT = 30f

    fun layout(): StadiumLayout {
        val stdA = Zone("std-a", "Standard A", ZoneCategory.STANDARD)
        val stdB = Zone("std-b", "Standard B", ZoneCategory.STANDARD)
        val vip = Zone("vip", "VIP", ZoneCategory.VIP)
        val standing = Zone("standing", "Standing", ZoneCategory.STANDING)

        val stands = listOf(
            GridStand(stdA, WorldPoint(20f, 105f), 4, 20, PITCH, SEAT, "A"),
            GridStand(stdB, WorldPoint(530f, 105f), 4, 20, PITCH, SEAT, "B"),
            GridStand(vip, WorldPoint(155f, 15f), 10, 2, PITCH, SEAT, "V"),
            GridStand(standing, WorldPoint(155f, 915f), 10, 2, PITCH, SEAT, "S"),
        )

        return StadiumLayout(
            id = "default",
            worldBounds = WorldRect(0f, 0f, 700f, 1000f),
            field = WorldRect(200f, 105f, 500f, 895f),
            zones = stands.map { it.zone },
            zoneAreas = stands.associate { it.zone.id to it.area },
            aisles = listOf(
                WorldRect(20f, 85f, 680f, 105f), // between VIP and sides
                WorldRect(20f, 895f, 680f, 915f), // between sides and Standing
                WorldRect(170f, 105f, 200f, 895f), // left of field
                WorldRect(500f, 105f, 530f, 895f), // right of field
            ),
            seats = stands.flatMap(::buildStand),
        )
    }
}
