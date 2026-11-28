package io.github.sotsuba.yotsubastp.ui.checkout

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.alerts.AlertKind
import io.github.sotsuba.yotsubastp.alerts.Alerts
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.Hold
import io.github.sotsuba.yotsubastp.booking.PayMethod
import io.github.sotsuba.yotsubastp.booking.PriceBreakdown
import io.github.sotsuba.yotsubastp.data.BookingRepository
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.data.LiveInventory
import io.github.sotsuba.yotsubastp.data.PrefsAlertMarks
import io.github.sotsuba.yotsubastp.format.EventDateFormat
import io.github.sotsuba.yotsubastp.model.SeatOffer
import io.github.sotsuba.yotsubastp.model.SeatParts
import io.github.sotsuba.yotsubastp.model.TicketType
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.Buzzer
import io.github.sotsuba.yotsubastp.ui.formatVnd
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Hold + checkout (M2.28 variant F): the seats are held for the catalog's hold time with no extension; a chip in the
 * top bar counts down (warning color in the last minute); at zero the seats go back and a dialog returns to the map.
 * Back gives the seats back too. One ticket (fixed-height band that opens the event detail, one line per seat, stub
 * with subtotal and fee), the payment method row and the implicit consent line; the total sits once, next to Pay.
 * Pay is idempotent (one booking per checkout however often it is tapped); after it the stack is cleared to the map
 * and the tickets open over it.
 */
class CheckoutFragment : Fragment(R.layout.fragment_checkout) {
    private val route: Route.Checkout by lazy {
        requireNotNull(Route.decode(requireArguments().getString(ARG_ROUTE).orEmpty()) as? Route.Checkout)
    }

    private val viewModel: CheckoutViewModel by viewModels {
        viewModelFactory {
            initializer {
                val app = requireContext().applicationContext
                val holds = object : SeatHolds {
                    override fun hold(hold: Hold) = LiveInventory.tryHold(app, hold.eventId, hold.seatIds, EventData.of(CatalogRepository.get(app), hold.eventId).offers)
                    override fun release(hold: Hold, reason: ReleaseReason) {
                        LiveInventory.release(hold.eventId, hold.seatIds)
                        if (reason == ReleaseReason.LEFT) Toast.makeText(app, R.string.hold_released, Toast.LENGTH_SHORT).show()
                    }

                    override fun buy(booking: Booking) {
                        BookingRepository.add(app, booking)
                        LiveInventory.release(booking.eventId, booking.seatIds) // now bought (BOOKED), no longer held
                    }
                }
                val hold = Hold(route.eventId, route.seatIds, route.expiresAtMs)
                CheckoutViewModel(createSavedStateHandle(), hold, holds, SystemClock.elapsedRealtime())
            }
        }
    }

    private var expiredDialog: AlertDialog? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val catalog = CatalogRepository.get(requireContext())
        val data = EventData.of(catalog, route.eventId)
        view.findViewById<View>(R.id.checkoutBack).setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        ViewCompat.setAccessibilityHeading(view.findViewById(R.id.checkoutTitle), true)
        view.findViewById<View>(R.id.checkoutTicket).clipToOutline = true // rounds the band's corners
        bindBand(view, data)

        val seats = route.seatIds
        val list = view.findViewById<ViewGroup>(R.id.checkoutSeatList)
        seats.forEach { list.addView(seatLine(list, it, data.offers[it])) }
        val prices = PriceBreakdown.of(seats.map { data.offers[it]?.priceVnd ?: 0 }, catalog.serviceFeeRate)
        // After a partial hold the user chose to continue with: "Subtotal · 3 of 4 tickets".
        val subtotalLabel = if (route.requested > seats.size) {
            resources.getQuantityString(R.plurals.checkout_subtotal_partial, route.requested, seats.size, route.requested)
        } else {
            resources.getQuantityString(R.plurals.breakdown_subtotal, seats.size, seats.size)
        }
        bindRow(view, R.id.rowSubtotal, subtotalLabel, formatVnd(prices.subtotalVnd))
        bindRow(view, R.id.rowFee, getString(R.string.checkout_fee), formatVnd(prices.feeVnd))
        val total = formatVnd(prices.totalVnd)
        view.findViewById<TextView>(R.id.checkoutTotal).text = total
        view.findViewById<View>(R.id.checkoutTotalBlock).contentDescription = getString(R.string.checkout_total_desc, total)

        bindForm(view)
        bindInsets(view)
        val backWhilePaying = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = Toast.makeText(requireContext(), R.string.checkout_paying_back, Toast.LENGTH_SHORT).show()
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backWhilePaying)
        val alerts = Alerts(PrefsAlertMarks(requireContext()))
        val buzzer = Buzzer(requireContext())
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.ui.collect { ui ->
                        renderForm(view, ui)
                        backWhilePaying.isEnabled = ui.paying
                    }
                }
                // Paid already (navigation was dropped) or a payment still running (rotation, process death): finish it.
                if (viewModel.session.paid) return@repeatOnLifecycle navigation().showPurchase(requireNotNull(viewModel.session.bookingId))
                if (viewModel.paymentPending) launch { finishPayment() }
                while (true) {
                    val now = SystemClock.elapsedRealtime()
                    renderClock(view, viewModel.secondsLeft(now))
                    // Once per hold: not again after rotating, leaving and coming back, or a re-hold after process death.
                    val hold = viewModel.hold
                    if (alerts.shouldFire(AlertKind.HOLD_LAST_MINUTE, hold.alertId, hold.inLastMinute(now) && viewModel.session.open(now))) {
                        buzzer.buzz(Buzzer.LAST_MINUTE)
                    }
                    if (viewModel.session.paid || viewModel.paymentPending) break // the clock stops at Pay (prototype)
                    if (viewModel.expireIfDue(now)) {
                        showExpired()
                        break
                    }
                    delay(TICK_MS)
                }
            }
        }
    }

    /** Fixed-height band: one line each for date, title (shrinks, then ellipsizes) and venue; tap → event detail. */
    private fun bindBand(view: View, data: EventData) {
        val event = data.event
        val date = EventDateFormat.format(event.date, event.time, locale())
        val venue = getString(R.string.checkout_venue, event.venueName, event.city)
        view.findViewById<TextView>(R.id.checkoutDate).text = date
        view.findViewById<TextView>(R.id.checkoutEvent).text = event.title
        view.findViewById<TextView>(R.id.checkoutVenue).text = venue
        view.findViewById<View>(R.id.checkoutBand).apply {
            contentDescription = getString(R.string.checkout_band_desc, date, event.title, venue)
            setOnClickListener { navigation().navigate(Route.EventDetail(event.id)) }
        }
    }

    /** One seat: the map's type swatch, "Section · Row · Seat", "Accessible" under it when it applies, price. */
    private fun seatLine(parent: ViewGroup, seatId: String, offer: SeatOffer?): View {
        val line = LayoutInflater.from(parent.context).inflate(R.layout.item_checkout_seat, parent, false)
        val where = SeatParts.parse(seatId)?.let { getString(R.string.selection_chip, it.section, it.row, it.number) } ?: seatId
        val accessible = offer?.type == TicketType.ACCESSIBLE
        val price = formatVnd(offer?.priceVnd ?: 0)
        line.findViewById<ImageView>(R.id.seatSwatch)
            .setImageResource(if (accessible) R.drawable.ic_type_accessible else R.drawable.ic_type_standard)
        line.findViewById<TextView>(R.id.seatWhere).text = where
        line.findViewById<View>(R.id.seatTag).visibility = if (accessible) View.VISIBLE else View.GONE
        line.findViewById<TextView>(R.id.seatPrice).text = price
        line.contentDescription = listOfNotNull(where, getString(R.string.ticket_type_accessible).takeIf { accessible }, price).joinToString(", ")
        return line
    }

    private fun bindForm(view: View) {
        view.findViewById<Button>(R.id.checkoutPay).setOnClickListener { onPay() }
        // The row opens the payment method screen from T2.28.5 on; until then it only shows the method.
    }

    private fun renderForm(view: View, ui: CheckoutUi) {
        val pay = view.findViewById<Button>(R.id.checkoutPay)
        pay.isEnabled = !ui.paying
        pay.setText(if (ui.paying) R.string.checkout_paying else R.string.checkout_pay)
        view.findViewById<View>(R.id.checkoutBand).isEnabled = !ui.paying // no leaving while paying, like back
        val look = METHOD_LOOKS.getValue(ui.form.method)
        view.findViewById<TextView>(R.id.checkoutPayWithMethod).setText(look.name)
        view.findViewById<ImageView>(R.id.checkoutPayWithIcon).setImageResource(look.icon)
    }

    private fun onPay() {
        when (viewModel.pay(SystemClock.elapsedRealtime()) { newBookingId() }) {
            PayStart.STARTED -> {
                Toast.makeText(requireContext(), R.string.checkout_pay_note, Toast.LENGTH_LONG).show()
                viewLifecycleOwner.lifecycleScope.launch { finishPayment() }
            }
            PayStart.ALREADY, PayStart.CLOSED -> Unit
        }
    }

    /** Simulated payment round trip, then the booking is stored and the tickets open. Cancelled with the view; resumed after. */
    private suspend fun finishPayment() {
        delay(PAY_LATENCY_MS)
        val booking = viewModel.completePayment()
        if (booking != null) {
            navigation().showPurchase(booking.id)
        } else if (viewModel.session.released) {
            showExpired() // seats lost while the payment was pending (process death past the hold time)
        }
    }

    private fun bindRow(view: View, id: Int, label: String, value: String) {
        val row = view.findViewById<View>(id)
        row.findViewById<TextView>(R.id.rowLabel).text = label
        row.findViewById<TextView>(R.id.rowValue).text = value
    }

    private fun renderClock(view: View, secondsLeft: Int) {
        val clock = String.format(Locale.ROOT, "%02d:%02d", secondsLeft / 60, secondsLeft % 60)
        val chip = view.findViewById<TextView>(R.id.holdClock)
        chip.text = getString(R.string.checkout_hold_chip, clock)
        chip.contentDescription = getString(R.string.checkout_hold_desc, clock)
        val warn = secondsLeft <= WARN_SECONDS
        val content = color(if (warn) R.color.md_error else R.color.md_tertiary)
        ViewCompat.setBackgroundTintList(chip, ColorStateList.valueOf(color(if (warn) R.color.checkout_timer_warn_bg else R.color.checkout_timer_bg)))
        chip.setTextColor(content)
        TextViewCompat.setCompoundDrawableTintList(chip, ColorStateList.valueOf(content)) // not setTint: ic_timer is shared
    }

    private fun showExpired() {
        if (expiredDialog?.isShowing == true) return
        expiredDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.hold_expired_title)
            .setMessage(R.string.hold_expired_body)
            .setCancelable(false)
            .setPositiveButton(R.string.ok) { _, _ -> navigation().navigate(Route.SeatMap(route.eventId)) }
            .show()
    }

    override fun onDestroyView() {
        expiredDialog?.dismiss() // shown again by the clock loop of the new view (the hold stays expired)
        expiredDialog = null
        super.onDestroyView()
    }

    private fun bindInsets(view: View) {
        val bottomBar = view.findViewById<View>(R.id.checkoutBottom)
        val bottomBarPadding = bottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            bottomBar.updatePadding(bottom = bottomBarPadding + bars.bottom)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
    }

    private fun color(res: Int) = ContextCompat.getColor(requireContext(), res)

    /** How the Pay-with row shows a method. */
    private class MethodLook(@StringRes val name: Int, @DrawableRes val icon: Int)

    companion object {
        private const val ARG_ROUTE = "route"
        private const val TICK_MS = 250L
        private const val WARN_SECONDS = 60
        private const val PAY_LATENCY_MS = 1_300L // simulated payment round trip (prototype)
        private val METHOD_LOOKS = mapOf(
            PayMethod.CARD to MethodLook(R.string.checkout_method_card, R.drawable.ic_card),
            PayMethod.WALLET to MethodLook(R.string.checkout_method_wallet, R.drawable.ic_wallet),
            PayMethod.QR to MethodLook(R.string.checkout_method_qr, R.drawable.ic_qr),
        )

        /** Prototype booking id: "B" + the time in base 36. */
        private fun newBookingId(): String = "B" + System.currentTimeMillis().toString(36).uppercase(Locale.ROOT)

        fun newInstance(route: Route.Checkout) = CheckoutFragment().apply { arguments = Bundle().apply { putString(ARG_ROUTE, route.encode()) } }
    }
}
