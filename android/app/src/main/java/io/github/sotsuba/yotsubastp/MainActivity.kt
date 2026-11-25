package io.github.sotsuba.yotsubastp

import android.os.Bundle
import android.view.View
import android.widget.EditText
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
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import io.github.sotsuba.yotsubastp.model.Zone
import io.github.sotsuba.yotsubastp.model.ZoneId
import io.github.sotsuba.yotsubastp.selection.Rejection
import io.github.sotsuba.yotsubastp.ui.StadiumViewModel
import io.github.sotsuba.yotsubastp.ui.map.StadiumMapView
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val viewModel: StadiumViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        val mapView = findViewById<StadiumMapView>(R.id.stadiumMap)
        mapView.onSeatTap = { id ->
            when (viewModel.toggle(id)) {
                Rejection.BOOKED -> Toast.makeText(this, R.string.seat_booked, Toast.LENGTH_SHORT).show()
                Rejection.LOCKED -> Toast.makeText(this, R.string.seat_locked, Toast.LENGTH_SHORT).show()
                Rejection.UNKNOWN_SEAT, null -> Unit
            }
        }
        findViewById<View>(R.id.resetView).setOnClickListener { mapView.resetViewport() }
        val zoneChips = findViewById<ChipGroup>(R.id.zoneChips)
        val chipIds = buildZoneChips(zoneChips, viewModel.uiState.value.layout.zones)
        // Filter bar (chips + search) overlays the map top: fit and pan limits use the area below it.
        val searchRow = findViewById<View>(R.id.searchRow)
        searchRow.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, _ -> mapView.topInsetPx = bottom.toFloat() }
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
}