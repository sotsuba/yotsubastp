package io.github.sotsuba.yotsubastp.ui

import android.graphics.Paint
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.model.TicketType

/**
 * Binds the legend card (view_legend.xml): the card's header collapses/expands it, or, when a [toggle] chip is given
 * (portrait, chip row over the map), the chip opens and closes the whole card and the header is hidden. Ticket-type
 * items call [onToggleType] (the ViewModel decides); hidden types render struck through and faded. Status items
 * (selected, booked, locked) are explanation only: the map already shows what is not bookable. Decides nothing itself.
 */
class LegendBinder(
    private val root: View,
    private val toggle: Chip?,
    expanded: Boolean,
    private val onToggleType: (TicketType) -> Unit,
) {
    private val header: TextView = root.findViewById(R.id.legendHeader)
    private val items: View = root.findViewById(R.id.legendItems)
    private val typeViews: Map<TicketType, TextView> = mapOf(
        TicketType.STANDARD to root.findViewById(R.id.legendStandard),
        TicketType.ACCESSIBLE to root.findViewById(R.id.legendAccessible),
    )
    private val typeDescriptions = mapOf(
        TicketType.STANDARD to R.string.legend_type_standard_desc,
        TicketType.ACCESSIBLE to R.string.legend_type_accessible_desc,
    )

    var expanded: Boolean = expanded
        private set

    init {
        if (toggle == null) {
            header.setOnClickListener { setExpanded(!this.expanded) }
        } else {
            header.isVisible = false
            toggle.closeIconContentDescription = toggle.text
            toggle.setOnClickListener { setExpanded(!this.expanded) }
            toggle.setOnCloseIconClickListener { setExpanded(!this.expanded) }
        }
        for ((type, view) in typeViews) {
            view.contentDescription = view.context.getString(typeDescriptions.getValue(type))
            view.setOnClickListener { onToggleType(type) }
        }
        setExpanded(expanded)
    }

    fun render(hiddenTypes: Set<TicketType>) {
        for ((type, view) in typeViews) renderToggle(view, type in hiddenTypes)
    }

    private fun renderToggle(view: TextView, isHidden: Boolean) {
        view.paintFlags = if (isHidden) view.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else view.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
        view.alpha = if (isHidden) HIDDEN_ALPHA else 1f
        ViewCompat.setStateDescription(
            view, view.context.getString(if (isHidden) R.string.legend_state_hidden else R.string.legend_state_shown),
        )
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        items.isVisible = value
        val state = root.context.getString(if (value) R.string.legend_expanded else R.string.legend_collapsed)
        val arrow = if (value) R.drawable.ic_collapse else R.drawable.ic_expand
        if (toggle != null) {
            root.isVisible = value
            toggle.isChecked = value // a filter chip toggles itself on click: always put it back to the state
            toggle.setCloseIconResource(arrow)
            ViewCompat.setStateDescription(toggle, state)
        } else {
            ViewCompat.setStateDescription(header, state)
            header.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, arrow, 0)
        }
    }

    private companion object {
        const val HIDDEN_ALPHA = 0.6f // with strike-through; text stays >= 4.5:1 on the card
    }
}
