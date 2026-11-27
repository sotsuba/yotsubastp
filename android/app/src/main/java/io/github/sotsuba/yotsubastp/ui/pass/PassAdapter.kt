package io.github.sotsuba.yotsubastp.ui.pass

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.progressindicator.CircularProgressIndicator
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.booking.QrCode
import io.github.sotsuba.yotsubastp.booking.TicketSeat
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.ui.events.EventArtDrawable
import java.util.Locale

/** One ticket of a booking, ready to show: code, seat, type and tier labels. */
data class PassTicket(
    val code: String,
    val seatId: String,
    val seat: TicketSeat,
    val typeLabel: String,
    val tierName: String,
    val tierColor: Int,
)

/** What every pass of the booking shares (event and order facts). */
data class PassHeader(
    val art: () -> EventArtDrawable,
    val day: String,
    val dateSide: String,
    val title: String,
    val venueLine: String,
    val doorsOpen: String,
    val start: String,
)

/** Live QR state, refreshed every second by the screen. */
interface PassClock {
    fun qr(index: Int): QrCode
    fun secondsLeft(): Int
    fun progress(): Int // 0..1000
}

/**
 * Pages of the pass pager. Each holder shows the front or the back ([flipped]); [flip] animates the turn. Payload
 * [PAYLOAD_TICK] refreshes only the countdown, [PAYLOAD_QR] the code as well (new 30-second window).
 */
class PassAdapter(
    private val tickets: List<PassTicket>,
    private val header: PassHeader,
    private val layout: StadiumLayout,
    private val clock: PassClock,
    private val flipped: MutableSet<Int>,
    private val onQr: (Int) -> Unit,
) : RecyclerView.Adapter<PassAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val card: View = view.findViewById(R.id.passCard)
        val front: View = view.findViewById(R.id.passFront)
        val back: View = view.findViewById(R.id.passBack)
        val qr = QrDrawable(ContextCompat.getColor(view.context, R.color.qr_dark))
        var turning: Animator? = null
    }

    override fun getItemCount() = tickets.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_pass, parent, false)
        view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        return Holder(view).also { it.view<ImageView>(R.id.qrImage).setImageDrawable(it.qr) }
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) return onBindViewHolder(holder, position)
        bindClock(holder, position, withCode = PAYLOAD_QR in payloads)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val t = tickets[position]
        val res = holder.itemView.resources
        holder.view<ImageView>(R.id.posterArt).setImageDrawable(header.art())
        holder.text(R.id.passChip, if (tickets.size > 1) res.getString(R.string.pass_chip_multi, position + 1, tickets.size, t.typeLabel) else t.typeLabel)
        holder.text(R.id.posterDay, header.day)
        holder.text(R.id.posterDateSide, header.dateSide)
        holder.text(R.id.posterTitle, header.title)
        holder.text(R.id.posterVenue, header.venueLine)
        ViewCompat.setBackgroundTintList(holder.view(R.id.gateTile), ColorStateList.valueOf(t.tierColor))
        holder.text(R.id.gateValue, t.seat.gateId)
        holder.text(R.id.sectionValue, t.seat.section)
        holder.text(R.id.rowValue, number(t.seat.row))
        holder.text(R.id.seatValue, number(t.seat.number))
        holder.text(R.id.tierLine, res.getString(R.string.pass_tier_line, t.tierName, header.doorsOpen))
        holder.text(R.id.codeValue, t.code)
        holder.view<CircularProgressIndicator>(R.id.qrRing).setIndicatorColor(t.tierColor)
        holder.view<View>(R.id.qrBox).apply {
            contentDescription = res.getString(R.string.pass_qr_desc, t.code)
            setOnClickListener { holder.position().takeIf { it != RecyclerView.NO_POSITION }?.let(onQr) }
        }
        bindBack(holder, t)
        bindClock(holder, position, withCode = true)
        holder.turning?.cancel()
        holder.card.rotationY = 0f
        showFace(holder, back = position in flipped)
    }

    private fun bindBack(holder: Holder, t: PassTicket) {
        val ctx = holder.itemView.context
        val res = ctx.resources
        holder.view<ImageView>(R.id.routeMap).apply {
            setImageDrawable(
                RouteMapDrawable(
                    layout, t.seat.section, t.seatId, t.seat.gateId,
                    venueColor = ContextCompat.getColor(ctx, R.color.route_venue), tierColor = t.tierColor,
                    inkColor = ContextCompat.getColor(ctx, R.color.pass_text), backgroundColor = ContextCompat.getColor(ctx, R.color.pass_background),
                    density = res.displayMetrics.density,
                ),
            )
            contentDescription = res.getString(R.string.pass_route_desc, t.seat.gateId, t.seat.section)
        }
        val steps = listOf(
            res.getString(R.string.pass_step_gate, t.seat.gateId),
            res.getString(R.string.pass_step_tier, t.tierName),
            res.getString(R.string.pass_step_seat, t.seat.section, t.seat.row, t.seat.number),
        )
        listOf(R.id.step1, R.id.step2, R.id.step3).forEachIndexed { i, id ->
            val step = holder.view<View>(id)
            step.findViewById<TextView>(R.id.stepNumber).apply {
                text = number(i + 1)
                ViewCompat.setBackgroundTintList(this, ColorStateList.valueOf(t.tierColor))
            }
            step.findViewById<TextView>(R.id.stepText).text = steps[i]
        }
        fact(holder, R.id.factDoors, R.string.pass_fact_doors, header.doorsOpen)
        fact(holder, R.id.factStart, R.string.pass_fact_start, header.start)
        holder.view<View>(R.id.backClose).setOnClickListener { flip(holder) }
    }

    private fun fact(holder: Holder, id: Int, label: Int, value: String) {
        val v = holder.view<View>(id)
        v.findViewById<TextView>(R.id.factLabel).setText(label)
        v.findViewById<TextView>(R.id.factValue).text = value
    }

    private fun bindClock(holder: Holder, position: Int, withCode: Boolean) {
        if (withCode) holder.qr.setCode(clock.qr(position))
        val seconds = clock.secondsLeft()
        holder.text(R.id.qrCountdown, holder.itemView.resources.getQuantityString(R.plurals.pass_qr_changes, seconds, seconds))
        holder.view<CircularProgressIndicator>(R.id.qrRing).progress = clock.progress()
    }

    /** Turns the card of [holder] to the other face: a quarter turn, swap the faces, the other quarter. */
    fun flip(holder: Holder) {
        val position = holder.position().takeIf { it != RecyclerView.NO_POSITION } ?: return
        if (holder.turning?.isRunning == true) return
        val toBack = position !in flipped
        if (toBack) flipped += position else flipped -= position
        val card = holder.card
        card.cameraDistance = CAMERA_DISTANCE * card.resources.displayMetrics.density
        val sign = if (toBack) 1f else -1f
        val first = ObjectAnimator.ofFloat(card, View.ROTATION_Y, 0f, 90f * sign).setDuration(TURN_MS)
        first.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (holder.turning !== first) return
                showFace(holder, toBack)
                val second = ObjectAnimator.ofFloat(card, View.ROTATION_Y, -90f * sign, 0f).setDuration(TURN_MS)
                holder.turning = second
                second.start()
            }
        })
        holder.turning = first
        first.start()
    }

    private fun showFace(holder: Holder, back: Boolean) {
        // INVISIBLE, not GONE: the card keeps the height of the taller face, so turning never resizes it.
        holder.front.visibility = if (back) View.INVISIBLE else View.VISIBLE
        holder.back.visibility = if (back) View.VISIBLE else View.INVISIBLE
        holder.front.importantForAccessibility = if (back) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        holder.back.importantForAccessibility = if (back) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    private fun <T : View> Holder.view(id: Int): T = itemView.findViewById(id)

    private fun number(value: Int) = String.format(Locale.getDefault(), "%d", value)

    /** The page of [this] holder (one adapter, so the adapter position is the page); NO_POSITION while it changes. */
    @Suppress("DEPRECATION") // bindingAdapterPosition needs a newer RecyclerView than the one Material brings
    private fun Holder.position(): Int = adapterPosition

    private fun Holder.text(id: Int, value: String) {
        view<TextView>(id).text = value
    }

    companion object {
        const val PAYLOAD_TICK = "tick"
        const val PAYLOAD_QR = "qr"
        private const val TURN_MS = 180L
        private const val CAMERA_DISTANCE = 8_000f
    }
}
