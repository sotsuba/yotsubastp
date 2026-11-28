package io.github.sotsuba.yotsubastp.ui.events

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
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
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.nav.NavRules
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.MascotMotion
import io.github.sotsuba.yotsubastp.ui.formatVnd
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation
import kotlinx.coroutines.launch

/** Start screen and root (prototype home): search, categories, upcoming pass, event cards; picking one opens its detail. */
class EventsFragment : Fragment(R.layout.fragment_events) {
    private val viewModel: EventsViewModel by viewModels {
        viewModelFactory { initializer { EventsViewModel(createSavedStateHandle(), HubData.load(requireContext())) } }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val list = view.findViewById<RecyclerView>(R.id.eventList)
        // The ViewModel outlives this view while other screens are on top: re-read bookings when coming back.
        if (savedInstanceState == null) viewModel.refresh(HubData.load(requireContext()))
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, bars.bottom + LIST_BOTTOM_PX)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
        view.findViewById<View>(R.id.eventsTickets).setOnClickListener { navigation().navigate(Route.Tickets) }
        view.findViewById<View>(R.id.eventsAccount).setOnClickListener { navigation().navigate(Route.Account) }
        view.findViewById<ImageView>(R.id.eventsMascot)?.let(MascotMotion::attach) // portrait only

        val search = view.findViewById<EditText>(R.id.eventSearch)
        val clear = view.findViewById<View>(R.id.eventSearchClear)
        search.setText(viewModel.state.value.query)
        search.doAfterTextChanged { viewModel.setQuery(it?.toString().orEmpty()) }
        clear.setOnClickListener { search.setText("") }

        bindCategories(view.findViewById(R.id.categoryChips))

        val adapter = HubAdapter(locale(), { formatVnd(it) }, onEvent = ::pick, onPass = { navigation().navigate(Route.Pass(it.id)) })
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
            chip.text = CategoryNames.of(requireContext(), category)
            chip.isChecked = category.id == selected
            chip.setOnCheckedChangeListener { _, checked -> if (checked) viewModel.setCategory(category.id) }
            group.addView(chip)
        }
    }

    /** A card opens the event's detail; its "Choose seats" button goes on to the map (NavRules.pick). */
    private fun pick(event: Event) = navigation().navigate(Route.EventDetail(event.id))

    private companion object {
        const val LIST_BOTTOM_PX = 24
    }
}
