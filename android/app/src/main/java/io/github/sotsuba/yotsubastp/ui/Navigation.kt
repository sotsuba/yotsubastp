package io.github.sotsuba.yotsubastp.ui

import androidx.core.os.ConfigurationCompat
import androidx.fragment.app.Fragment
import io.github.sotsuba.yotsubastp.format.VndFormat
import io.github.sotsuba.yotsubastp.nav.Route
import java.util.Locale

/** Implemented by the host activity; screens ask it to open a route and never touch the FragmentManager. */
interface Navigation {
    fun navigate(route: Route)

    /** Booking [bookingId] was paid: back stack cleared to Events, its pass shown over it. */
    fun showPurchase(bookingId: String)
}

fun Fragment.navigation(): Navigation = requireActivity() as Navigation

/** The UI locale (device language; strings come from values/ or values-vi/). */
fun Fragment.locale(): Locale = ConfigurationCompat.getLocales(resources.configuration)[0] ?: Locale.getDefault()

fun Fragment.formatVnd(amountVnd: Int): String = VndFormat.format(amountVnd, locale())
