package io.github.sotsuba.yotsubastp.ui.pass

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import io.github.sotsuba.yotsubastp.booking.QrCode
import kotlin.math.floor
import kotlin.math.min

/**
 * A [QrCode] on white with a quiet zone of [QUIET] modules, modules snapped to whole pixels so scanners see crisp
 * edges. The module path is rebuilt only when the code or the bounds change.
 */
class QrDrawable(darkColor: Int) : Drawable() {
    private val dark = Paint().apply { color = darkColor }
    private val light = Paint().apply { color = 0xFFFFFFFF.toInt() }
    private val modules = Path()
    private var code: QrCode? = null

    fun setCode(qr: QrCode) {
        if (qr === code) return
        code = qr
        rebuild()
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) = rebuild()

    private fun rebuild() {
        modules.rewind()
        val qr = code ?: return
        val b = bounds
        if (b.isEmpty) return
        val cells = qr.size + 2 * QUIET
        val cell = floor(min(b.width(), b.height()).toFloat() / cells).coerceAtLeast(1f)
        val left = b.left + (b.width() - cell * cells) / 2f + QUIET * cell
        val top = b.top + (b.height() - cell * cells) / 2f + QUIET * cell
        for (y in 0 until qr.size) for (x in 0 until qr.size) {
            if (qr.isDark(x, y)) modules.addRect(left + x * cell, top + y * cell, left + (x + 1) * cell, top + (y + 1) * cell, Path.Direction.CW)
        }
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRect(bounds, light)
        canvas.drawPath(modules, dark)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    private companion object {
        const val QUIET = 2 // modules; the white card around the code adds more margin
    }
}
