package io.github.sotsuba.yotsubastp.ui.map

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.slider.RangeSlider
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.data.LastEventStore
import io.github.sotsuba.yotsubastp.format.EventDateFormat
import io.github.sotsuba.yotsubastp.nav.MapBack
import io.github.sotsuba.yotsubastp.nav.NavRules
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.selection.PriceRange
import io.github.sotsuba.yotsubastp.selection.Rejection
import io.github.sotsuba.yotsubastp.ui.LegendBinder
import io.github.sotsuba.yotsubastp.ui.SelectedSeatAdapter
import io.github.sotsuba.yotsubastp.ui.StadiumViewModel
import io.github.sotsuba.yotsubastp.ui.UiState
import io.github.sotsuba.yotsubastp.ui.formatVnd
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation
import kotlinx.coroutines.launch

/** The hub: seat map of one event (argument), with filter, legend, map controls, selection sheet and the top bar. */
class SeatMapFragment : Fragment(R.layout.fragment_seat_map) {
    val eventId: String by lazy { requireNotNull(requireArguments().getString(ARG_EVENT_ID)) }

    private val viewModel: StadiumViewModel by viewModels {
        viewModelFactory {
            initializer { StadiumViewModel(createSavedStateHandle(), EventData.of(CatalogRepository.get(requireContext()), eventId)) }
        }
    }
    /** Seats selected for this event (the Events screen asks before a switch drops them). */
    val selectedCount: Int get() = viewModel.uiState.value.selectedIds.size

    private var legend: LegendBinder? = null
    private var legendExpanded: Boolean? = null // survives while the view is destroyed (fragment on the back stack)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        legendExpanded = savedInstanceState?.takeIf { it.containsKey(KEY_LEGEND_EXPANDED) }?.getBoolean(KEY_LEGEND_EXPANDED)
        LastEventStore(requireContext()).eventId = eventId
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val mapView = view.findViewById<StadiumMapView>(R.id.stadiumMap)
        val sheet = view.findViewById<View>(R.id.selectionSheet)
        val sheetBehavior = BottomSheetBehavior.from(sheet)
        val topOverlay = view.findViewById<View>(R.id.topOverlay)
        // Portrait: top bar + filter bar + legend overlay the top of the map. Landscape: they are a side panel next to it.
        val overlaysMap = resources.getBoolean(R.bool.controls_overlay_map)
        val filterBar: View? = view.findViewById(R.id.filterBar) // portrait only
        var statusBarTop = 0
        val peekBase = sheetBehavior.peekHeight
        // No padding on the root: CoordinatorLayout would shift the sheet by it. Insets go to the overlay and the sheet.
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            statusBarTop = bars.top
            if (overlaysMap) {
                // filter bar background runs behind the status bar; the floating legend row keeps side insets
                topOverlay.setPadding(bars.left, 0, bars.right, 0)
                filterBar?.let { it.setPadding(it.paddingLeft, bars.top, it.paddingRight, it.paddingBottom) }
                sheet.setPadding(bars.left, 0, bars.right, bars.bottom)
            } else {
                topOverlay.setPadding(bars.left, bars.top, 0, bars.bottom)
                sheet.setPadding(0, 0, bars.right, bars.bottom)
                mapView.topInsetPx = bars.top.toFloat() // map starts right of the panel; only the status bar is inset
                val margin = (CONTROLS_MARGIN_DP * resources.displayMetrics.density).toInt()
                view.findViewById<View>(R.id.mapControls).updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    topMargin = bars.top + margin
                    marginEnd = bars.right + margin
                }
            }
            sheetBehavior.peekHeight = peekBase
            mapView.bottomInsetPx = peekBase.toFloat() // collapsed sheet covers the map bottom: fit above it
            insets
        }
        view.doOnAttach { it.requestApplyInsets() } // a view re-created on back from another screen needs insets again

        bindTopBar(view)
        bindBack(sheetBehavior)

        mapView.onSeatTap = { id ->
            when (viewModel.toggle(id)) {
                Rejection.BOOKED -> toast(getString(R.string.seat_booked))
                Rejection.LOCKED -> toast(getString(R.string.seat_locked))
                Rejection.LIMIT_REACHED -> {
                    val limit = viewModel.uiState.value.purchaseLimit
                    toast(resources.getQuantityString(R.plurals.seat_limit_reached, limit, limit))
                }
                Rejection.UNKNOWN_SEAT, null -> Unit
            }
        }
        view.findViewById<View>(R.id.resetView).setOnClickListener { mapView.resetViewport() }
        view.findViewById<View>(R.id.zoomIn).setOnClickListener { mapView.zoomBy(ZOOM_STEP) }
        view.findViewById<View>(R.id.zoomOut).setOnClickListener { mapView.zoomBy(1f / ZOOM_STEP) }
        val formatVnd = { amount: Int -> formatVnd(amount) }
        val summary = view.findViewById<TextView>(R.id.sheetSummary)
        val sheetEmpty = view.findViewById<View>(R.id.sheetEmpty)
        val holdSeats = view.findViewById<View>(R.id.holdSeats)
        holdSeats.setOnClickListener { toast(getString(R.string.hold_not_available)) }
        val selectionChip = view.findViewById<TextView>(R.id.selectionChip)
        val priceRow = view.findViewById<View>(R.id.priceRow)
        val priceLabel = view.findViewById<TextView>(R.id.priceLabel)
        val priceSlider = view.findViewById<RangeSlider>(R.id.priceSlider)
        priceSlider.setLabelFormatter { formatVnd(it.toInt()) }
        priceSlider.addOnChangeListener { slider, _, fromUser ->
            if (fromUser) viewModel.setPriceRange(slider.values[0].toInt(), slider.values[1].toInt())
        }
        val renderPrice = { state: UiState ->
            val bounds = state.priceBounds
            priceRow.isVisible = bounds != null
            if (bounds != null) {
                if (priceSlider.valueFrom != bounds.minVnd.toFloat() || priceSlider.valueTo != bounds.maxVnd.toFloat()) {
                    priceSlider.valueFrom = bounds.minVnd.toFloat()
                    priceSlider.valueTo = bounds.maxVnd.toFloat()
                    priceSlider.stepSize = PriceRange.STEP_VND.toFloat()
                }
                val range = state.filter.priceRange ?: bounds
                val shown = listOf(range.minVnd.toFloat(), range.maxVnd.toFloat())
                if (priceSlider.values != shown) priceSlider.setValues(shown)
                priceLabel.text = getString(R.string.price_range_label, formatVnd(range.minVnd), formatVnd(range.maxVnd))
            }
        }
        renderPrice(viewModel.uiState.value) // before the first draw: the slider must have a valid range
        val adapter = SelectedSeatAdapter(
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
            expanded = legendExpanded ?: resources.getBoolean(R.bool.legend_expanded_default),
            onToggleType = viewModel::toggleType,
            onToggleStatus = viewModel::toggleStatus,
        ).also { legend = it }
        val clear = view.findViewById<View>(R.id.clearFilter)
        val emptyState = view.findViewById<View>(R.id.emptyState)
        clear.setOnClickListener { viewModel.clearFilter() }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    mapView.render(state)
                    clear.visibility = if (state.filter.isEmpty) View.INVISIBLE else View.VISIBLE // INVISIBLE keeps the bar height
                    legend.render(state.filter.hiddenStatuses, state.filter.hiddenTypes)
                    renderPrice(state)
                    holdSeats.isEnabled = state.selectedSeats.isNotEmpty()
                    val focused = state.focusedSeat
                    selectionChip.isVisible = focused != null
                    if (focused != null) selectionChip.text = getString(R.string.selection_chip, focused.section, focused.row, focused.number)
                    summary.text = resources.getQuantityString(
                        R.plurals.sheet_summary, state.selectedSeats.size, state.selectedSeats.size, formatVnd(state.totalVnd),
                    )
                    sheetEmpty.isVisible = state.selectedSeats.isEmpty()
                    adapter.submitList(state.selectedSeats)
                    emptyState.isVisible = state.matchCount == 0
                }
            }
        }
    }

    private fun bindTopBar(view: View) {
        val event = CatalogRepository.get(requireContext()).event(eventId)
        view.findViewById<TextView>(R.id.eventTitle).text = event.title
        view.findViewById<TextView>(R.id.eventDate).text = EventDateFormat.format(event.date, event.time, locale())
        view.findViewById<View>(R.id.eventTitleBlock).apply {
            contentDescription = getString(R.string.event_switch_desc, event.title)
            setOnClickListener { navigation().navigate(Route.Events) }
        }
        view.findViewById<View>(R.id.eventInfo).setOnClickListener { navigation().navigate(Route.EventDetail(eventId)) }
        view.findViewById<View>(R.id.myTickets).setOnClickListener { navigation().navigate(Route.Tickets) }
    }

    /** Back collapses an expanded sheet first (NavRules.backOnMap); otherwise the callback is off and back leaves the app. */
    private fun bindBack(sheetBehavior: BottomSheetBehavior<View>) {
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
    }

    private fun toast(text: String) = Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()

    override fun onDestroyView() {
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
        private const val ZOOM_STEP = 1.5f
        private const val CONTROLS_MARGIN_DP = 8f

        fun newInstance(eventId: String) = SeatMapFragment().apply { arguments = Bundle().apply { putString(ARG_EVENT_ID, eventId) } }
    }
}
