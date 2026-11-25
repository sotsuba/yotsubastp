package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.fixtures.GridStadium
import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.fixtures.TinyLayout
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.viewport.ScreenPoint
import io.github.sotsuba.yotsubastp.viewport.Viewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HitTesterTest {
    private val layout = GridStadium.layout()
    private val tester = HitTester(layout)
    private val seat = layout.seats[5]
    private val center = seat.bounds.let { WorldPoint((it.left + it.right) / 2f, (it.top + it.bottom) / 2f) }

    @Test fun centerHits() = assertEquals(seat.id, tester.seatAt(center, 12f))

    @Test fun edgeHitsAndFarOutsideMisses() {
        assertEquals(seat.id, tester.seatAt(WorldPoint(seat.bounds.left, center.y), 16f)) // seat edge, 15 from center
        assertNull(tester.seatAt(WorldPoint(center.x, center.y + 5000f), 12f)) // nowhere near
    }

    @Test fun betweenSeatsBeyondToleranceIsNone() {
        val next = layout.seats[6].bounds // pitch 40, size 30: midpoint is 20 from both centers
        val mid = WorldPoint(center.x + 20f, center.y)
        assertEquals(next.top, seat.bounds.top, 0f) // same row
        assertNull(tester.seatAt(mid, 4f)) // gap is 10, so 5 from each seat
    }

    @Test fun cornerAndEdgeHitAtAnyZoomWithSmallTolerance() {
        val b = seat.bounds
        assertEquals(seat.id, tester.seatAt(WorldPoint(b.left + 0.5f, b.top + 0.5f), 4f)) // inside corner
        assertEquals(seat.id, tester.seatAt(WorldPoint(b.left - 2f, b.top - 2f), 4f)) // just outside corner
        assertNull(tester.seatAt(WorldPoint(b.left - 6f, b.top - 6f), 4f)) // too far outside
    }

    @Test fun betweenSeatsWithinToleranceIsNearer() {
        val p = WorldPoint(center.x + 12f, center.y) // 12 from seat 5, 28 from seat 6
        assertEquals(layout.seats[5].id, tester.seatAt(p, 30f))
    }

    @Test fun exactTieGoesToLowestIndex() {
        assertEquals(layout.seats[5].id, tester.seatAt(WorldPoint(center.x + 20f, center.y), 30f))
    }

    @Test fun hitsAreCorrectAfterPanAndZoom() {
        var vp = Viewport.fit(360f, 520f, layout.worldBounds, 16f)
        vp = vp.zoomAround(ScreenPoint(100f, 200f), 3f, vp.scale, vp.scale * 6f).panBy(-37f, 21f)
        val onScreen = vp.worldToScreen(center)
        val world = vp.screenToWorld(onScreen)
        assertEquals(seat.id, tester.seatAt(world, 12f / vp.scale))
    }

    @Test fun worksOnTinyLayout() {
        val tiny = TinyLayout.layout()
        val s = tiny.seats[7]
        val c = WorldPoint((s.bounds.left + s.bounds.right) / 2f, (s.bounds.top + s.bounds.bottom) / 2f)
        assertEquals(s.id, HitTester(tiny).seatAt(c, 5f))
        assertNull(HitTester(tiny).seatAt(WorldPoint(0f, 0f), 5f))
    }

    // --- round seats on the arena (circle distance, not bounds) ---
    private val arena = TestCatalog.featured().layout
    private val arenaTester = HitTester(arena)
    // Outer row of the upper tier, straight below the venue center: nothing lies beyond it, and +y is "outward".
    private val round = arena.seats.first { it.id == "205-2-3" }
    private val roundCenter = round.bounds.let { WorldPoint((it.left + it.right) / 2f, (it.top + it.bottom) / 2f) }
    private val radius = round.bounds.width / 2f

    @Test fun roundSeatHitsAtCenterAndWithinToleranceOfTheRim() {
        assertEquals(round.id, arenaTester.seatAt(roundCenter, 1f))
        assertEquals(round.id, arenaTester.seatAt(WorldPoint(roundCenter.x, roundCenter.y + radius + 3f), 4f))
        assertNull(arenaTester.seatAt(WorldPoint(roundCenter.x, roundCenter.y + radius + 5f), 4f))
    }

    @Test fun roundSeatDoesNotHitInTheCornerOfItsBoundingSquare() {
        val corner = WorldPoint(roundCenter.x + radius, roundCenter.y + radius) // inside the bounds, 2.9 outside the rim
        assertNull(arenaTester.seatAt(corner, 2f)) // a square seat would hit here at distance 0
        assertEquals(round.id, arenaTester.seatAt(corner, 3f))
    }

    @Test fun gapBetweenNeighbouringRoundSeatsNeedsToleranceAndTiesGoToTheLowerIndex() {
        val next = arena.seats[arena.seats.indexOf(round) + 1] // same row, seatGap 18, so the rims are 4 apart
        val nc = next.bounds.let { WorldPoint((it.left + it.right) / 2f, (it.top + it.bottom) / 2f) }
        val mid = WorldPoint((roundCenter.x + nc.x) / 2f, (roundCenter.y + nc.y) / 2f) // 2 from each rim
        assertNull(arenaTester.seatAt(mid, 1f))
        assertEquals(round.id, arenaTester.seatAt(mid, 3f)) // equal distance: lowest index wins
    }

    @Test fun everyArenaSeatIsFoundAtItsOwnCenterAfterPanAndZoom() {
        var vp = Viewport.fit(720f, 1400f, arena.worldBounds, 16f)
        vp = vp.zoomAround(ScreenPoint(300f, 500f), 2.5f, vp.scale, vp.scale * 12f).panBy(-41f, 17f)
        for (seat in arena.seats) {
            val c = seat.bounds.let { WorldPoint((it.left + it.right) / 2f, (it.top + it.bottom) / 2f) }
            val world = vp.screenToWorld(vp.worldToScreen(c))
            assertEquals(seat.id, arenaTester.seatAt(world, 12f / vp.scale))
        }
    }
}
