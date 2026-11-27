package io.github.sotsuba.yotsubastp.ui

import androidx.core.os.ConfigurationCompat
import androidx.fragment.app.Fragment
import io.github.sotsuba.yotsubastp.format.VndFormat
import io.github.sotsuba.yotsubastp.nav.Route
import java.util.Locale

/** Implemented by the host activity; screens ask it to open a route and never touch the FragmentManager. */
interface Navigation {
    fun navigate(route: Route)

    /** Booking [bookingId] for [eventId] was paid: back stack cleared to that event's map, its pass shown over it. */
    fun showPurchase(eventId: String, bookingId: String)

    /** The seat map under the current screen (event + how many seats are selected), or null before it exists. */
    fun currentMap(): MapInfo?
}

data class MapInfo(val eventId: String, val selectedCount: Int)

/** A screen fragment that knows its own route (the navigator compares it to avoid stacking a screen twice). */
interface RouteScreen {
    val route: Route
}

fun Fragment.navigation(): Navigation = requireActivity() as Navigation

/** The UI locale (device language; strings come from values/ or values-vi/). */
fun Fragment.locale(): Locale = ConfigurationCompat.getLocales(resources.configuration)[0] ?: Locale.getDefault()

fun Fragment.formatVnd(amountVnd: Int): String = VndFormat.format(amountVnd, locale())
