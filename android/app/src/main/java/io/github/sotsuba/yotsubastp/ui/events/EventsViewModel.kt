package io.github.sotsuba.yotsubastp.ui.events

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.events.EventSearch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class EventsState(val query: String, val categoryId: String, val rows: List<HubRow>)

/** Events screen: search text and category (kept in SavedStateHandle) → upcoming passes + matching event cards. */
class EventsViewModel(private val saved: SavedStateHandle, private var data: HubData) : ViewModel() {
    private val _state = MutableStateFlow(build(saved[KEY_QUERY] ?: "", saved[KEY_CATEGORY] ?: EventSearch.ALL))
    val state: StateFlow<EventsState> = _state

    fun setQuery(query: String) {
        if (query == _state.value.query) return
        saved[KEY_QUERY] = query
        _state.value = build(query, _state.value.categoryId)
    }

    /** New bookings or a demo reset since [data] was read: rebuild the rows with the same search and category. */
    fun refresh(data: HubData) {
        this.data = data
        _state.value = build(_state.value.query, _state.value.categoryId)
    }

    fun setCategory(categoryId: String) {
        if (categoryId == _state.value.categoryId) return
        saved[KEY_CATEGORY] = categoryId
        _state.value = build(_state.value.query, categoryId)
    }

    private fun build(query: String, categoryId: String): EventsState {
        val upcoming = data.passes.filter { it.daysLeft >= 0 }
        val matching = EventSearch.filter(data.events.map { it.event }, query, categoryId).map { it.id }
        val byId = data.events.associateBy { it.event.id }
        val cards = matching.mapNotNull { byId[it] }.map(HubRow::Card)
        val rows = buildList {
            if (upcoming.isNotEmpty()) {
                add(HubRow.Header(R.string.upcoming_ticket))
                addAll(upcoming)
            }
            if (cards.isEmpty()) add(HubRow.Empty(R.string.events_empty)) else addAll(cards)
        }
        return EventsState(query, categoryId, rows)
    }

    private companion object {
        const val KEY_QUERY = "query"
        const val KEY_CATEGORY = "category"
    }
}
