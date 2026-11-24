package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import io.github.sotsuba.yotsubastp.model.Zone
import io.github.sotsuba.yotsubastp.model.ZoneCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class GridStandTest {
    private val zone = Zone("z", "Zone", ZoneCategory.STANDARD)
    private val spec = GridStand(zone, WorldPoint(10f, 20f), cols = 4, rows = 3, pitch = 40f, seatSize = 30f, labelPrefix = "Q")
    private val seats = buildStand(spec)

    @Test
    fun countIsColsTimesRows() = assertEquals(12, seats.size)

    @Test
    fun labelsAndIdsFollowPrefixRowMajor() {
        assertEquals("Q-1", seats.first().id)
        assertEquals("Q-5", seats[4].label) // first seat of second row
        assertEquals("Q-12", seats.last().id)
        assertEquals(12, seats.map { it.id }.toSet().size)
        assertEquals(setOf("z"), seats.map { it.zoneId }.toSet())
    }

    @Test
    fun boundsSitOnPitchGrid() {
        assertEquals(WorldRect(10f, 20f, 40f, 50f), seats[0].bounds)
        assertEquals(WorldRect(50f, 20f, 80f, 50f), seats[1].bounds) // next col: +pitch
        assertEquals(WorldRect(10f, 60f, 40f, 90f), seats[4].bounds) // next row: +pitch
        assertEquals(WorldRect(10f, 20f, 160f, 130f), spec.area)
    }
}
