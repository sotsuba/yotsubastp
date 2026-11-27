package io.github.sotsuba.yotsubastp.ui.detail

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.ui.map.sectionPath
import kotlin.math.min

/**
 * Small picture of a venue for the event detail (prototype .mini-map): section outlines and the stage, fitted and
 * centered in the bounds. Only the venue's shape, no seats (seats live on the one seat-map Canvas).
 * World shapes are built once; screen shapes on bounds change only.
 */
class VenueThumbDrawable(layout: StadiumLayout, sectionColor: Int, stageColor: Int) : Drawable() {
    private val worldSections = Path().apply { layout.sections.forEach { addPath(sectionPath(it.outline)) } }
    private val worldStage: RectF? = layout.stage?.rect?.let { RectF(it.left, it.top, it.right, it.bottom) }
    private val worldExtent = RectF().apply {
        worldSections.computeBounds(this, true)
        worldStage?.let(::union)
    }
    private val sections = Path()
    private val stage = RectF()
    private var stageCorner = 0f
    private val matrix = Matrix()
    private val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sectionColor }
    private val stagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stageColor }

    override fun onBoundsChange(bounds: Rect) {
        sections.rewind()
        if (bounds.isEmpty || worldExtent.isEmpty) return
        val scale = min(bounds.width() / worldExtent.width(), bounds.height() / worldExtent.height())
        matrix.setTranslate(-worldExtent.left, -worldExtent.top)
        matrix.postScale(scale, scale)
        matrix.postTranslate(
            bounds.left + (bounds.width() - worldExtent.width() * scale) / 2f,
            bounds.top + (bounds.height() - worldExtent.height() * scale) / 2f,
        )
        worldSections.transform(matrix, sections)
        worldStage?.let { matrix.mapRect(stage, it) }
        stageCorner = STAGE_CORNER * scale
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(sections, sectionPaint)
        if (worldStage != null) canvas.drawRoundRect(stage, stageCorner, stageCorner, stagePaint)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val STAGE_CORNER = 10f // world units, as on the seat map
    }
}
