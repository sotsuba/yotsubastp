package io.github.sotsuba.yotsubastp.ui

import android.graphics.Paint
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.model.SeatStatus

/**
 * Binds the legend card (view_legend.xml): header collapses/expands it; Available/Booked/Locked items call
 * [onToggleStatus] (the ViewModel decides); hidden statuses render struck through and faded. Decides nothing itself.
 */
class LegendBinder(root: View, expanded: Boolean, private val onToggleStatus: (SeatStatus) -> Unit) {
    private val header: TextView = root.findViewById(R.id.legendHeader)
    private val items: View = root.findViewById(R.id.legendItems)
    private val toggles: Map<SeatStatus, TextView> = mapOf(
        SeatStatus.AVAILABLE to root.findViewById(R.id.legendAvailable),
        SeatStatus.BOOKED to root.findViewById(R.id.legendBooked),
        SeatStatus.LOCKED to root.findViewById(R.id.legendLocked),
    )
    private val descriptions = mapOf(
        SeatStatus.AVAILABLE to R.string.legend_available_desc,
        SeatStatus.BOOKED to R.string.legend_booked_desc,
        SeatStatus.LOCKED to R.string.legend_locked_desc,
    )

    var expanded: Boolean = expanded
        private set

    init {
        header.setOnClickListener { setExpanded(!this.expanded) }
        for ((status, view) in toggles) {
            view.contentDescription = view.context.getString(descriptions.getValue(status))
            view.setOnClickListener { onToggleStatus(status) }
        }
        setExpanded(expanded)
    }

    fun render(hidden: Set<SeatStatus>) {
        for ((status, view) in toggles) {
            val isHidden = status in hidden
            view.paintFlags = if (isHidden) view.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else view.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            view.alpha = if (isHidden) HIDDEN_ALPHA else 1f
            ViewCompat.setStateDescription(
                view, view.context.getString(if (isHidden) R.string.legend_state_hidden else R.string.legend_state_shown),
            )
        }
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        items.isVisible = value
        ViewCompat.setStateDescription(
            header, header.context.getString(if (value) R.string.legend_expanded else R.string.legend_collapsed),
        )
        header.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (value) R.drawable.ic_collapse else R.drawable.ic_expand, 0)
    }

    private companion object {
        const val HIDDEN_ALPHA = 0.6f // with strike-through; text stays >= 4.5:1 on the card
    }
}
