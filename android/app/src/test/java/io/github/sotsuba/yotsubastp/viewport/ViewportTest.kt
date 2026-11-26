package io.github.sotsuba.yotsubastp.viewport

import io.github.sotsuba.yotsubastp.fixtures.TinyLayout
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportTest {
    private val eps = 1e-3f

    @Test fun roundTripWorldToScreenToWorld() {
        val vp = Viewport(scale = 0.5f, offsetX = 12f, offsetY = -7f)
        for (p in listOf(WorldPoint(0f, 0f), WorldPoint(700f, 1000f), WorldPoint(-30f, 45.5f), WorldPoint(123.4f, 567.8f))) {
            val back = vp.screenToWorld(vp.worldToScreen(p))
            assertEquals(p.x, back.x, eps)
            assertEquals(p.y, back.y, eps)
        }
    }

    @Test fun worldToScreenFollowsFormula() {
        val s = Viewport(2f, 10f, 20f).worldToScreen(WorldPoint(3f, 4f))
        assertEquals(16f, s.x, eps)
        assertEquals(28f, s.y, eps)
    }

    @Test fun lerpEndpointsAndMidpoint() {
        val a = Viewport(1f, 10f, 20f)
        val b = Viewport(3f, -30f, 60f)
        val start = a.lerp(b, 0f)
        val end = a.lerp(b, 1f)
        val mid = a.lerp(b, 0.5f)
        assertEquals(a.scale, start.scale, eps)
        assertEquals(a.offsetX, start.offsetX, eps)
        assertEquals(b.scale, end.scale, eps)
        assertEquals(b.offsetX, end.offsetX, eps)
        assertEquals(b.offsetY, end.offsetY, eps)
        assertEquals(2f, mid.scale, eps)
        assertEquals(-10f, mid.offsetX, eps)
        assertEquals(40f, mid.offsetY, eps)
    }

    @Test fun centerOnPutsWorldPointAtVisibleCenter() {
        val visible = ScreenRect(0f, 100f, 400f, 700f) // center (200, 400)
        val vp = Viewport(2f, 5f, 5f).centerOn(WorldPoint(30f, 40f), visible)
        val s = vp.worldToScreen(WorldPoint(30f, 40f))
        assertEquals(200f, s.x, eps)
        assertEquals(400f, s.y, eps)
        assertEquals(2f, vp.scale, eps)
    }

    @Test fun centerOnWithNewScaleKeepsPointCentered() {
        val visible = ScreenRect(10f, 20f, 110f, 220f)
        val vp = Viewport(1f, 0f, 0f).centerOn(WorldPoint(7f, 9f), visible, newScale = 4f)
        val s = vp.worldToScreen(WorldPoint(7f, 9f))
        assertEquals(60f, s.x, eps)
        assertEquals(120f, s.y, eps)
        assertEquals(4f, vp.scale, eps)
    }

    private fun assertCenteredAndVisible(vp: Viewport, viewW: Float, viewH: Float, world: WorldRect, padding: Float) {
        val tl = vp.worldToScreen(WorldPoint(world.left, world.top))
        val br = vp.worldToScreen(WorldPoint(world.right, world.bottom))
        // fully visible, inside the padded area
        assertTrue(tl.x >= padding - eps && tl.y >= padding - eps)
        assertTrue(br.x <= viewW - padding + eps && br.y <= viewH - padding + eps)
        // centered: equal margins on both sides
        assertEquals(tl.x, viewW - br.x, eps)
        assertEquals(tl.y, viewH - br.y, eps)
        // as large as possible: touches the padded area on at least one axis
        val fillsWidth = kotlin.math.abs(br.x - tl.x - (viewW - 2 * padding)) < eps
        val fillsHeight = kotlin.math.abs(br.y - tl.y - (viewH - 2 * padding)) < eps
        assertTrue(fillsWidth || fillsHeight)
    }

    @Test fun fitPortraitWorldInPortraitView() {
        val world = WorldRect(0f, 0f, 700f, 1000f)
        val vp = Viewport.fit(360f, 520f, world, padding = 0f)
        assertEquals(0.514f, vp.scale, 0.001f) // limited by width: 360 / 700
        assertCenteredAndVisible(vp, 360f, 520f, world, 0f)
    }

    @Test fun fitLandscapeWorldInPortraitView() {
        val world = WorldRect(0f, 0f, 300f, 200f)
        val vp = Viewport.fit(360f, 520f, world, padding = 0f)
        assertEquals(1.2f, vp.scale, eps)
        assertCenteredAndVisible(vp, 360f, 520f, world, 0f)
    }

    @Test fun fitWithPaddingAndNonZeroOrigin() {
        val world = WorldRect(100f, -50f, 800f, 950f)
        val vp = Viewport.fit(520f, 360f, world, padding = 16f)
        assertCenteredAndVisible(vp, 520f, 360f, world, 16f)
    }

    // --- pan / zoom / clamp (M1.4) ---
    private val world = WorldRect(0f, 0f, 700f, 1000f)
    private val viewW = 360f
    private val viewH = 520f

    @Test fun panByShiftsOffsetOnly() {
        val vp = Viewport(2f, 10f, 20f).panBy(5f, -8f)
        assertEquals(Viewport(2f, 15f, 12f), vp)
    }

    @Test fun zoomKeepsFocalWorldPointFixedWhenNotClamped() {
        val vp = Viewport(1f, 30f, 40f)
        val focus = ScreenPoint(200f, 150f)
        val before = vp.screenToWorld(focus)
        val zoomed = vp.zoomAround(focus, 2.5f, minScale = 0.5f, maxScale = 10f)
        assertEquals(2.5f, zoomed.scale, eps)
        val after = zoomed.screenToWorld(focus)
        assertEquals(before.x, after.x, eps)
        assertEquals(before.y, after.y, eps)
    }

    @Test fun zoomScaleNeverLeavesMinMax() {
        var vp = Viewport(1f, 0f, 0f)
        repeat(20) { vp = vp.zoomAround(ScreenPoint(100f, 100f), 1.7f, 0.5f, 4f) }
        assertEquals(4f, vp.scale, eps)
        repeat(40) { vp = vp.zoomAround(ScreenPoint(100f, 100f), 0.6f, 0.5f, 4f) }
        assertEquals(0.5f, vp.scale, eps)
    }

    @Test fun zoomWithMovedFocusPansByTheFocusDelta() {
        // pinch: fingers' center moves from `from` to `to` while zooming; world point under `from` lands under `to`
        val vp = Viewport(1f, 0f, 0f)
        val from = ScreenPoint(100f, 100f)
        val to = ScreenPoint(130f, 90f)
        val anchor = vp.screenToWorld(from)
        val zoomed = vp.zoomAround(from, 2f, 0.5f, 10f, to)
        val landed = zoomed.worldToScreen(anchor)
        assertEquals(to.x, landed.x, eps)
        assertEquals(to.y, landed.y, eps)
    }

    @Test fun clampLimitsExtremePan() {
        val zoomed = Viewport.fit(viewW, viewH, world).zoomAround(ScreenPoint(180f, 260f), 4f, 0.1f, 10f)
        for ((dx, dy) in listOf(5000f to 5000f, -5000f to -5000f, 5000f to -5000f)) {
            val c = zoomed.panBy(dx, dy).clamp(viewW, viewH, world)
            // view stays fully covered: no empty edge, map never leaves
            val tl = c.worldToScreen(WorldPoint(world.left, world.top))
            val br = c.worldToScreen(WorldPoint(world.right, world.bottom))
            assertTrue(tl.x <= eps && tl.y <= eps)
            assertTrue(br.x >= viewW - eps && br.y >= viewH - eps)
        }
    }

    @Test fun clampLeavesInBoundsViewportAndCentersSmallMap() {
        val zoomed = Viewport.fit(viewW, viewH, world).zoomAround(ScreenPoint(180f, 260f), 4f, 0.1f, 10f)
        val inside = zoomed.panBy(-10f, -10f).clamp(viewW, viewH, world)
        assertEquals(zoomed.panBy(-10f, -10f), inside) // already valid, untouched
        val fit = Viewport.fit(viewW, viewH, world)
        val recentered = fit.panBy(40f, -40f).clamp(viewW, viewH, world) // smaller than view: recentered
        assertEquals(fit.offsetX, recentered.offsetX, eps)
        assertEquals(fit.offsetY, recentered.offsetY, eps)
    }

    @Test fun fitClampZoomOnLandscapeTinyLayout() {
        val b = TinyLayout.layout().worldBounds
        val fit = Viewport.fit(viewW, viewH, b, padding = 16f)
        assertCenteredAndVisible(fit, viewW, viewH, b, 16f)
        val zoomed = fit.zoomAround(ScreenPoint(50f, 50f), 100f, fit.scale, fit.scale * 8f)
        assertEquals(fit.scale * 8f, zoomed.scale, eps)
        val c = zoomed.panBy(9999f, 9999f).clamp(viewW, viewH, b)
        val tl = c.worldToScreen(WorldPoint(b.left, b.top))
        val br = c.worldToScreen(WorldPoint(b.right, b.bottom))
        assertTrue(tl.x <= eps && tl.y <= eps)
        assertTrue(br.x >= viewW - eps && br.y >= viewH - eps)
        // below fit scale is refused by min
        assertEquals(fit.scale, fit.zoomAround(ScreenPoint(0f, 0f), 0.1f, fit.scale, fit.scale * 8f).scale, eps)
    }

    @Test fun fitAndClampRespectTopOverlay() {
        val top = 100f
        val fit = Viewport.fit(viewW, viewH, world, padding = 0f, top = top)
        val topEdge = fit.worldToScreen(io.github.sotsuba.yotsubastp.model.WorldPoint(world.left, world.top)).y
        assertTrue(topEdge >= top - 0.01f) // whole map sits below the overlay
        val zoomed = fit.zoomAround(ScreenPoint(180f, 300f), 4f, 0.1f, 10f)
        val c = zoomed.panBy(0f, 9999f).clamp(viewW, viewH, world, top)
        assertEquals(top, c.worldToScreen(io.github.sotsuba.yotsubastp.model.WorldPoint(world.left, world.top)).y, 0.01f)
    }

    @Test fun fitAndClampStayBetweenTopAndBottomOverlays() {
        val world = WorldRect(0f, 0f, 700f, 1000f)
        val (viewW, viewH, top, bottom) = listOf(900f, 720f, 72f, 144f)
        val fit = Viewport.fit(viewW, viewH, world, padding = 0f, top = top, bottom = bottom)
        val tl = fit.worldToScreen(WorldPoint(world.left, world.top))
        val br = fit.worldToScreen(WorldPoint(world.right, world.bottom))
        assertEquals(top, tl.y, eps) // height-limited: fills exactly the area between the overlays
        assertEquals(viewH - bottom, br.y, eps)
        // zoomed in, a pan far up must still leave the world's bottom edge at the bottom overlay, not under it
        val zoomed = fit.zoomAround(ScreenPoint(450f, 360f), 3f, 0.1f, 10f).panBy(0f, -100_000f)
            .clamp(viewW, viewH, world, top, bottom)
        assertEquals(viewH - bottom, zoomed.worldToScreen(WorldPoint(0f, world.bottom)).y, eps)
    }

    // T2.22.4: keep the view across a size / inset change (portrait 1080x2000 → landscape 2000x1080).
    private val rWorld = WorldRect(0f, 0f, 700f, 1000f)
    private val rMax = 20f

    private fun rFit(w: Float, h: Float, top: Float, bottom: Float) = Viewport.fit(w, h, rWorld, 16f, top, bottom)

    /** Zoomed portrait view and its fit, center and ratio, as the map view would save them. */
    private fun rotate(zoom: Float, focus: WorldPoint): Pair<Viewport, Viewport> {
        val oldFit = rFit(1080f, 2000f, 120f, 300f)
        val oldVisible = ScreenRect(0f, 120f, 1080f, 2000f - 300f)
        val old = Viewport(1f, 0f, 0f).centerOn(focus, oldVisible, oldFit.scale * zoom)
            .clamp(1080f, 2000f, rWorld, 120f, 300f)
        val center = old.visibleCenter(oldVisible)
        val newFit = rFit(2000f, 1080f, 80f, 200f)
        val restored = Viewport.restore(center, old.scale / oldFit.scale, newFit, rMax, 2000f, 1080f, rWorld, 80f, 200f)
        return old to restored
    }

    @Test fun restoreKeepsVisibleCenter() {
        val focus = WorldPoint(350f, 500f)
        val (_, restored) = rotate(zoom = 4f, focus = focus)
        val c = restored.visibleCenter(ScreenRect(0f, 80f, 2000f, 1080f - 200f))
        assertEquals(focus.x, c.x, 0.01f)
        assertEquals(focus.y, c.y, 0.01f)
    }

    @Test fun restoreKeepsZoomRelativeToFit() {
        val (_, restored) = rotate(zoom = 4f, focus = WorldPoint(350f, 500f))
        assertEquals(4f, restored.scale / rFit(2000f, 1080f, 80f, 200f).scale, eps)
    }

    @Test fun restoreAtFitStaysFit() {
        val oldFit = rFit(1080f, 2000f, 120f, 300f)
        val center = oldFit.visibleCenter(ScreenRect(0f, 120f, 1080f, 1700f))
        val newFit = rFit(2000f, 1080f, 80f, 200f)
        val restored = Viewport.restore(center, oldFit.scale / oldFit.scale, newFit, rMax, 2000f, 1080f, rWorld, 80f, 200f)
        assertEquals(newFit, restored)
        // below fit (should not happen, but never zooms out past fit)
        assertEquals(newFit, Viewport.restore(center, 0.5f, newFit, rMax, 2000f, 1080f, rWorld, 80f, 200f))
    }

    @Test fun restoreLimitsScaleToMax() {
        val newFit = rFit(2000f, 1080f, 80f, 200f)
        val restored = Viewport.restore(WorldPoint(350f, 500f), 1_000f, newFit, rMax, 2000f, 1080f, rWorld, 80f, 200f)
        assertEquals(rMax, restored.scale, eps)
    }

    @Test fun restoreClampsAtTheEdge() {
        // a saved center on the world's top-left corner: centering it would show empty space, so the clamp pulls it in
        val newFit = rFit(2000f, 1080f, 80f, 200f)
        val restored = Viewport.restore(WorldPoint(0f, 0f), 6f, newFit, rMax, 2000f, 1080f, rWorld, 80f, 200f)
        val tl = restored.worldToScreen(WorldPoint(rWorld.left, rWorld.top))
        assertEquals(0f, tl.x, eps) // world's left edge at the view's left edge
        assertEquals(80f, tl.y, eps) // world's top edge at the top overlay
        assertEquals(restored, restored.clamp(2000f, 1080f, rWorld, 80f, 200f))
    }

    // T2.22.6: a gesture that changes nothing must give an equal viewport, so the view can skip the redraw.
    @Test fun zoomPastLimitReturnsTheSameViewport() {
        val vp = Viewport(4f, -123.4f, 56.7f)
        val focus = ScreenPoint(333.3f, 777.7f)
        assertEquals(vp, vp.zoomAround(focus, 1.25f, 1f, 4f)) // at max, zooming in
        val atMin = Viewport(1f, 10.1f, -3.3f)
        assertEquals(atMin, atMin.zoomAround(focus, 0.8f, 1f, 4f)) // at min, zooming out
    }

    @Test fun panAgainstTheEdgeClampsToTheSameViewport() {
        val world = WorldRect(0f, 0f, 700f, 1000f)
        val atEdge = Viewport.fit(1080f, 2000f, world).zoomAround(ScreenPoint(540f, 1000f), 3f, 0.1f, 10f)
            .panBy(100_000f, 0f).clamp(1080f, 2000f, world)
        assertEquals(atEdge, atEdge.panBy(50f, 0f).clamp(1080f, 2000f, world))
    }
}
