package io.github.sotsuba.yotsubastp.ui.events

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.format.CatalogDates
import io.github.sotsuba.yotsubastp.format.EventDateFormat
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.model.SectionTier
import java.util.Locale

/** Event cards, mini passes, section headers and empty states. Clicks go out; the adapter decides nothing. */
class HubAdapter(
    private val locale: Locale,
    private val formatVnd: (Int) -> String,
    private val onEvent: (Event) -> Unit,
    private val onPass: ((Booking) -> Unit)?,
) : ListAdapter<HubRow, RecyclerView.ViewHolder>(Diff) {

    override fun getItemViewType(position: Int) = when (getItem(position)) {
        is HubRow.Header -> TYPE_HEADER
        is HubRow.Pass -> TYPE_PASS
        is HubRow.Card -> TYPE_CARD
        is HubRow.Empty -> TYPE_EMPTY
    }

    /** Headers, passes and empty states span the full width when the list has several columns. */
    fun isFullWidth(position: Int) = getItem(position) !is HubRow.Card

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val layout = when (viewType) {
            TYPE_HEADER -> R.layout.item_hub_header
            TYPE_PASS -> R.layout.item_mini_pass
            TYPE_CARD -> R.layout.item_event_card
            else -> R.layout.item_hub_empty
        }
        return object : RecyclerView.ViewHolder(LayoutInflater.from(parent.context).inflate(layout, parent, false)) {}
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val v = holder.itemView
        when (val row = getItem(position)) {
            is HubRow.Header -> (v as TextView).setText(row.textRes)
            is HubRow.Pass -> bindPass(v, row)
            is HubRow.Card -> bindCard(v, row)
            is HubRow.Empty -> {
                v.findViewById<TextView>(R.id.emptyTitle).setText(row.titleRes)
                v.findViewById<TextView>(R.id.emptyBody).apply {
                    isVisible = row.bodyRes != null
                    row.bodyRes?.let(::setText)
                }
            }
        }
    }

    private fun bindCard(v: View, row: HubRow.Card) {
        val event = row.summary.event
        val res = v.resources
        v.findViewById<ImageView>(R.id.eventArt).setImageDrawable(art(event))
        val (day, month) = CatalogDates.dayAndMonth(event.date, locale) ?: ("" to "")
        v.findViewById<TextView>(R.id.badgeDay).text = day
        v.findViewById<TextView>(R.id.badgeMonth).text = month
        v.findViewById<View>(R.id.hotTag).isVisible = event.hot
        v.findViewById<TextView>(R.id.cardTitle).text = event.title
        v.findViewById<TextView>(R.id.cardDate).text = EventDateFormat.format(event.date, event.time, locale)
        v.findViewById<TextView>(R.id.cardPlace).text = res.getString(R.string.event_place, event.venueName, event.city)
        val badge = v.findViewById<TextView>(R.id.cardBadge)
        val left = row.summary.seatsLeft
        val (text, bg, fg) = when {
            row.summary.owned -> Triple(res.getString(R.string.event_owned), R.color.md_primary_container, R.color.md_on_primary_container)
            row.summary.almostSoldOut -> Triple(
                res.getQuantityString(R.plurals.event_almost_sold_out, left, left), R.color.md_tertiary_container, R.color.md_on_tertiary_container,
            )
            else -> Triple(res.getQuantityString(R.plurals.event_tickets_left, left, left), R.color.md_surface_container_high, R.color.md_on_surface_variant)
        }
        badge.text = text
        ViewCompat.setBackgroundTintList(badge, ContextCompat.getColorStateList(v.context, bg))
        badge.setTextColor(ContextCompat.getColor(v.context, fg))
        v.findViewById<TextView>(R.id.cardFrom).text = res.getString(R.string.event_from, formatVnd(event.priceFromVnd))
        v.setOnClickListener { onEvent(event) }
    }

    private fun bindPass(v: View, row: HubRow.Pass) {
        val res = v.resources
        val event = row.event
        v.findViewById<ImageView>(R.id.passArt).setImageDrawable(art(event))
        val (day, month) = CatalogDates.dayAndMonth(event.date, locale) ?: ("" to "")
        v.findViewById<TextView>(R.id.passDay).text = day
        v.findViewById<TextView>(R.id.passMonth).text = month
        val countdown = when {
            row.daysLeft > 1 -> res.getQuantityString(R.plurals.pass_in_days, row.daysLeft, row.daysLeft)
            row.daysLeft == 1 -> res.getString(R.string.pass_tomorrow)
            row.daysLeft == 0 -> res.getString(R.string.pass_today)
            else -> res.getString(R.string.pass_past)
        }
        v.findViewById<TextView>(R.id.passLabel).text = res.getString(R.string.pass_label, countdown).uppercase(locale)
        v.findViewById<TextView>(R.id.passTitle).text = event.title
        v.findViewById<TextView>(R.id.passGate).apply {
            text = res.getString(R.string.pass_gate, row.seat.gateId)
            ViewCompat.setBackgroundTintList(this, ContextCompat.getColorStateList(v.context, tierColor(row.seat.tier)))
        }
        v.findViewById<TextView>(R.id.passSection).text = row.seat.section
        v.findViewById<TextView>(R.id.passRow).text = String.format(locale, "%d", row.seat.row)
        v.findViewById<TextView>(R.id.passSeat).text = String.format(locale, "%d", row.seat.number)
        v.contentDescription = res.getString(
            R.string.pass_desc, event.title, countdown, row.seat.gateId, row.seat.section, row.seat.row, row.seat.number,
        )
        val click = onPass
        v.isClickable = click != null
        v.setOnClickListener(click?.let { { _: View -> it(row.booking) } })
    }

    private fun art(event: Event): EventArtDrawable {
        val start = event.colors.getOrNull(0)?.let(::parseColor) ?: Color.DKGRAY
        val end = event.colors.getOrNull(1)?.let(::parseColor) ?: start
        return EventArtDrawable(start, end, event.id.hashCode())
    }

    private fun parseColor(hex: String) = try {
        hex.toColorInt()
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun tierColor(tier: SectionTier) = when (tier) {
        SectionTier.FLOOR -> R.color.tier_floor
        SectionTier.LOWER -> R.color.tier_lower
        SectionTier.UPPER -> R.color.tier_upper
    }

    private object Diff : DiffUtil.ItemCallback<HubRow>() {
        override fun areItemsTheSame(a: HubRow, b: HubRow) = when {
            a is HubRow.Card && b is HubRow.Card -> a.summary.event.id == b.summary.event.id
            a is HubRow.Pass && b is HubRow.Pass -> a.booking.id == b.booking.id
            else -> a == b
        }

        override fun areContentsTheSame(a: HubRow, b: HubRow) = a == b
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_PASS = 1
        const val TYPE_CARD = 2
        const val TYPE_EMPTY = 3
    }
}
