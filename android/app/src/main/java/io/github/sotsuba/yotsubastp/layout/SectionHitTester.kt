package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.model.LayoutSection
import io.github.sotsuba.yotsubastp.model.SectionOutline
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Section shapes in world units: point-in-outline and bounding box. Pure; angles follow [SectionOutline.ArcBand]. */
object SectionShapes {
    fun contains(outline: SectionOutline, p: WorldPoint): Boolean = when (outline) {
        is SectionOutline.RoundedRect -> {
            val r = outline.rect
            p.x >= r.left && p.x <= r.right && p.y >= r.top && p.y <= r.bottom
        }
        is SectionOutline.ArcBand -> {
            val dx = (p.x - outline.center.x).toDouble()
            val dy = (p.y - outline.center.y).toDouble()
            val radius = sqrt(dx * dx + dy * dy)
            // 0 = straight down (+y), positive toward +x: x = cx + r sin a, y = cy + r cos a
            val angle = atan2(dx, dy) * 180.0 / PI
            val sweep = (outline.endDeg - outline.startDeg).toDouble()
            val delta = ((angle - outline.startDeg) % 360.0 + 360.0) % 360.0
            radius >= outline.innerRadius && radius <= outline.outerRadius && delta <= sweep
        }
    }

    fun bounds(outline: SectionOutline): WorldRect = when (outline) {
        is SectionOutline.RoundedRect -> outline.rect
        is SectionOutline.ArcBand -> {
            var left = Float.MAX_VALUE
            var top = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            fun add(deg: Double, radius: Float) {
                val a = deg * PI / 180.0
                val x = (outline.center.x + radius * sin(a)).toFloat()
                val y = (outline.center.y + radius * cos(a)).toFloat()
                left = min(left, x); right = max(right, x)
                top = min(top, y); bottom = max(bottom, y)
            }
            val steps = max(1, ((outline.endDeg - outline.startDeg) / SAMPLE_DEG).toInt())
            for (i in 0..steps) {
                val deg = outline.startDeg + (outline.endDeg - outline.startDeg) * i / steps.toDouble()
                add(deg, outline.innerRadius)
                add(deg, outline.outerRadius)
            }
            WorldRect(left, top, right, bottom)
        }
    }

    private const val SAMPLE_DEG = 2f
}

/** Which section of a layout is under a world point (sections do not overlap; first match wins). */
class SectionHitTester(layout: StadiumLayout) {
    private val sections: List<LayoutSection> = layout.sections

    fun sectionAt(p: WorldPoint): LayoutSection? = sections.firstOrNull { SectionShapes.contains(it.outline, p) }
}
