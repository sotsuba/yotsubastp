package io.github.sotsuba.yotsubastp

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import io.github.sotsuba.yotsubastp.model.Zone
import io.github.sotsuba.yotsubastp.model.ZoneId
import io.github.sotsuba.yotsubastp.selection.Rejection
import io.github.sotsuba.yotsubastp.ui.SelectedSeatAdapter
import io.github.sotsuba.yotsubastp.ui.StadiumViewModel
import io.github.sotsuba.yotsubastp.ui.map.StadiumMapView
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private val viewModel: StadiumViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        val mapView = findViewById<StadiumMapView>(R.id.stadiumMap)
        val sheet = findViewById<View>(R.id.selectionSheet)
        val topOverlay = findViewById<View>(R.id.topOverlay)
        // Portrait: filter bar + legend overlay the top of the map. Landscape: they are a side panel next to it.
        val overlaysMap = resources.getBoolean(R.bool.controls_overlay_map)
        val peekBase = BottomSheetBehavior.from(sheet).peekHeight
        // No padding on the root: CoordinatorLayout would shift the sheet by it. Insets go to the overlay and the sheet.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            if (overlaysMap) {
                topOverlay.setPadding(bars.left, bars.top, bars.right, 0)
                sheet.setPadding(bars.left, 0, bars.right, bars.bottom)
            } else {
                topOverlay.setPadding(bars.left, bars.top, 0, bars.bottom)
                sheet.setPadding(0, 0, bars.right, bars.bottom)
                mapView.topInsetPx = bars.top.toFloat() // map starts right of the panel; only the status bar is inset
            }
            BottomSheetBehavior.from(sheet).peekHeight = peekBase
            mapView.bottomInsetPx = peekBase.toFloat() // collapsed sheet covers the map bottom: fit above it
            insets
        }
        mapView.onSeatTap = { id ->
            when (viewModel.toggle(id)) {
                Rejection.BOOKED -> Toast.makeText(this, R.string.seat_booked, Toast.LENGTH_SHORT).show()
                Rejection.LOCKED -> Toast.makeText(this, R.string.seat_locked, Toast.LENGTH_SHORT).show()
                Rejection.UNKNOWN_SEAT, null -> Unit
            }
        }
        findViewById<View>(R.id.resetView).setOnClickListener { mapView.resetViewport() }
        val vnd = NumberFormat.getIntegerInstance(Locale.US)
        val formatVnd = { amount: Int -> vnd.format(amount) }
        val summary = findViewById<TextView>(R.id.sheetSummary)
        val sheetEmpty = findViewById<View>(R.id.sheetEmpty)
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
            BottomSheetBehavior.from(sheet).maxHeight = ((bottom - top - if (overlaysMap) topOverlay.paddingTop else 0) * SHEET_MAX_FRACTION).toInt()
        }
        val zoneChips = findViewById<ChipGroup>(R.id.zoneChips)
        val chipIds = buildZoneChips(zoneChips, viewModel.uiState.value.layout.zones)
        if (overlaysMap) {
            // whole overlay (chips, search, legend row): the fitted map starts below the legend, never under it
            topOverlay.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, _ -> mapView.topInsetPx = bottom.toFloat() }
        }
        val search = findViewById<EditText>(R.id.seatSearch)
        val clear = findViewById<View>(R.id.clearFilter)
        val emptyState = findViewById<View>(R.id.emptyState)
        search.doAfterTextChanged { viewModel.setQuery(it?.toString().orEmpty()) }
        clear.setOnClickListener { viewModel.clearFilter() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    mapView.render(state)
                    chipIds[state.filter.zoneId]?.let { if (zoneChips.checkedChipId != it) zoneChips.check(it) }
                    if (search.text.toString() != state.filter.query) search.setText(state.filter.query) // restore / clear
                    clear.isVisible = !state.filter.isEmpty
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

    /** Adds "All" + one chip per zone, wired to [StadiumViewModel.setZone]; returns zoneId (null = All) -> chip id. */
    private fun buildZoneChips(group: ChipGroup, zones: List<Zone>): Map<ZoneId?, Int> {
        val ids = HashMap<ZoneId?, Int>()
        val entries = listOf<Pair<ZoneId?, String>>(null to getString(R.string.filter_all_zones)) +
            zones.map { it.id to it.name }
        for ((zoneId, name) in entries) {
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = name
                isCheckable = true
                setOnClickListener { viewModel.setZone(zoneId) }
            }
            ids[zoneId] = chip.id
            group.addView(chip)
        }
        return ids
    }

    private companion object {
        const val SHEET_MAX_FRACTION = 0.6f
    }
}
