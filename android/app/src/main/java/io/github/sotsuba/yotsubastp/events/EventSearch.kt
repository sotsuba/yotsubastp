package io.github.sotsuba.yotsubastp.events

import io.github.sotsuba.yotsubastp.model.Event
import java.text.Normalizer
import java.util.Locale

/** Events screen list: category filter + text search over title and subtitle, soonest first. */
object EventSearch {
    /** Category id that matches every event (the catalog's "all" chip). */
    const val ALL = "all"

    private val marks = Regex("\\p{Mn}+")

    fun filter(events: List<Event>, query: String, categoryId: String): List<Event> {
        val q = normalize(query.trim())
        return events
            .filter { categoryId == ALL || it.categoryId == categoryId }
            .filter { q.isEmpty() || normalize("${it.title} ${it.subtitle}").contains(q) }
            .sortedWith(compareBy({ it.date }, { it.time }))
    }

    /** Lowercase without Vietnamese diacritics ("Giao hưởng Đông" → "giao huong dong"), so typing without accents works. */
    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT).replace('đ', 'd'), Normalizer.Form.NFD).replace(marks, "")
}

/** One event card: seats still on sale out of the venue's seats, and whether the user already holds a ticket. */
data class EventSummary(val event: Event, val seatsLeft: Int, val totalSeats: Int, val owned: Boolean) {
    /** Prototype: "Almost sold out" under 150 of ~1,540 seats; scaled for the 250-seat venue. */
    val almostSoldOut: Boolean get() = seatsLeft < totalSeats * ALMOST_SOLD_OUT_SHARE

    companion object {
        const val ALMOST_SOLD_OUT_SHARE = 0.45
    }
}
