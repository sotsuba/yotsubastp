package io.github.sotsuba.yotsubastp.viewport

import io.github.sotsuba.yotsubastp.geometry.WorldPoint
import io.github.sotsuba.yotsubastp.geometry.WorldRect

/** A point in screen pixels  */
data class ScreenPoint(val x: Float, val y: Float)

/** Immutable world↔screen transform: screen = world × scale + offset. */
data class Viewport(val scale: Float, val offsetX: Float, val offsetY: Float) {
    init {
        require(scale > 0f) { "scale must be positive: $scale" }
    }

    fun worldToScreen(p: WorldPoint) = ScreenPoint(p.x * scale + offsetX, p.y * scale + offsetY)

    fun screenToWorld(p: ScreenPoint) = WorldPoint((p.x - offsetX) / scale, (p.y - offsetY) / scale)

    fun panBy(dx: Float, dy: Float) = copy(offsetX = offsetX + dx, offsetY = offsetY + dy)

    /**
     * Scales by [factor] (result limited to [minScale]..[maxScale]) so the world point under [focus]
     * ends up under [to]. [to] defaults to [focus] (pure zoom); a different [to] adds a pan, which is
     * what a pinch whose fingers also move needs: anchor from the previous focus, offset from the current one.
     */
    fun zoomAround(
        focus: ScreenPoint,
        factor: Float,
        minScale: Float,
        maxScale: Float,
        to: ScreenPoint = focus,
    ): Viewport {
        val newScale = (scale * factor).coerceIn(minScale, maxOf(minScale, maxScale))
        val anchor = screenToWorld(focus)
        return Viewport(newScale, to.x - anchor.x * newScale, to.y - anchor.y * newScale)
    }

    /**
     * Keeps the map from leaving the screen. On an axis where the scaled map is smaller than the view it is
     * centered; otherwise the view must stay fully covered by the map (no empty edge).
     */
    fun clamp(viewW: Float, viewH: Float, worldBounds: WorldRect): Viewport =
        Viewport(
            scale,
            clampAxis(offsetX, viewW, worldBounds.left, worldBounds.right),
            clampAxis(offsetY, viewH, worldBounds.top, worldBounds.bottom),
        )

    private fun clampAxis(offset: Float, viewSize: Float, worldMin: Float, worldMax: Float): Float {
        val lo = viewSize - worldMax * scale // map's far edge at the view's far edge
        val hi = -worldMin * scale // map's near edge at the view's near edge
        return if (lo >= hi) (lo + hi) / 2f else offset.coerceIn(lo, hi)
    }

    companion object {
        /** Largest scale that shows all of [worldBounds] inside the view minus [padding] on each side, centered. */
        fun fit(viewW: Float, viewH: Float, worldBounds: WorldRect, padding: Float = 0f): Viewport {
            val availW = viewW - 2f * padding
            val availH = viewH - 2f * padding
            val scale = minOf(availW / worldBounds.width, availH / worldBounds.height)
            val offsetX = (viewW - worldBounds.width * scale) / 2f - worldBounds.left * scale
            val offsetY = (viewH - worldBounds.height * scale) / 2f - worldBounds.top * scale
            return Viewport(scale, offsetX, offsetY)
        }
    }
}
