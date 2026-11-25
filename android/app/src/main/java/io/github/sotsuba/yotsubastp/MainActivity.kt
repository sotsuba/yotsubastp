package io.github.sotsuba.yotsubastp

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.slider.RangeSlider
import io.github.sotsuba.yotsubastp.data.CatalogParser
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.selection.PriceRange
import io.github.sotsuba.yotsubastp.selection.Rejection
import io.github.sotsuba.yotsubastp.ui.LegendBinder
import io.github.sotsuba.yotsubastp.ui.UiState
import io.github.sotsuba.yotsubastp.ui.SelectedSeatAdapter
import io.github.sotsuba.yotsubastp.ui.StadiumViewModel
import io.github.sotsuba.yotsubastp.ui.map.StadiumMapView
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private val viewModel: StadiumViewModel by viewModels {
        viewModelFactory { initializer { StadiumViewModel(createSavedStateHandle(), loadFeaturedEvent()) } }
    }
    private lateinit var legend: LegendBinder

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark-only app: light system-bar icons regardless of the system light/dark setting.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(getColor(R.color.system_bar_scrim)),
        )
        setContentView(R.layout.activity_main)
        val mapView = findViewById<StadiumMapView>(R.id.stadiumMap)
        val sheet = findViewById<View>(R.id.selectionSheet)
        val topOverlay = findViewById<View>(R.id.topOverlay)
        // Portrait: filter bar + legend overlay the top of the map. Landscape: they are a side panel next to it.
        val overlaysMap = resources.getBoolean(R.bool.controls_overlay_map)
        val filterBar: View? = findViewById(R.id.filterBar) // portrait only
        var statusBarTop = 0
        val peekBase = BottomSheetBehavior.from(sheet).peekHeight
        // No padding on the root: CoordinatorLayout would shift the sheet by it. Insets go to the overlay and the sheet.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { _, insets ->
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
                findViewById<View>(R.id.mapControls).updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    topMargin = bars.top + margin
                    marginEnd = bars.right + margin
                }
            }
            BottomSheetBehavior.from(sheet).peekHeight = peekBase
            mapView.bottomInsetPx = peekBase.toFloat() // collapsed sheet covers the map bottom: fit above it
            insets
        }
        mapView.onSeatTap = { id ->
            when (viewModel.toggle(id)) {
                Rejection.BOOKED -> Toast.makeText(this, R.string.seat_booked, Toast.LENGTH_SHORT).show()
                Rejection.LOCKED -> Toast.makeText(this, R.string.seat_locked, Toast.LENGTH_SHORT).show()
                Rejection.LIMIT_REACHED -> {
                    val limit = viewModel.uiState.value.purchaseLimit
                    Toast.makeText(this, resources.getQuantityString(R.plurals.seat_limit_reached, limit, limit), Toast.LENGTH_SHORT).show()
                }
                Rejection.UNKNOWN_SEAT, null -> Unit
            }
        }
        findViewById<View>(R.id.resetView).setOnClickListener { mapView.resetViewport() }
        findViewById<View>(R.id.zoomIn).setOnClickListener { mapView.zoomBy(ZOOM_STEP) }
        findViewById<View>(R.id.zoomOut).setOnClickListener { mapView.zoomBy(1f / ZOOM_STEP) }
        val vnd = NumberFormat.getIntegerInstance(Locale.US)
        val formatVnd = { amount: Int -> vnd.format(amount) }
        val summary = findViewById<TextView>(R.id.sheetSummary)
        val sheetEmpty = findViewById<View>(R.id.sheetEmpty)
        val holdSeats = findViewById<View>(R.id.holdSeats)
        holdSeats.setOnClickListener { Toast.makeText(this, R.string.hold_not_available, Toast.LENGTH_SHORT).show() }
        val selectionChip = findViewById<TextView>(R.id.selectionChip)
        val priceRow = findViewById<View>(R.id.priceRow)
        val priceLabel = findViewById<TextView>(R.id.priceLabel)
        val priceSlider = findViewById<RangeSlider>(R.id.priceSlider)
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
                BottomSheetBehavior.from(sheet).state = BottomSheetBehavior.STATE_COLLAPSED
                mapView.locate(id)
            },
            formatVnd = formatVnd,
        )
        findViewById<RecyclerView>(R.id.selectedList).adapter = adapter
        // Expanded sheet is at most 60% of the available height.
        findViewById<View>(R.id.main).addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
            BottomSheetBehavior.from(sheet).maxHeight = ((bottom - top - if (overlaysMap) statusBarTop else 0) * SHEET_MAX_FRACTION).toInt()
        }
        if (overlaysMap && filterBar != null) {
            // Only the filter bar is the top inset. The legend card floats over the map's top-start corner (empty in the
            // default layout) and is collapsible, so expanding/collapsing it never re-fits the map.
            filterBar.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, _ -> mapView.topInsetPx = (topOverlay.top + bottom).toFloat() }
        }
        legend = LegendBinder(
            root = findViewById(R.id.legend),
            expanded = savedInstanceState?.getBoolean(KEY_LEGEND_EXPANDED) ?: resources.getBoolean(R.bool.legend_expanded_default),
            onToggleType = viewModel::toggleType,
            onToggleStatus = viewModel::toggleStatus,
        )
        val clear = findViewById<View>(R.id.clearFilter)
        val emptyState = findViewById<View>(R.id.emptyState)
        clear.setOnClickListener { viewModel.clearFilter() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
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

    /** The featured event of the bundled catalog (assets/data.json). A broken catalog is a build error: let it crash. */
    private fun loadFeaturedEvent(): EventData {
        val json = assets.open(CATALOG_ASSET).bufferedReader().use { it.readText() }
        return EventData.featured(CatalogParser.parse(json))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LEGEND_EXPANDED, legend.expanded)
    }

    private companion object {
        const val SHEET_MAX_FRACTION = 0.6f
        const val ZOOM_STEP = 1.5f
        const val CONTROLS_MARGIN_DP = 8f
        const val KEY_LEGEND_EXPANDED = "legend_expanded"
        const val CATALOG_ASSET = "data.json"
    }
}
