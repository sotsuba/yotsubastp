package io.github.sotsuba.yotsubastp.ui

import android.graphics.Paint
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.TicketType

/**
 * Binds the legend card (view_legend.xml): the header collapses/expands it; ticket-type items call [onToggleType],
 * Booked/Locked call [onToggleStatus] (the ViewModel decides); hidden items render struck through and faded.
 * Selected is information only. Decides nothing itself.
 */
class LegendBinder(
    root: View,
    expanded: Boolean,
    private val onToggleType: (TicketType) -> Unit,
    private val onToggleStatus: (SeatStatus) -> Unit,
) {
    private val header: TextView = root.findViewById(R.id.legendHeader)
    private val items: View = root.findViewById(R.id.legendItems)
    private val typeViews: Map<TicketType, TextView> = mapOf(
        TicketType.STANDARD to root.findViewById(R.id.legendStandard),
        TicketType.RESALE to root.findViewById(R.id.legendResale),
        TicketType.VIP to root.findViewById(R.id.legendVip),
        TicketType.ACCESSIBLE to root.findViewById(R.id.legendAccessible),
    )
    private val typeDescriptions = mapOf(
        TicketType.STANDARD to R.string.legend_type_standard_desc,
        TicketType.RESALE to R.string.legend_type_resale_desc,
        TicketType.VIP to R.string.legend_type_vip_desc,
        TicketType.ACCESSIBLE to R.string.legend_type_accessible_desc,
    )
    private val statusViews: Map<SeatStatus, TextView> = mapOf(
        SeatStatus.BOOKED to root.findViewById(R.id.legendBooked),
        SeatStatus.LOCKED to root.findViewById(R.id.legendLocked),
    )
    private val statusDescriptions = mapOf(
        SeatStatus.BOOKED to R.string.legend_booked_desc,
        SeatStatus.LOCKED to R.string.legend_locked_desc,
    )

    var expanded: Boolean = expanded
        private set

    init {
        header.setOnClickListener { setExpanded(!this.expanded) }
        for ((type, view) in typeViews) {
            view.contentDescription = view.context.getString(typeDescriptions.getValue(type))
            view.setOnClickListener { onToggleType(type) }
        }
        for ((status, view) in statusViews) {
            view.contentDescription = view.context.getString(statusDescriptions.getValue(status))
            view.setOnClickListener { onToggleStatus(status) }
        }
        setExpanded(expanded)
    }

    fun render(hiddenStatuses: Set<SeatStatus>, hiddenTypes: Set<TicketType>) {
        for ((type, view) in typeViews) renderToggle(view, type in hiddenTypes)
        for ((status, view) in statusViews) renderToggle(view, status in hiddenStatuses)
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
        ViewCompat.setStateDescription(
            header, header.context.getString(if (value) R.string.legend_expanded else R.string.legend_collapsed),
        )
        header.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (value) R.drawable.ic_collapse else R.drawable.ic_expand, 0)
    }

    private companion object {
        const val HIDDEN_ALPHA = 0.6f // with strike-through; text stays >= 4.5:1 on the card
    }
}
