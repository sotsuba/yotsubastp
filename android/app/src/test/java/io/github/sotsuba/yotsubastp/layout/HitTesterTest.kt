package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.data.mock.DefaultStadium
import io.github.sotsuba.yotsubastp.fixtures.TinyLayout
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.viewport.ScreenPoint
import io.github.sotsuba.yotsubastp.viewport.Viewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HitTesterTest {
    private val layout = DefaultStadium.layout()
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
}
