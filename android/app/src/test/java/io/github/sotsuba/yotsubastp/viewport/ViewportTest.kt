package io.github.sotsuba.yotsubastp.viewport

import io.github.sotsuba.yotsubastp.geometry.WorldPoint
import io.github.sotsuba.yotsubastp.geometry.WorldRect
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
}
