package io.github.sotsuba.yotsubastp.ui.map

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.doOnAttach
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.withStarted
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.account.Allowance
import io.github.sotsuba.yotsubastp.booking.OtherBuyers
import io.github.sotsuba.yotsubastp.booking.PendingHold
import io.github.sotsuba.yotsubastp.booking.PriceBreakdown
import io.github.sotsuba.yotsubastp.data.BookingRepository
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.data.LiveInventory
import io.github.sotsuba.yotsubastp.format.CatalogDates
import io.github.sotsuba.yotsubastp.format.EventDateFormat
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.nav.MapBack
import io.github.sotsuba.yotsubastp.nav.NavRules
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.selection.Rejection
import io.github.sotsuba.yotsubastp.selection.TapFeedback
import io.github.sotsuba.yotsubastp.ui.Buzzer
import io.github.sotsuba.yotsubastp.ui.HoldRequest
import io.github.sotsuba.yotsubastp.ui.LegendBinder
import io.github.sotsuba.yotsubastp.ui.StadiumViewModel
import io.github.sotsuba.yotsubastp.ui.TicketCardAdapter
import io.github.sotsuba.yotsubastp.ui.UiState
import io.github.sotsuba.yotsubastp.ui.formatVnd
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation
import java.text.NumberFormat
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Seat map of one event (argument), with filter, legend, map controls, selection sheet and the top bar. */
class SeatMapFragment : Fragment(R.layout.fragment_seat_map) {
    val eventId: String by lazy { requireNotNull(requireArguments().getString(ARG_EVENT_ID)) }

    private val viewModel: StadiumViewModel by viewModels {
        viewModelFactory {
            initializer { StadiumViewModel(createSavedStateHandle(), EventData.of(CatalogRepository.get(requireContext()), eventId)) }
        }
    }

    private var legend: LegendBinder? = null
    private var partialDialog: AlertDialog? = null
    private var priceSheet: Pair<BottomSheetDialog, PriceFilterBinder>? = null
    private val buzzer by lazy { Buzzer(requireContext()) }
    private var legendExpanded: Boolean? = null // survives while the view is destroyed (fragment on the back stack)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        legendExpanded = savedInstanceState?.takeIf { it.containsKey(KEY_LEGEND_EXPANDED) }?.getBoolean(KEY_LEGEND_EXPANDED)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val mapView = view.findViewById<StadiumMapView>(R.id.stadiumMap)
        val sheet = view.findViewById<View>(R.id.selectionSheet)
        val sheetBehavior = BottomSheetBehavior.from(sheet)
        val totalBar = view.findViewById<View>(R.id.totalBar)
        val sheetHeader = view.findViewById<View>(R.id.sheetHeader)
        val topOverlay = view.findViewById<View>(R.id.topOverlay)
        // Portrait: top bar + filter bar + legend overlay the top of the map. Landscape: they are a side panel next to it.
        val overlaysMap = resources.getBoolean(R.bool.controls_overlay_map)
        val filterBar: View? = view.findViewById(R.id.filterBar) // portrait only
        var statusBarTop = 0
        // No padding on the root: CoordinatorLayout would shift the sheet by it. Insets go to the overlay and the sheet.
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            statusBarTop = bars.top
            if (overlaysMap) {
                // filter bar background runs behind the status bar; the floating legend row keeps side insets
                topOverlay.setPadding(bars.left, 0, bars.right, 0)
                filterBar?.let { it.setPadding(it.paddingLeft, bars.top, it.paddingRight, it.paddingBottom) }
                sheet.setPadding(bars.left, 0, bars.right, 0)
                totalBar.setPadding(bars.left, 0, bars.right, bars.bottom)
            } else {
                topOverlay.setPadding(bars.left, bars.top, 0, bars.bottom)
                sheet.setPadding(0, 0, bars.right, 0)
                totalBar.setPadding(0, 0, bars.right, bars.bottom)
                mapView.topInsetPx = bars.top.toFloat() // map starts right of the panel; only the status bar is inset
                val margin = (CONTROLS_MARGIN_DP * resources.displayMetrics.density).toInt()
                view.findViewById<View>(R.id.mapControls).updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    topMargin = bars.top + margin
                    marginEnd = bars.right + margin
                }
            }
            insets
        }
        // Collapsed sheet = handle + lost-seat notice (when shown), above the fixed total bar; the map fits above both.
        // The sheet ends with a space as tall as the bar, so its last ticket can scroll above the bar.
        val lostNotice = view.findViewById<View>(R.id.lostNotice)
        val totalBarSpace = view.findViewById<View>(R.id.totalBarSpace)
        fun updatePeek() {
            val bar = totalBar.height
            if (bar == 0) return // not laid out yet
            if (totalBarSpace.layoutParams.height != bar) totalBarSpace.updateLayoutParams { height = bar }
            val peek = sheetHeader.top + bar
            if (sheetBehavior.peekHeight != peek) sheetBehavior.peekHeight = peek
            mapView.bottomInsetPx = peek.toFloat()
        }
        updatePeek()
        // The header moves when the notice shows or hides; the bar changes with the navigation-bar inset.
        sheetHeader.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updatePeek() }
        totalBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updatePeek() }
        view.doOnAttach { it.requestApplyInsets() } // a view re-created on back from another screen needs insets again

        bindTopBar(view, bindBack(sheetBehavior))

        mapView.onSeatTap = { id ->
            val rejection = viewModel.toggle(id)
            mapView.feel(TapFeedback.of(rejection)) // felt at once, before any message
            when (rejection) {
                Rejection.BOOKED -> toast(getString(R.string.seat_booked))
                Rejection.LOCKED -> toast(getString(R.string.seat_locked))
                Rejection.LIMIT_REACHED -> toast(limitMessage(viewModel.uiState.value))
                Rejection.UNKNOWN_SEAT, null -> Unit
            }
        }
        view.findViewById<View>(R.id.resetView).setOnClickListener { mapView.resetViewport() }
        view.findViewById<View>(R.id.zoomIn).setOnClickListener { mapView.zoomBy(ZOOM_STEP) }
        view.findViewById<View>(R.id.zoomOut).setOnClickListener { mapView.zoomBy(1f / ZOOM_STEP) }
        val formatVnd = { amount: Int -> formatVnd(amount) }
        val renderTotals = bindTotals(view)
        val holdSeats = view.findViewById<Button>(R.id.holdSeats)
        var holding = false
        fun renderHoldButton(state: UiState) {
            val count = state.selectedSeats.size
            holdSeats.isEnabled = count > 0 && !holding
            holdSeats.text = when {
                holding -> getString(R.string.hold_holding)
                count == 0 -> getString(R.string.hold_seats)
                else -> resources.getQuantityString(R.plurals.hold_seats_count, count, count) // the count it will hold
            }
        }
        holdSeats.setOnClickListener {
            if (holding) return@setOnClickListener
            val snapshot = viewModel.uiState.value.selectedSeats.map { it.id } // exactly what the button said
            holding = true
            renderHoldButton(viewModel.uiState.value)
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    requestHold(mapView, snapshot)
                } finally {
                    holding = false
                    renderHoldButton(viewModel.uiState.value)
                }
            }
        }
        val lostText = view.findViewById<TextView>(R.id.lostText)
        val lostPick = view.findViewById<Button>(R.id.lostPick)
        view.findViewById<View>(R.id.lostDismiss).setOnClickListener { viewModel.dismissLost() }
        // Landscape: label + slider inline in the side panel. Portrait: a chip that opens them in a sheet (T2.22.8).
        val inlinePrice = view.findViewById<View>(R.id.priceRow)?.let { PriceFilterBinder(it, formatVnd, viewModel::setPriceRange) }
        val priceChip: Chip? = view.findViewById(R.id.priceChip)
        priceChip?.setOnClickListener { openPriceSheet(); renderPriceChip(it as Chip, viewModel.uiState.value) }
        priceChip?.setOnCloseIconClickListener {
            if (viewModel.uiState.value.filter.priceRange == null) openPriceSheet() else viewModel.clearPriceRange()
        }
        val renderPrice = { state: UiState ->
            inlinePrice?.render(state)
            priceSheet?.second?.render(state)
            priceChip?.let { renderPriceChip(it, state) }
        }
        renderPrice(viewModel.uiState.value) // before the first draw: the slider must have a valid range
        val adapter = TicketCardAdapter(
            onRemove = { viewModel.toggle(it) },
            onLocate = { id ->
                // collapse first: the map's visible area ends at the collapsed sheet (bottomInsetPx)
                sheetBehavior.state = BottomSheetBehavior.STATE_COLLAPSED
                mapView.locate(id)
            },
            formatVnd = formatVnd,
        )
        view.findViewById<RecyclerView>(R.id.selectedList).adapter = adapter
        // Expanded sheet is at most 60% of the available height.
        view.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            sheetBehavior.maxHeight = ((bottom - top - if (overlaysMap) statusBarTop else 0) * SHEET_MAX_FRACTION).toInt()
        }
        if (overlaysMap && filterBar != null) {
            // Only the filter bar is the top inset. The legend card floats over the map's top-start corner (empty in the
            // default layout) and is collapsible, so expanding/collapsing it never re-fits the map.
            filterBar.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, _ -> mapView.topInsetPx = (topOverlay.top + bottom).toFloat() }
        }
        val legend = LegendBinder(
            root = view.findViewById(R.id.legend),
            toggle = view.findViewById(R.id.legendChip), // portrait only
            expanded = legendExpanded ?: resources.getBoolean(R.bool.legend_expanded_default),
            onToggleType = viewModel::toggleType,
        ).also { legend = it }
        val clear = view.findViewById<View>(R.id.clearFilter)
        val emptyState = view.findViewById<View>(R.id.emptyState)
        clear.setOnClickListener { viewModel.clearFilter() }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    mapView.render(state)
                    clear.visibility = if (state.filter.isEmpty) View.INVISIBLE else View.VISIBLE // INVISIBLE keeps the bar height
                    legend.render(state.filter.hiddenTypes)
                    renderPrice(state)
                    renderHoldButton(state)
                    renderLostNotice(state, lostNotice, lostText, lostPick)
                    lostNotice.post { updatePeek() } // after layout: a GONE notice fires no layout change
                    renderPendingHold(state.pendingHold)
                    renderTotals(state)
                    adapter.submitList(state.selectedSeats)
                    emptyState.isVisible = state.matchCount == 0
                }
            }
        }
        bindLiveInventory(mapView)
        bindOwnedTickets()
    }

    /**
     * Total bar and the expanded sheet's header and breakdown. The total includes the service fee (rate from the
     * catalog, rounded like checkout), so the amount here is the amount paid.
     */
    private fun bindTotals(view: View): (UiState) -> Unit {
        val caption = view.findViewById<TextView>(R.id.totalCaption)
        val amount = view.findViewById<TextView>(R.id.totalAmount)
        val badge = view.findViewById<TextView>(R.id.sheetCountBadge)
        val empty = view.findViewById<View>(R.id.sheetEmpty)
        val breakdown = view.findViewById<View>(R.id.sheetBreakdown)
        val subtotalRow = view.findViewById<View>(R.id.subtotalRow)
        val feeRow = view.findViewById<View>(R.id.feeRow)
        val subtotalLabel = subtotalRow.findViewById<TextView>(R.id.rowLabel)
        val subtotalValue = subtotalRow.findViewById<TextView>(R.id.rowValue)
        val feeValue = feeRow.findViewById<TextView>(R.id.rowValue)
        val feeRate = CatalogRepository.get(requireContext()).serviceFeeRate
        feeRow.findViewById<TextView>(R.id.rowLabel).text =
            getString(R.string.breakdown_fee, NumberFormat.getPercentInstance(locale()).format(feeRate.toDouble()))
        return { state ->
            val count = state.selectedSeats.size
            val prices = PriceBreakdown.of(state.selectedSeats.map { it.priceVnd }, feeRate)
            caption.text = when {
                count > 0 -> getString(R.string.total_caption, count, state.seatsAllowed)
                state.seatsAllowed == 0 -> getString(R.string.total_caption_none)
                else -> resources.getQuantityString(R.plurals.total_caption_empty, state.seatsAllowed, state.seatsAllowed)
            }
            amount.text = if (count > 0) formatVnd(prices.totalVnd) else getString(R.string.total_amount_empty)
            amount.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (count > 0) TOTAL_SP else TOTAL_EMPTY_SP)
            // The amount in the primary colour, like the checkout's total; the empty prompt stays neutral.
            amount.setTextColor(requireContext().getColor(if (count > 0) R.color.md_primary else R.color.md_on_surface))
            badge.text = getString(R.string.sheet_count_badge, count, state.seatsAllowed)
            empty.isVisible = count == 0
            breakdown.isVisible = count > 0
            subtotalLabel.text = resources.getQuantityString(R.plurals.breakdown_subtotal, count, count)
            subtotalValue.text = formatVnd(prices.subtotalVnd)
            feeValue.text = formatVnd(prices.feeVnd)
        }
    }

    /** Tickets already bought for this event count against its limit, on the map too (selection and hold). */
    private fun bindOwnedTickets() {
        val bookings = BookingRepository.flow(requireContext())
        val limit = viewModel.uiState.value.purchaseLimit
        fun owned() = Allowance.of(eventId, limit, bookings.value).owned
        viewModel.setOwnedTickets(owned())
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { bookings.collect { viewModel.setOwnedTickets(owned()) } }
        }
    }

    /**
     * Seats change while the map is open: holds, purchases and, on hot events, other buyers (simulated, prototype
     * `liveTick`). A selected seat another buyer takes leaves the selection, flashes, and stays in the sheet's notice
     * with a nearby seat offered (T2.18.7: never swapped silently).
     */
    private fun bindLiveInventory(mapView: StadiumMapView) {
        val event = CatalogRepository.get(requireContext()).event(eventId)
        val base = viewModel.baseOffers
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                LiveInventory.offers(requireContext(), eventId, base).collect { offers ->
                    // Every lost seat joins the sheet's notice (it says what happened and offers a nearby seat).
                    val lost = viewModel.applyOffers(offers)
                    if (lost.isNotEmpty()) {
                        mapView.flash(lost.first())
                        // A change, reported once by applyOffers: no repeat after rotation (the ViewModel keeps the offers).
                        buzzer.buzz(Buzzer.SEAT_TAKEN)
                    }
                }
            }
        }
        if (!event.hot) return
        val initiallyAvailable = base.values.count { it.status == SeatStatus.AVAILABLE }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(OtherBuyers.TICK_MS)
                    val available = viewModel.uiState.value.offers.filterValues { it.status == SeatStatus.AVAILABLE }.keys.toList()
                    val taken = OtherBuyers.take(available, initiallyAvailable, Random.Default)
                    if (taken.isEmpty()) continue
                    mapView.flash(taken.last())
                    LiveInventory.takenByOthers(eventId, taken)
                }
            }
        }
    }

    /**
     * "Hold seats" (prototype `hold`) for [snapshot]: refused at once when the account may not buy that many;
     * otherwise a simulated server round trip. All held → checkout. None → the lost seats are in the sheet's notice.
     * Some → the user decides (dialog from [UiState.pendingHold]): continue with fewer, or go back (released).
     */
    private suspend fun requestHold(mapView: StadiumMapView, snapshot: List<String>) {
        val context = requireContext()
        val catalog = CatalogRepository.get(context)
        val event = catalog.event(eventId)
        if (snapshot.size > viewModel.uiState.value.seatsAllowed) return longToast(limitMessage(viewModel.uiState.value))
        delay(Random.nextLong(HOLD_LATENCY_MIN_MS, HOLD_LATENCY_MAX_MS))
        // The answer is applied only while the screen is started: left during the round trip (Home), it waits for the
        // user to come back, so seats are never held without a checkout screen to show or release them.
        viewLifecycleOwner.lifecycle.withStarted {
            val expiresAt = SystemClock.elapsedRealtime() + catalog.holdMinutes * 60_000L
            val request = viewModel.requestHold(snapshot, event.hot, Random.Default, expiresAt)
            if (request is HoldRequest.Refused) return@withStarted longToast(limitMessage(viewModel.uiState.value))
            val (result, requested) = request as HoldRequest.Done
            val lost = result.lost.map { it.seatId }
            if (lost.isNotEmpty()) {
                LiveInventory.takenByOthers(eventId, lost)
                buzzer.buzz(Buzzer.SEAT_TAKEN) // with the notice or the partial-hold dialog
            }
            if (result.held.isNotEmpty()) LiveInventory.hold(eventId, result.held)
            when {
                lost.isEmpty() -> navigation().navigate(Route.Checkout(eventId, result.held, expiresAt, requested))
                result.held.isEmpty() -> mapView.flash(lost.first()) // the notice says which and offers seats nearby
                else -> Unit // partial: the state's pendingHold shows the decision dialog
            }
        }
    }

    /** Why no more seats: the event's limit, or (with tickets already bought) how many are left, or none. */
    private fun limitMessage(state: UiState): String = when {
        state.ownedTickets == 0 -> resources.getQuantityString(R.plurals.seat_limit_reached, state.purchaseLimit, state.purchaseLimit)
        state.seatsAllowed == 0 -> getString(R.string.hold_limit_none)
        else -> resources.getQuantityString(R.plurals.hold_limit_left, state.ownedTickets, state.ownedTickets, state.seatsAllowed)
    }

    private fun renderLostNotice(state: UiState, notice: View, text: TextView, pick: Button) {
        val lost = state.lostSeats
        notice.isVisible = lost.isNotEmpty()
        if (lost.isEmpty()) return
        val selected = state.selectedIds.size
        text.text = resources.getQuantityString(
            R.plurals.lost_notice, lost.size, lost.size, lost.joinToString(", ") { it.seatId }, selected, selected + lost.size,
        )
        // One nearby seat at a time, for the first lost seat that has one and while the limit allows another seat.
        val offer = lost.firstOrNull { it.suggestion != null }?.takeIf { selected < state.seatsAllowed }
        pick.isVisible = offer != null
        if (offer != null) {
            pick.text = getString(R.string.lost_pick, offer.suggestion)
            pick.setOnClickListener {
                when (viewModel.pickInstead(offer.seatId)) {
                    Rejection.LIMIT_REACHED -> toast(limitMessage(viewModel.uiState.value))
                    else -> Unit
                }
            }
        }
    }

    /** Partial hold: the user must choose; the dialog is rebuilt from the state after rotation. */
    private fun renderPendingHold(pending: PendingHold?) {
        if (pending == null) {
            partialDialog?.dismiss()
            partialDialog = null
            return
        }
        if (partialDialog?.isShowing == true) return
        partialDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.partial_title)
            .setMessage(getString(R.string.partial_body, pending.held.size, pending.requested, pending.lost.joinToString(", ")))
            .setCancelable(false)
            .setPositiveButton(resources.getQuantityString(R.plurals.partial_continue, pending.held.size, pending.held.size)) { _, _ ->
                partialDialog = null
                viewModel.continueHold()?.let {
                    navigation().navigate(Route.Checkout(eventId, it.held, it.expiresAtMs, it.requested))
                }
            }
            .setNegativeButton(R.string.partial_back) { _, _ ->
                partialDialog = null
                viewModel.uiState.value.pendingHold?.let { LiveInventory.release(eventId, it.held) } // on sale before reselecting
                viewModel.abandonHold()
            }
            .show()
    }


    /**
     * Header: back, the event (date badge, title, time · venue; tap → event detail, like the checkout's ticket band),
     * My tickets. The arrow leaves the map even while the sheet is open: only system back collapses the sheet first.
     */
    private fun bindTopBar(view: View, sheetBack: OnBackPressedCallback) {
        val event = CatalogRepository.get(requireContext()).event(eventId)
        CatalogDates.dayAndMonth(event.date, locale())?.let { (day, month) ->
            view.findViewById<TextView>(R.id.eventBadgeDay).text = day
            view.findViewById<TextView>(R.id.eventBadgeMonth).text = month
        }
        view.findViewById<TextView>(R.id.eventTitle).text = event.title
        view.findViewById<TextView>(R.id.eventDate).text = getString(R.string.map_header_meta, event.time, event.venueName)
        view.findViewById<View>(R.id.eventTitleBlock).apply {
            contentDescription = listOf(event.title, EventDateFormat.format(event.date, event.time, locale()), event.venueName).joinToString(", ")
            setOnClickListener { navigation().navigate(Route.EventDetail(eventId)) }
            ViewCompat.replaceAccessibilityAction(this, AccessibilityActionCompat.ACTION_CLICK, getString(R.string.event_info), null)
        }
        view.findViewById<View>(R.id.mapBack).setOnClickListener {
            sheetBack.isEnabled = false
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
        view.findViewById<View>(R.id.myTickets).setOnClickListener { navigation().navigate(Route.Tickets) }
    }

    /** Back collapses an expanded sheet first (NavRules.backOnMap); otherwise the callback is off and back leaves the map (to the detail or Events under it). */
    private fun bindBack(sheetBehavior: BottomSheetBehavior<View>): OnBackPressedCallback {
        val callback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                sheetBehavior.state = BottomSheetBehavior.STATE_COLLAPSED
            }
        }
        fun update(state: Int) {
            val expanded = state == BottomSheetBehavior.STATE_EXPANDED || state == BottomSheetBehavior.STATE_HALF_EXPANDED
            callback.isEnabled = NavRules.backOnMap(expanded) == MapBack.COLLAPSE_SHEET
        }
        sheetBehavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) = update(newState)
            override fun onSlide(bottomSheet: View, slideOffset: Float) = Unit
        })
        update(sheetBehavior.state)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, callback)
        return callback
    }

    private fun toast(text: String) = Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()

    /** "Price ▾" when unfiltered (the arrow also opens the sheet); the active range + × when filtered. */
    private fun renderPriceChip(chip: Chip, state: UiState) {
        val bounds = state.priceBounds
        chip.isVisible = bounds != null
        val range = state.filter.priceRange
        chip.isChecked = range != null // a click toggles it: always put it back to the state
        chip.text = if (range == null) getString(R.string.price_chip)
            else getString(R.string.detail_price_range, formatVnd(range.minVnd), formatVnd(range.maxVnd))
        chip.setCloseIconResource(if (range == null) R.drawable.ic_dropdown else R.drawable.ic_close)
        chip.closeIconContentDescription = getString(if (range == null) R.string.price_chip_open_desc else R.string.price_chip_clear_desc)
    }

    /** Slider in a sheet with no dim, so the seats re-color behind it while dragging. Not restored after rotation. */
    @SuppressLint("InflateParams") // dialog content: no parent until setContentView
    private fun openPriceSheet() {
        if (priceSheet?.first?.isShowing == true) return
        val content = layoutInflater.inflate(R.layout.view_price_sheet, null)
        content.findViewById<View>(R.id.clearFilter).isVisible = false // the chip row has Clear
        val binder = PriceFilterBinder(content.findViewById(R.id.priceRow), { formatVnd(it) }, viewModel::setPriceRange)
        binder.render(viewModel.uiState.value)
        val dialog = BottomSheetDialog(requireContext()).apply {
            setContentView(content)
            window?.setDimAmount(0f)
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            behavior.skipCollapsed = true
            setOnDismissListener { if (priceSheet?.first === this) priceSheet = null }
        }
        priceSheet = dialog to binder
        dialog.show()
    }

    /** Hold and takeover messages are sentences that tell the user what to do next: give them time to read. */
    private fun longToast(text: String) = Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show()

    override fun onDestroyView() {
        partialDialog?.dismiss() // shown again from the state when the view comes back
        partialDialog = null
        priceSheet?.first?.dismiss()
        priceSheet = null
        legendExpanded = legend?.expanded ?: legendExpanded
        legend = null
        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        (legend?.expanded ?: legendExpanded)?.let { outState.putBoolean(KEY_LEGEND_EXPANDED, it) }
    }

    companion object {
        private const val ARG_EVENT_ID = "event_id"
        private const val KEY_LEGEND_EXPANDED = "legend_expanded"
        private const val SHEET_MAX_FRACTION = 0.6f
        private const val TOTAL_SP = 24f
        private const val TOTAL_EMPTY_SP = 18f
        private const val ZOOM_STEP = 1.5f
        private const val CONTROLS_MARGIN_DP = 8f
        private const val HOLD_LATENCY_MIN_MS = 450L // simulated server round trip (prototype)
        private const val HOLD_LATENCY_MAX_MS = 1_300L

        fun newInstance(eventId: String) = SeatMapFragment().apply { arguments = Bundle().apply { putString(ARG_EVENT_ID, eventId) } }
    }
}
