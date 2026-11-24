package io.github.sotsuba.yotsubastp.ui.map

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import io.github.sotsuba.yotsubastp.R

/** TODO: add something here */
class StadiumMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val backgroundColor = ContextCompat.getColor(context, R.color.map_background)

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(backgroundColor)
    }
}
