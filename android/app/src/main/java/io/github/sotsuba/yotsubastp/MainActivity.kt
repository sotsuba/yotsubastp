package io.github.sotsuba.yotsubastp

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commit
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.data.LastEventStore
import io.github.sotsuba.yotsubastp.nav.NavOp
import io.github.sotsuba.yotsubastp.nav.NavRules
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.MapInfo
import io.github.sotsuba.yotsubastp.ui.Navigation
import io.github.sotsuba.yotsubastp.ui.RouteScreen
import io.github.sotsuba.yotsubastp.ui.checkout.CheckoutFragment
import io.github.sotsuba.yotsubastp.ui.detail.EventDetailFragment
import io.github.sotsuba.yotsubastp.ui.events.EventsFragment
import io.github.sotsuba.yotsubastp.ui.events.TicketsFragment
import io.github.sotsuba.yotsubastp.ui.pass.PassFragment
import io.github.sotsuba.yotsubastp.ui.map.SeatMapFragment
import io.github.sotsuba.yotsubastp.ui.queue.WaitingRoomFragment

/**
 * Single activity. The seat map is the root fragment (never on the back stack); other screens are pushed on top with
 * the FragmentManager back stack, so system and predictive back pop them. Decisions come from [NavRules].
 */
class MainActivity : AppCompatActivity(), Navigation {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark-only app: light system-bar icons regardless of the system light/dark setting.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(getColor(R.color.system_bar_scrim)),
        )
        setContentView(R.layout.activity_main)
        if (savedInstanceState == null) {
            val catalog = CatalogRepository.get(this)
            val start = NavRules.start(LastEventStore(this).eventId, catalog.events.map { it.id }, catalog.featuredEventId)
            supportFragmentManager.commit {
                setReorderingAllowed(true)
                replace(R.id.navHost, SeatMapFragment.newInstance(start.eventId), TAG_MAP)
            }
        }
    }

    override fun navigate(route: Route) {
        val fm = supportFragmentManager
        if (fm.isStateSaved) return // a click racing onSaveInstanceState: drop it rather than lose the transaction
        apply(NavRules.open(currentRoute(), route))
    }

    override fun showPurchase(eventId: String, bookingId: String) {
        if (supportFragmentManager.isStateSaved) return
        apply(NavRules.afterPurchase(eventId, bookingId))
    }

    private fun apply(op: NavOp) {
        when (op) {
            is NavOp.Push -> push(op.route)
            is NavOp.ResetTo -> resetTo(op.map)
            is NavOp.ResetAndPush -> {
                resetTo(op.map) // pops and commits run in order, so the pushed screen lands on top of the map
                push(op.top)
            }
            NavOp.None -> Unit
        }
    }

    private fun push(route: Route) = supportFragmentManager.commit {
        setReorderingAllowed(true)
        replace(R.id.navHost, screenFor(route))
        addToBackStack(route.encode())
    }

    private fun resetTo(mapRoute: Route.SeatMap) {
        val fm = supportFragmentManager
        fm.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        val map = fm.findFragmentByTag(TAG_MAP) as? SeatMapFragment
        if (map?.eventId != mapRoute.eventId) {
            fm.commit {
                setReorderingAllowed(true)
                replace(R.id.navHost, SeatMapFragment.newInstance(mapRoute.eventId), TAG_MAP)
            }
        }
    }

    override fun currentMap(): MapInfo? =
        (supportFragmentManager.findFragmentByTag(TAG_MAP) as? SeatMapFragment)?.let { MapInfo(it.eventId, it.selectedCount) }

    private fun screenFor(route: Route): Fragment = when (route) {
        Route.Events -> EventsFragment()
        Route.Tickets -> TicketsFragment()
        is Route.Pass -> PassFragment.newInstance(route)
        is Route.EventDetail -> EventDetailFragment.newInstance(route.eventId)
        is Route.WaitingRoom -> WaitingRoomFragment.newInstance(route.eventId)
        is Route.Checkout -> CheckoutFragment.newInstance(route)
        is Route.SeatMap -> error("The map is never pushed: NavRules.open resets to it")
    }

    private fun currentRoute(): Route? = when (val top: Fragment? = supportFragmentManager.findFragmentById(R.id.navHost)) {
        is SeatMapFragment -> Route.SeatMap(top.eventId)
        is RouteScreen -> top.route
        else -> null
    }

    private companion object {
        const val TAG_MAP = "map"
    }
}
