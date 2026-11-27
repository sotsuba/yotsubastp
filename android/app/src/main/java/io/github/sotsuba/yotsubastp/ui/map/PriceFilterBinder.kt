package io.github.sotsuba.yotsubastp.ui.map

import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import com.google.android.material.slider.RangeSlider
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.selection.PriceRange
import io.github.sotsuba.yotsubastp.ui.UiState

/** Label + range slider of `view_price_filter`: the landscape side panel and the portrait price sheet. Draws state only. */
class PriceFilterBinder(
    private val row: View,
    private val formatVnd: (Int) -> String,
    onRange: (minVnd: Int, maxVnd: Int) -> Unit,
) {
    private val label = row.findViewById<TextView>(R.id.priceLabel)
    private val slider = row.findViewById<RangeSlider>(R.id.priceSlider)

    init {
        slider.setLabelFormatter { formatVnd(it.toInt()) }
        slider.addOnChangeListener { s, _, fromUser -> if (fromUser) onRange(s.values[0].toInt(), s.values[1].toInt()) }
    }

    fun render(state: UiState) {
        val bounds = state.priceBounds
        row.isVisible = bounds != null
        if (bounds == null) return
        if (slider.valueFrom != bounds.minVnd.toFloat() || slider.valueTo != bounds.maxVnd.toFloat()) {
            slider.valueFrom = bounds.minVnd.toFloat()
            slider.valueTo = bounds.maxVnd.toFloat()
            slider.stepSize = PriceRange.STEP_VND.toFloat()
        }
        val range = state.filter.priceRange ?: bounds
        val shown = listOf(range.minVnd.toFloat(), range.maxVnd.toFloat())
        if (slider.values != shown) slider.setValues(shown)
        label.text = row.context.getString(R.string.price_range_label, formatVnd(range.minVnd), formatVnd(range.maxVnd))
    }
}
