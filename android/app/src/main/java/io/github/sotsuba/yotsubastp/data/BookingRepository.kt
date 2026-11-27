package io.github.sotsuba.yotsubastp.data

import android.content.Context
import androidx.core.content.edit
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.Bookings
import io.github.sotsuba.yotsubastp.booking.DemoBooking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The user's bookings, observable so the map shows bought seats as booked: the prototype's demo ticket (derived
 * deterministically from the catalog) plus the bookings paid in checkout, kept on the device so they survive restarts.
 */
object BookingRepository {
    @Volatile
    private var state: MutableStateFlow<List<Booking>>? = null

    fun flow(context: Context): StateFlow<List<Booking>> = state ?: synchronized(this) {
        state ?: run {
            val catalog = CatalogRepository.get(context)
            val seed = DemoBooking.seed(catalog) { EventData.of(catalog, it.id).offers }
            MutableStateFlow(listOfNotNull(seed) + stored(context))
        }.also { state = it }
    }

    fun bookings(context: Context): List<Booking> = flow(context).value

    /** Stores [booking] unless one with the same id is already there (paying is idempotent, [Bookings.withBooking]). */
    @Synchronized
    fun add(context: Context, booking: Booking) {
        val flow = flow(context) as MutableStateFlow
        val stored = Bookings.withBooking(stored(context), booking)
        prefs(context).edit(commit = true) { putString(KEY, BookingCodec.encode(stored)) }
        flow.value = Bookings.withBooking(flow.value, booking)
    }

    private fun stored(context: Context): List<Booking> = BookingCodec.decode(prefs(context).getString(KEY, null))

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private const val FILE = "bookings"
    private const val KEY = "bookings"
}
