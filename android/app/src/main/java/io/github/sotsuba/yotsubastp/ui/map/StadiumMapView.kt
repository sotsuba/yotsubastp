package io.github.sotsuba.yotsubastp.ui.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.geometry.WorldRect
import io.github.sotsuba.yotsubastp.viewport.Viewport

class StadiumMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val backgroundColor = ContextCompat.getColor(context, R.color.map_background)
    private val density = resources.displayMetrics.density

    // TODO: hardcode
    private val worldBounds = WorldRect(0f, 0f, 700f, 1000f)

    private var viewport: Viewport? = null

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.DKGRAY
    }
    private val samplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(30, 136, 229)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val padding = PADDING_DP * density
        viewport = if (w > 2 * padding && h > 2 * padding) {
            Viewport.fit(w.toFloat(), h.toFloat(), worldBounds, padding)
        } else {
            null
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(backgroundColor)
        val vp = viewport ?: return
        canvas.save()
        canvas.translate(vp.offsetX, vp.offsetY)
        canvas.scale(vp.scale, vp.scale)
        drawPlaceholder(canvas, vp.scale)
        canvas.restore()
    }

    private fun drawPlaceholder(canvas: Canvas, scale: Float) {
        framePaint.strokeWidth = FRAME_DP * density / scale // constant on-screen width
        canvas.drawRect(worldBounds.left, worldBounds.top, worldBounds.right, worldBounds.bottom, framePaint)
        val s = SAMPLE_SIZE
        canvas.drawRect(10f, 10f, 10f + s, 10f + s, samplePaint)
        canvas.drawRect(worldBounds.right - 10f - s, 10f, worldBounds.right - 10f, 10f + s, samplePaint)
        canvas.drawRect(10f, worldBounds.bottom - 10f - s, 10f + s, worldBounds.bottom - 10f, samplePaint)
        canvas.drawRect(
            worldBounds.right - 10f - s, worldBounds.bottom - 10f - s,
            worldBounds.right - 10f, worldBounds.bottom - 10f, samplePaint,
        )
        val cx = worldBounds.left + worldBounds.width / 2f
        val cy = worldBounds.top + worldBounds.height / 2f
        canvas.drawRect(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f, samplePaint)
    }

    private companion object {
        const val PADDING_DP = 16f
        const val FRAME_DP = 2f
        const val SAMPLE_SIZE = 30f
    }
}
