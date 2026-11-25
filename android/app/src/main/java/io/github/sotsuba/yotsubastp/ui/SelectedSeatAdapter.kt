package io.github.sotsuba.yotsubastp.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatParts

/** Rows of the selection sheet; [onRemove] goes to the ViewModel, [onLocate] to the map; the adapter decides nothing. */
class SelectedSeatAdapter(
    private val onRemove: (SeatId) -> Unit,
    private val onLocate: (SeatId) -> Unit,
    private val formatVnd: (Int) -> String,
) : ListAdapter<SelectedSeat, SelectedSeatAdapter.Holder>(Diff) {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.seatLabel)
        val detail: TextView = view.findViewById(R.id.seatDetail)
        val locate: View = view.findViewById(R.id.locateSeat)
        val remove: View = view.findViewById(R.id.removeSeat)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_selected_seat, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val seat = getItem(position)
        val context = holder.itemView.context
        val label = SeatParts.parse(seat.id)?.let { context.getString(R.string.selection_chip, it.section, it.row, it.number) } ?: seat.label
        val zone = ZONE_NAMES[seat.zoneId]?.let(context::getString) ?: seat.zoneName
        holder.label.text = label
        holder.detail.text = context.getString(R.string.sheet_item_detail, zone, formatVnd(seat.priceVnd))
        holder.remove.contentDescription = context.getString(R.string.sheet_remove_desc, label)
        holder.locate.contentDescription = context.getString(R.string.sheet_locate_desc, label)
        holder.locate.setOnClickListener { onLocate(seat.id) }
        holder.remove.setOnClickListener { onRemove(seat.id) }
    }

    private companion object {
        /** Zone ids built by VenueLayoutBuilder (tier names); unknown ids show the layout's own name. */
        val ZONE_NAMES = mapOf("floor" to R.string.zone_floor, "lower" to R.string.zone_lower, "upper" to R.string.zone_upper)
    }

    private object Diff : DiffUtil.ItemCallback<SelectedSeat>() {
        override fun areItemsTheSame(a: SelectedSeat, b: SelectedSeat) = a.id == b.id
        override fun areContentsTheSame(a: SelectedSeat, b: SelectedSeat) = a == b
    }
}
