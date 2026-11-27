package io.github.sotsuba.yotsubastp.ui.checkout

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.FormError
import io.github.sotsuba.yotsubastp.booking.Hold
import io.github.sotsuba.yotsubastp.booking.PayMethod
import io.github.sotsuba.yotsubastp.booking.PriceBreakdown
import io.github.sotsuba.yotsubastp.booking.SeatGroup
import io.github.sotsuba.yotsubastp.data.BookingRepository
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.data.LiveInventory
import io.github.sotsuba.yotsubastp.format.EventDateFormat
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.RouteScreen
import io.github.sotsuba.yotsubastp.ui.formatVnd
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Hold + checkout (prototype "checkout"): the seats are held for the catalog's hold time with no extension; a banner
 * counts down (warning color in the last minute); at zero the seats go back and a dialog returns to the map. Back
 * gives the seats back too. Order summary with the price breakdown, the named-ticket form and a sandbox payment: Pay
 * is idempotent (one booking per checkout however often it is tapped); after it the stack is cleared to the map and the
 * tickets open over it.
 */
class CheckoutFragment : Fragment(R.layout.fragment_checkout), RouteScreen {
    override val route: Route.Checkout by lazy {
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
        val event = data.event
        view.findViewById<TextView>(R.id.checkoutBarEvent).text = event.title
        view.findViewById<TextView>(R.id.checkoutEvent).text = event.title
        view.findViewById<TextView>(R.id.checkoutEventMeta).text =
            getString(R.string.queue_event_meta, EventDateFormat.format(event.date, event.time, locale()), event.venueName)
        view.findViewById<View>(R.id.checkoutBack).setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        ViewCompat.setAccessibilityHeading(view.findViewById(R.id.checkoutTitle), true)

        val seats = route.seatIds
        view.findViewById<TextView>(R.id.checkoutSeats).text = SeatGroup.of(seats).joinToString("\n") {
            resources.getQuantityString(R.plurals.checkout_seat_group, it.numbers.size, it.section, it.row, it.numbersText)
        }
        // After a partial hold the user chose to continue with: "3 of 4 tickets".
        view.findViewById<TextView>(R.id.checkoutCount).text = if (route.requested > seats.size) {
            getString(R.string.checkout_tickets_partial, seats.size, route.requested)
        } else {
            resources.getQuantityString(R.plurals.checkout_tickets, seats.size, seats.size)
        }
        val prices = PriceBreakdown.of(seats.map { data.offers[it]?.priceVnd ?: 0 }, catalog.serviceFeeRate)
        bindRow(view, R.id.rowSubtotal, getString(R.string.checkout_ticket_price), formatVnd(prices.subtotalVnd))
        bindRow(view, R.id.rowFee, getString(R.string.checkout_fee), formatVnd(prices.feeVnd))
        view.findViewById<TextView>(R.id.checkoutTotal).text = formatVnd(prices.totalVnd)
        view.findViewById<TextView>(R.id.checkoutBottomTotal).text = formatVnd(prices.totalVnd)
        view.findViewById<TextView>(R.id.checkoutBottomCount).text =
            resources.getQuantityString(R.plurals.checkout_bottom_count, seats.size, seats.size)
        val owned = BookingRepository.bookings(requireContext()).filter { it.eventId == route.eventId }.sumOf { it.seatIds.size }
        view.findViewById<TextView>(R.id.checkoutAccount).text =
            getString(R.string.checkout_account_body, owned + seats.size, data.purchaseLimit)
        ViewCompat.setAccessibilityHeading(view.findViewById(R.id.checkoutNamedTitle), true)
        ViewCompat.setAccessibilityHeading(view.findViewById(R.id.checkoutPayTitle), true)

        bindForm(view)
        bindInsets(view)
        val backWhilePaying = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = Toast.makeText(requireContext(), R.string.checkout_paying_back, Toast.LENGTH_SHORT).show()
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backWhilePaying)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.ui.collect { ui ->
                        renderForm(view, ui)
                        backWhilePaying.isEnabled = ui.paying
                    }
                }
                // Paid already (navigation was dropped) or a payment still running (rotation, process death): finish it.
                if (viewModel.session.paid) return@repeatOnLifecycle navigation().showPurchase(route.eventId)
                if (viewModel.paymentPending) launch { finishPayment() }
                while (true) {
                    val now = SystemClock.elapsedRealtime()
                    renderClock(view, viewModel.secondsLeft(now))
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

    private fun bindForm(view: View) {
        val form = viewModel.ui.value.form
        val name = view.findViewById<TextView>(R.id.checkoutName)
        val email = view.findViewById<TextView>(R.id.checkoutEmail)
        if (name.text.toString() != form.name) name.text = form.name
        if (email.text.toString() != form.email) email.text = form.email
        name.doAfterTextChanged { viewModel.setName(it?.toString().orEmpty()) }
        email.doAfterTextChanged { viewModel.setEmail(it?.toString().orEmpty()) }
        val methods = view.findViewById<RadioGroup>(R.id.checkoutMethods)
        methods.check(METHOD_IDS.getValue(form.method))
        methods.setOnCheckedChangeListener { _, id ->
            METHOD_IDS.entries.firstOrNull { it.value == id }?.key?.let(viewModel::setMethod)
        }
        val agree = view.findViewById<MaterialCheckBox>(R.id.checkoutAgree)
        agree.isChecked = form.agreed
        agree.setOnCheckedChangeListener { _, checked -> viewModel.setAgreed(checked) }
        view.findViewById<Button>(R.id.checkoutPay).setOnClickListener { onPay(view) }
    }

    private fun renderForm(view: View, ui: CheckoutUi) {
        val nameLayout = view.findViewById<TextInputLayout>(R.id.checkoutNameLayout)
        val emailLayout = view.findViewById<TextInputLayout>(R.id.checkoutEmailLayout)
        nameLayout.error = if (FormError.NAME_MISSING in ui.shownErrors) getString(R.string.checkout_error_name) else null
        emailLayout.error = if (FormError.EMAIL_INVALID in ui.shownErrors) getString(R.string.checkout_error_email) else null
        view.findViewById<View>(R.id.checkoutAgreeError).isVisible = FormError.NOT_AGREED in ui.shownErrors
        val pay = view.findViewById<Button>(R.id.checkoutPay)
        pay.isEnabled = !ui.paying
        pay.setText(if (ui.paying) R.string.checkout_paying else R.string.checkout_pay)
        listOf(R.id.checkoutName, R.id.checkoutEmail, R.id.checkoutAgree, R.id.methodCard, R.id.methodWallet, R.id.methodQr)
            .forEach { view.findViewById<View>(it).isEnabled = !ui.paying }
    }

    private fun onPay(view: View) {
        when (viewModel.pay(SystemClock.elapsedRealtime()) { newBookingId() }) {
            PayStart.STARTED -> {
                Toast.makeText(requireContext(), R.string.checkout_pay_note, Toast.LENGTH_LONG).show()
                viewLifecycleOwner.lifecycleScope.launch { finishPayment() }
            }
            PayStart.INVALID -> scrollToFirstError(view)
            PayStart.ALREADY, PayStart.CLOSED -> Unit
        }
    }

    /** Simulated payment round trip, then the booking is stored and the tickets open. Cancelled with the view; resumed after. */
    private suspend fun finishPayment() {
        delay(PAY_LATENCY_MS)
        if (viewModel.completePayment() != null) {
            navigation().showPurchase(route.eventId)
        } else if (viewModel.session.released) {
            showExpired() // seats lost while the payment was pending (process death past the hold time)
        }
    }

    private fun scrollToFirstError(view: View) {
        val errors = viewModel.ui.value.shownErrors
        val target = when {
            FormError.NAME_MISSING in errors -> R.id.checkoutNameLayout
            FormError.EMAIL_INVALID in errors -> R.id.checkoutEmailLayout
            else -> R.id.checkoutAgree
        }
        val scroll = view.findViewById<NestedScrollView>(R.id.checkoutScroll)
        val child = view.findViewById<View>(target)
        scroll.post { scroll.smoothScrollTo(0, (child.top - SCROLL_MARGIN_PX).coerceAtLeast(0)) }
        if (target != R.id.checkoutAgree) view.findViewById<View>(if (target == R.id.checkoutNameLayout) R.id.checkoutName else R.id.checkoutEmail).requestFocus()
    }

    private fun bindRow(view: View, id: Int, label: String, value: String) {
        val row = view.findViewById<View>(id)
        row.findViewById<TextView>(R.id.rowLabel).text = label
        row.findViewById<TextView>(R.id.rowValue).text = value
    }

    private fun renderClock(view: View, secondsLeft: Int) {
        view.findViewById<TextView>(R.id.holdClock).text = String.format(Locale.ROOT, "%02d:%02d", secondsLeft / 60, secondsLeft % 60)
        val warn = secondsLeft <= WARN_SECONDS
        val background = color(if (warn) R.color.md_error_container else R.color.md_primary_container)
        val content = color(if (warn) R.color.md_on_error_container else R.color.md_on_primary_container)
        ViewCompat.setBackgroundTintList(view.findViewById(R.id.holdBanner), ColorStateList.valueOf(background))
        listOf(R.id.holdTitle, R.id.holdBody, R.id.holdClock).forEach { view.findViewById<TextView>(it).setTextColor(content) }
        view.findViewById<ImageView>(R.id.holdIcon).imageTintList = ColorStateList.valueOf(content)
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
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            bottomBar.updatePadding(bottom = bottomBarPadding + maxOf(bars.bottom, ime.bottom))
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
    }

    private fun color(res: Int) = ContextCompat.getColor(requireContext(), res)

    companion object {
        private const val ARG_ROUTE = "route"
        private const val TICK_MS = 250L
        private const val WARN_SECONDS = 60
        private const val PAY_LATENCY_MS = 1_300L // simulated payment round trip (prototype)
        private const val SCROLL_MARGIN_PX = 48
        private val METHOD_IDS = mapOf(PayMethod.CARD to R.id.methodCard, PayMethod.WALLET to R.id.methodWallet, PayMethod.QR to R.id.methodQr)

        /** Prototype booking id: "B" + the time in base 36. */
        private fun newBookingId(): String = "B" + System.currentTimeMillis().toString(36).uppercase(Locale.ROOT)

        fun newInstance(route: Route.Checkout) = CheckoutFragment().apply { arguments = Bundle().apply { putString(ARG_ROUTE, route.encode()) } }
    }
}
