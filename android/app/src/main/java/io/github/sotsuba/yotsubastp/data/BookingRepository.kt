package io.github.sotsuba.yotsubastp.data

import android.content.Context
import android.content.SharedPreferences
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
            val store = store(context)
            val catalog = CatalogRepository.get(context)
            val seed = if (store.seedRemoved) null else DemoBooking.seed(catalog) { EventData.of(catalog, it.id).offers }
            MutableStateFlow(listOfNotNull(seed) + store.stored())
        }.also { state = it }
    }

    fun bookings(context: Context): List<Booking> = flow(context).value

    /** Stores [booking] unless one with the same id is already there (paying is idempotent, [Bookings.withBooking]). */
    @Synchronized
    fun add(context: Context, booking: Booking) {
        val flow = flow(context) as MutableStateFlow
        store(context).add(booking)
        flow.value = Bookings.withBooking(flow.value, booking)
    }

    /** Demo reset (T2.27.4): no bookings at all, the demo ticket included, also after a restart. */
    @Synchronized
    fun clear(context: Context) {
        val flow = flow(context) as MutableStateFlow
        store(context).clear()
        flow.value = emptyList()
    }

    private fun store(context: Context) =
        BookingStore(context.applicationContext.getSharedPreferences(BookingStore.FILE, Context.MODE_PRIVATE))
}

/** Paid bookings on the device, and whether the demo ticket was removed by a reset. */
class BookingStore(private val prefs: SharedPreferences) {
    val seedRemoved: Boolean get() = prefs.getBoolean(KEY_SEED_REMOVED, false)

    fun stored(): List<Booking> = BookingCodec.decode(prefs.getString(KEY, null))

    fun add(booking: Booking) = prefs.edit(commit = true) { putString(KEY, BookingCodec.encode(Bookings.withBooking(stored(), booking))) }

    fun clear() = prefs.edit(commit = true) {
        remove(KEY)
        putBoolean(KEY_SEED_REMOVED, true)
    }

    companion object {
        const val FILE = "bookings"
        private const val KEY = "bookings"
        private const val KEY_SEED_REMOVED = "seed_removed"
    }
}
