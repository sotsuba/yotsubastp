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
