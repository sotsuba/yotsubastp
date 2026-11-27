package io.github.sotsuba.yotsubastp.ui.map

import android.graphics.Path
import android.graphics.RectF
import io.github.sotsuba.yotsubastp.model.SectionOutline

/** A section outline as an Android [Path] in world units (the seat map and the event detail's venue thumbnail). */
fun sectionPath(outline: SectionOutline): Path = Path().apply {
    when (outline) {
        is SectionOutline.RoundedRect -> {
            val r = outline.rect
            addRoundRect(RectF(r.left, r.top, r.right, r.bottom), outline.radius, outline.radius, Path.Direction.CW)
        }
        is SectionOutline.ArcBand -> {
            val c = outline.center
            val outer = RectF(c.x - outline.outerRadius, c.y - outline.outerRadius, c.x + outline.outerRadius, c.y + outline.outerRadius)
            val inner = RectF(c.x - outline.innerRadius, c.y - outline.innerRadius, c.x + outline.innerRadius, c.y + outline.innerRadius)
            val sweep = outline.endDeg - outline.startDeg
            // Catalog angle a (0 = down, + toward +x) is Android angle 90 - a: increasing a runs counter-clockwise.
            arcTo(outer, 90f - outline.startDeg, -sweep, true)
            arcTo(inner, 90f - outline.endDeg, sweep, false) // the line to the inner arc's start closes the band's side
            close()
        }
    }
}
