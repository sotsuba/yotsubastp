package io.github.sotsuba.yotsubastp.viewport

import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect

/** A point in screen pixels  */
data class ScreenPoint(val x: Float, val y: Float)

/** A rectangle in screen pixels (e.g. the part of the map not covered by overlays). */
data class ScreenRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/** Immutable world↔screen transform: screen = world × scale + offset. */
data class Viewport(val scale: Float, val offsetX: Float, val offsetY: Float) {
    init {
        require(scale > 0f) { "scale must be positive: $scale" }
    }

    fun worldToScreen(p: WorldPoint) = ScreenPoint(p.x * scale + offsetX, p.y * scale + offsetY)

    fun screenToWorld(p: ScreenPoint) = WorldPoint((p.x - offsetX) / scale, (p.y - offsetY) / scale)

    /** Linear blend towards [target]: t = 0 gives this, t = 1 gives [target]. */
    fun lerp(target: Viewport, t: Float) = Viewport(
        scale + (target.scale - scale) * t,
        offsetX + (target.offsetX - offsetX) * t,
        offsetY + (target.offsetY - offsetY) * t,
    )

    /** Same scale (or [newScale]), panned so [world] lands at the center of [visible]. Not clamped: callers clamp. */
    fun centerOn(world: WorldPoint, visible: ScreenRect, newScale: Float = scale) = Viewport(
        newScale,
        visible.centerX - world.x * newScale,
        visible.centerY - world.y * newScale,
    )

    fun panBy(dx: Float, dy: Float) = copy(offsetX = offsetX + dx, offsetY = offsetY + dy)

    /** World point shown at the center of [visible] (the area not covered by overlays). */
    fun visibleCenter(visible: ScreenRect) = screenToWorld(ScreenPoint(visible.centerX, visible.centerY))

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
        if (newScale == scale && to == focus) return this // at a zoom limit: exactly the same viewport, no float drift
        val anchor = screenToWorld(focus)
        return Viewport(newScale, to.x - anchor.x * newScale, to.y - anchor.y * newScale)
    }

    /**
     * Keeps the map from leaving the screen. On an axis where the scaled map is smaller than the view it is
     * centered; otherwise the visible area must stay fully covered by the map (no empty edge).
     * [top] / [bottom] = heights of overlays at the top / bottom edge: the visible area lies between them.
     */
    fun clamp(viewW: Float, viewH: Float, worldBounds: WorldRect, top: Float = 0f, bottom: Float = 0f): Viewport =
        Viewport(
            scale,
            clampAxis(offsetX, 0f, viewW, worldBounds.left, worldBounds.right),
            clampAxis(offsetY, top, viewH - bottom, worldBounds.top, worldBounds.bottom),
        )

    private fun clampAxis(offset: Float, start: Float, end: Float, worldMin: Float, worldMax: Float): Float {
        val lo = end - worldMax * scale // map's far edge at the visible area's far edge
        val hi = start - worldMin * scale // map's near edge at the visible area's near edge
        return if (lo >= hi) (lo + hi) / 2f else offset.coerceIn(lo, hi)
    }

    companion object {
        /**
         * Largest scale that shows all of [worldBounds] inside the view minus [padding] on each side, centered.
         * [top] / [bottom] = heights of overlays at the top / bottom edge: fitting uses the area between them.
         */
        fun fit(
            viewW: Float,
            viewH: Float,
            worldBounds: WorldRect,
            padding: Float = 0f,
            top: Float = 0f,
            bottom: Float = 0f,
        ): Viewport {
            val areaH = viewH - top - bottom
            val availW = viewW - 2f * padding
            val availH = areaH - 2f * padding
            val scale = minOf(availW / worldBounds.width, availH / worldBounds.height)
            val offsetX = (viewW - worldBounds.width * scale) / 2f - worldBounds.left * scale
            val offsetY = top + (areaH - worldBounds.height * scale) / 2f - worldBounds.top * scale
            return Viewport(scale, offsetX, offsetY)
        }

        /**
         * The same view in a new size / new insets (rotation, overlay resize): [center] (a world point, see
         * [visibleCenter]) goes to the center of the new visible area, and the zoom relative to the fit scale
         * ([zoomRatio] = old scale / old fit scale) is kept, so a fitted view stays fitted. The scale is limited
         * to [fit].scale..[maxScale], then the result is clamped like [clamp].
         * [fit] = [Viewport.fit] for the new size; [viewW], [viewH], [top], [bottom] describe the new size.
         */
        fun restore(
            center: WorldPoint,
            zoomRatio: Float,
            fit: Viewport,
            maxScale: Float,
            viewW: Float,
            viewH: Float,
            worldBounds: WorldRect,
            top: Float = 0f,
            bottom: Float = 0f,
        ): Viewport {
            if (zoomRatio <= 1f + FIT_EPSILON) return fit // at fit → still fit, without float drift
            val scale = (fit.scale * zoomRatio).coerceIn(fit.scale, maxOf(fit.scale, maxScale))
            val visible = ScreenRect(0f, top, viewW, viewH - bottom)
            return fit.centerOn(center, visible, scale).clamp(viewW, viewH, worldBounds, top, bottom)
        }

        private const val FIT_EPSILON = 1e-4f
    }
}
