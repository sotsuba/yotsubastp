package io.github.sotsuba.yotsubastp.data

import android.content.Context
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.DemoBooking

/**
 * The user's bookings. Until checkout stores real ones (M2.18) this is only the prototype's demo ticket, derived
 * deterministically from the catalog, so the Events "upcoming ticket" pass and My tickets have something to show.
 */
object BookingRepository {
    @Volatile
    private var cached: List<Booking>? = null

    fun bookings(context: Context): List<Booking> = cached ?: synchronized(this) {
        cached ?: run {
            val catalog = CatalogRepository.get(context)
            listOfNotNull(DemoBooking.seed(catalog) { EventData.of(catalog, it.id).offers })
        }.also { cached = it }
    }
}
