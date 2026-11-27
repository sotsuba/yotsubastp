package io.github.sotsuba.yotsubastp.data

import android.content.Context
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.DemoBooking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The user's bookings, observable so the map shows bought seats as booked. Until checkout stores real ones (M2.18
 * group 3) this is only the prototype's demo ticket, derived deterministically from the catalog.
 */
object BookingRepository {
    @Volatile
    private var state: MutableStateFlow<List<Booking>>? = null

    fun flow(context: Context): StateFlow<List<Booking>> = state ?: synchronized(this) {
        state ?: run {
            val catalog = CatalogRepository.get(context)
            MutableStateFlow(listOfNotNull(DemoBooking.seed(catalog) { EventData.of(catalog, it.id).offers }))
        }.also { state = it }
    }

    fun bookings(context: Context): List<Booking> = flow(context).value
}
