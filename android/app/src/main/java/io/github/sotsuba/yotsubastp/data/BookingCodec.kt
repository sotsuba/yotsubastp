package io.github.sotsuba.yotsubastp.data

import io.github.sotsuba.yotsubastp.booking.Booking
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Bookings as JSON for local storage (org.json, ADR 024). A malformed entry is skipped, never a crash. */
object BookingCodec {
    fun encode(bookings: List<Booking>): String = JSONArray().apply {
        bookings.forEach { b ->
            put(
                JSONObject()
                    .put(ID, b.id)
                    .put(EVENT, b.eventId)
                    .put(HOLDER, b.holderName)
                    .put(SEATS, JSONArray(b.seatIds)),
            )
        }
    }.toString()

    fun decode(text: String?): List<Booking> {
        if (text.isNullOrBlank()) return emptyList()
        val array = try {
            JSONArray(text)
        } catch (_: JSONException) {
            return emptyList()
        }
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val seats = o.optJSONArray(SEATS) ?: return@mapNotNull null
            val seatIds = (0 until seats.length()).mapNotNull { seats.optString(it).takeIf(String::isNotEmpty) }
            val id = o.optString(ID)
            val event = o.optString(EVENT)
            if (id.isEmpty() || event.isEmpty() || seatIds.isEmpty()) null else Booking(id, event, o.optString(HOLDER), seatIds)
        }
    }

    private const val ID = "id"
    private const val EVENT = "eventId"
    private const val HOLDER = "holderName"
    private const val SEATS = "seatIds"
}
