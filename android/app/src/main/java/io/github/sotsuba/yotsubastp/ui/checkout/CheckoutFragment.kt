package io.github.sotsuba.yotsubastp.ui.checkout

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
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
import io.github.sotsuba.yotsubastp.booking.Hold
import io.github.sotsuba.yotsubastp.booking.PriceBreakdown
import io.github.sotsuba.yotsubastp.booking.SeatGroup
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
 * gives the seats back too. Order summary with the price breakdown. Form and payment: M2.18 group 3.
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
                    override fun hold(hold: Hold) = LiveInventory.hold(hold.eventId, hold.seatIds)
                    override fun release(hold: Hold, reason: ReleaseReason) {
                        LiveInventory.release(hold.eventId, hold.seatIds)
                        if (reason == ReleaseReason.LEFT) Toast.makeText(app, R.string.hold_released, Toast.LENGTH_SHORT).show()
                    }
                }
                val hold = Hold(route.eventId, route.seatIds, route.expiresAtMs)
                CheckoutViewModel(createSavedStateHandle(), hold, holds, SystemClock.elapsedRealtime())
            }
        }
    }

    private var expiredShown = false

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
            getString(R.string.checkout_seat_group, it.section, it.row, it.numbersText)
        }
        view.findViewById<TextView>(R.id.checkoutCount).text = resources.getQuantityString(R.plurals.checkout_tickets, seats.size, seats.size)
        val prices = PriceBreakdown.of(seats.map { data.offers[it]?.priceVnd ?: 0 }, catalog.serviceFeeRate)
        bindRow(view, R.id.rowSubtotal, getString(R.string.checkout_ticket_price), formatVnd(prices.subtotalVnd))
        bindRow(view, R.id.rowFee, getString(R.string.checkout_fee), formatVnd(prices.feeVnd))
        view.findViewById<TextView>(R.id.checkoutTotal).text = formatVnd(prices.totalVnd)

        bindInsets(view)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val now = SystemClock.elapsedRealtime()
                    renderClock(view, viewModel.secondsLeft(now))
                    if (viewModel.expireIfDue(now)) {
                        showExpired()
                        break
                    }
                    delay(TICK_MS)
                }
            }
        }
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
        if (expiredShown) return
        expiredShown = true
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.hold_expired_title)
            .setMessage(R.string.hold_expired_body)
            .setCancelable(false)
            .setPositiveButton(R.string.ok) { _, _ -> navigation().navigate(Route.SeatMap(route.eventId)) }
            .show()
    }

    private fun bindInsets(view: View) {
        val scroll = view.findViewById<NestedScrollView>(R.id.checkoutScroll)
        val scrollBottom = scroll.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            scroll.updatePadding(bottom = scrollBottom + bars.bottom)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
    }

    private fun color(res: Int) = ContextCompat.getColor(requireContext(), res)

    companion object {
        private const val ARG_ROUTE = "route"
        private const val TICK_MS = 250L
        private const val WARN_SECONDS = 60

        fun newInstance(route: Route.Checkout) = CheckoutFragment().apply { arguments = Bundle().apply { putString(ARG_ROUTE, route.encode()) } }
    }
}
