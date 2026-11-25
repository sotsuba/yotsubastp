package io.github.sotsuba.yotsubastp.ui.events

import android.os.Bundle
import android.view.View
import android.widget.EditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.isInvisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.nav.NavRules
import io.github.sotsuba.yotsubastp.nav.Pick
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.RouteScreen
import io.github.sotsuba.yotsubastp.ui.formatVnd
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation
import kotlinx.coroutines.launch

/** Event picker (prototype home), opened from the map's top bar: search, categories, upcoming pass, event cards. */
class EventsFragment : Fragment(R.layout.fragment_events), RouteScreen {
    override val route: Route = Route.Events

    private val viewModel: EventsViewModel by viewModels {
        viewModelFactory { initializer { EventsViewModel(createSavedStateHandle(), HubData.load(requireContext())) } }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val list = view.findViewById<RecyclerView>(R.id.eventList)
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, bars.bottom + LIST_BOTTOM_PX)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
        view.findViewById<View>(R.id.eventsBack).setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }

        val search = view.findViewById<EditText>(R.id.eventSearch)
        val clear = view.findViewById<View>(R.id.eventSearchClear)
        search.setText(viewModel.state.value.query)
        search.doAfterTextChanged { viewModel.setQuery(it?.toString().orEmpty()) }
        clear.setOnClickListener { search.setText("") }

        bindCategories(view.findViewById(R.id.categoryChips))

        val adapter = HubAdapter(locale(), { formatVnd(it) }, onEvent = ::pick, onPass = { navigation().navigate(Route.Tickets) })
        val columns = resources.getInteger(R.integer.event_columns)
        list.layoutManager = GridLayoutManager(requireContext(), columns).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (adapter.isFullWidth(position)) columns else 1
            }
        }
        list.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { state ->
                    clear.isInvisible = state.query.isEmpty()
                    adapter.submitList(state.rows)
                }
            }
        }
    }

    private fun bindCategories(group: ChipGroup) {
        val categories = CatalogRepository.get(requireContext()).categories
        val selected = viewModel.state.value.categoryId
        categories.forEach { category ->
            val chip = layoutInflater.inflate(R.layout.item_category_chip, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = CATEGORY_NAMES[category.id]?.let(::getString) ?: category.label
            chip.isChecked = category.id == selected
            chip.setOnCheckedChangeListener { _, checked -> if (checked) viewModel.setCategory(category.id) }
            group.addView(chip)
        }
    }

    /** NavRules.pick: same event → its map; another event with seats selected → confirm; hot → waiting room. */
    private fun pick(event: Event) {
        val map = navigation().currentMap()
        when (val pick = NavRules.pick(event.id, event.hot, map?.eventId, map?.selectedCount ?: 0)) {
            is Pick.Go -> navigation().navigate(pick.route)
            is Pick.Confirm -> {
                val count = map?.selectedCount ?: 0
                val current = map?.eventId?.let { CatalogRepository.get(requireContext()).event(it).title }.orEmpty()
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.switch_event_title)
                    .setMessage(resources.getQuantityString(R.plurals.switch_event_body, count, count, current))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.switch_event_ok) { _, _ -> navigation().navigate(pick.route) }
                    .show()
            }
        }
    }

    private companion object {
        const val LIST_BOTTOM_PX = 24
        val CATEGORY_NAMES = mapOf(
            "all" to R.string.category_all,
            "music" to R.string.category_music,
            "sports" to R.string.category_sports,
            "theatre" to R.string.category_theatre,
            "esports" to R.string.category_esports,
        )
    }
}
