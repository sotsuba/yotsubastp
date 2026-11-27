package io.github.sotsuba.yotsubastp.ui.events

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.toColorInt
import io.github.sotsuba.yotsubastp.model.Event
import kotlin.random.Random

/**
 * Abstract poster art like the prototype's `art()`: a diagonal gradient of the event's two colors with translucent
 * circles and wavy lines, seeded by the event id (same event → same picture). Shapes are built on bounds change only.
 */
class EventArtDrawable(private val startColor: Int, private val endColor: Int, private val seed: Int) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x40FFFFFF
    }
    private val circles = FloatArray(CIRCLES * 4) // x, y, r, alpha
    private val lines = Array(LINES) { Path() }
    private val lineWidths = FloatArray(LINES)

    override fun onBoundsChange(bounds: Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        fill.shader = LinearGradient(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
            startColor, endColor, Shader.TileMode.CLAMP)
        // Prototype viewBox is 400 x 240 with "slice": scale by the larger factor so shapes cover the whole box.
        val s = maxOf(w / VIEW_W, h / VIEW_H)
        val r = Random(seed)
        for (i in 0 until CIRCLES) {
            circles[i * 4] = bounds.left + r.nextFloat() * VIEW_W * s
            circles[i * 4 + 1] = bounds.top + r.nextFloat() * VIEW_H * s
            circles[i * 4 + 2] = (30 + r.nextFloat() * 110) * s
            circles[i * 4 + 3] = 0.05f + r.nextFloat() * 0.12f
        }
        for (i in 0 until LINES) {
            val y = bounds.top + (40 + i * 45 + r.nextFloat() * 20) * s
            val lift = (50 + r.nextFloat() * 40) * s
            lines[i].apply {
                rewind()
                moveTo(bounds.left - 10 * s, y)
                quadTo(bounds.left + 100 * s, y - lift, bounds.left + 200 * s, y)
                quadTo(bounds.left + 300 * s, y + lift, bounds.left + 410 * s, y) // SVG "T": mirrored control point
            }
            lineWidths[i] = (1 + r.nextFloat() * 2) * s
        }
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRect(bounds, fill)
        for (i in 0 until CIRCLES) {
            circlePaint.alpha = (circles[i * 4 + 3] * 255).toInt()
            canvas.drawCircle(circles[i * 4], circles[i * 4 + 1], circles[i * 4 + 2], circlePaint)
        }
        for (i in 0 until LINES) {
            linePaint.strokeWidth = lineWidths[i]
            canvas.drawPath(lines[i], linePaint)
        }
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    companion object {
        private const val CIRCLES = 7
        private const val LINES = 4
        private const val VIEW_W = 400f
        private const val VIEW_H = 240f

        /** The poster of [event]: its two catalog colors (dark gray when missing or malformed), seeded by its id. */
        fun of(event: Event): EventArtDrawable {
            val (start, end) = colorsOf(event)
            return EventArtDrawable(start, end, event.id.hashCode())
        }

        /** The event's two catalog colors as ints (dark gray when missing or malformed; the second falls back to the first). */
        fun colorsOf(event: Event): Pair<Int, Int> {
            val start = event.colors.getOrNull(0)?.let(::parseColor) ?: Color.DKGRAY
            return start to (event.colors.getOrNull(1)?.let(::parseColor) ?: start)
        }

        private fun parseColor(hex: String) = try {
            hex.toColorInt()
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
