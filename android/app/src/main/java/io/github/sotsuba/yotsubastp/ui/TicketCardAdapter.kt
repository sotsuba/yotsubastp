package io.github.sotsuba.yotsubastp.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatParts
import io.github.sotsuba.yotsubastp.model.TicketType
import java.util.Locale

/**
 * Expanded selection sheet: one ticket per selected seat (T2.22.7), drawn like the mini pass: a stub in the ticket
 * type's colour with the section. A tap on the ticket goes to [onLocate] (the map), the button to [onRemove] (the
 * ViewModel); the adapter decides nothing.
 */
class TicketCardAdapter(
    private val onRemove: (SeatId) -> Unit,
    private val onLocate: (SeatId) -> Unit,
    private val formatVnd: (Int) -> String,
) : ListAdapter<SelectedSeat, TicketCardAdapter.Holder>(Diff) {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val body: View = view.findViewById(R.id.ticketBody)
        val stub: View = view.findViewById(R.id.ticketStub)
        val sectionKey: TextView = view.findViewById(R.id.ticketSectionKey)
        val section: TextView = view.findViewById(R.id.ticketSection)
        val row: TextView = view.findViewById(R.id.ticketRow)
        val seat: TextView = view.findViewById(R.id.ticketSeat)
        val price: TextView = view.findViewById(R.id.ticketPrice)
        val type: TextView = view.findViewById(R.id.ticketType)
        val remove: View = view.findViewById(R.id.removeSeat)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val holder = Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_ticket_card, parent, false))
        holder.itemView.clipToOutline = true // rounded ticket clips its stub and the notches (XML attr is API 31+)
        // TalkBack: "double tap to show on map" instead of a bare "double tap to activate".
        ViewCompat.replaceAccessibilityAction(
            holder.body, AccessibilityActionCompat.ACTION_CLICK, parent.context.getString(R.string.sheet_locate_action), null,
        )
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val seat = getItem(position)
        val context = holder.itemView.context
        val parts = SeatParts.parse(seat.id)
        val label = parts?.let { context.getString(R.string.selection_chip, it.section, it.row, it.number) } ?: seat.label
        holder.section.text = parts?.section ?: seat.label
        holder.row.text = parts?.let { String.format(Locale.ROOT, "%d", it.row) }.orEmpty() // same digits as the map labels
        holder.seat.text = parts?.let { String.format(Locale.ROOT, "%d", it.number) }.orEmpty()
        holder.price.text = formatVnd(seat.priceVnd)
        val look = LOOKS.getValue(seat.type ?: TicketType.STANDARD)
        val typeName = context.getString(look.name)
        val onStub = context.getColor(look.onStub)
        holder.stub.setBackgroundColor(context.getColor(look.stub))
        holder.section.setTextColor(onStub)
        holder.sectionKey.setTextColor(ColorUtils.setAlphaComponent(onStub, KEY_ALPHA))
        holder.type.text = typeName
        val icon = AppCompatResources.getDrawable(context, look.icon)?.apply {
            val size = (ICON_DP * context.resources.displayMetrics.density).toInt()
            setBounds(0, 0, size, size)
        }
        holder.type.setCompoundDrawablesRelative(icon, null, null, null)
        val zone = ZONE_NAMES[seat.zoneId]?.let(context::getString) ?: seat.zoneName
        holder.body.contentDescription = context.getString(R.string.ticket_desc, label, zone, typeName, formatVnd(seat.priceVnd))
        holder.body.setOnClickListener { onLocate(seat.id) }
        holder.remove.contentDescription = context.getString(R.string.sheet_remove_desc, label)
        holder.remove.setOnClickListener { onRemove(seat.id) }
    }

    /** Ticket type: name and glyph as the legend and the map show them, stub colour and the text colour on it. */
    private class Look(@StringRes val name: Int, @DrawableRes val icon: Int, @ColorRes val stub: Int, @ColorRes val onStub: Int)

    private companion object {
        const val ICON_DP = 12
        const val KEY_ALPHA = 0xB3 // "SEC" above the section: 70 % of the stub's text colour

        /** Zone ids built by VenueLayoutBuilder (tier names); unknown ids read the layout's own name. */
        val ZONE_NAMES = mapOf("floor" to R.string.zone_floor, "lower" to R.string.zone_lower, "upper" to R.string.zone_upper)
        val LOOKS = mapOf(
            TicketType.STANDARD to Look(
                R.string.ticket_type_standard, R.drawable.ic_type_standard, R.color.ticket_stub_standard, R.color.ticket_on_stub_standard,
            ),
            TicketType.ACCESSIBLE to Look(
                R.string.ticket_type_accessible, R.drawable.ic_type_accessible, R.color.ticket_stub_accessible, R.color.ticket_on_stub_accessible,
            ),
        )
    }

    private object Diff : DiffUtil.ItemCallback<SelectedSeat>() {
        override fun areItemsTheSame(a: SelectedSeat, b: SelectedSeat) = a.id == b.id
        override fun areContentsTheSame(a: SelectedSeat, b: SelectedSeat) = a == b
    }
}
