package io.github.sotsuba.yotsubastp

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commit
import io.github.sotsuba.yotsubastp.nav.NavOp
import io.github.sotsuba.yotsubastp.nav.NavRules
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.Navigation
import io.github.sotsuba.yotsubastp.ui.account.AccountFragment
import io.github.sotsuba.yotsubastp.ui.checkout.CheckoutFragment
import io.github.sotsuba.yotsubastp.ui.detail.EventDetailFragment
import io.github.sotsuba.yotsubastp.ui.events.EventsFragment
import io.github.sotsuba.yotsubastp.ui.events.TicketsFragment
import io.github.sotsuba.yotsubastp.ui.pass.PassFragment
import io.github.sotsuba.yotsubastp.ui.map.SeatMapFragment
import io.github.sotsuba.yotsubastp.ui.queue.WaitingRoomFragment

/**
 * Single activity. Events is the root fragment (never on the back stack); other screens, the seat map included, are
 * pushed on top with the FragmentManager back stack, so system and predictive back pop them. Decisions come from
 * [NavRules].
 */
class MainActivity : AppCompatActivity(), Navigation {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        throw IllegalStateException("planted crash for the T3.6.7 smoke test")
        // Dark-only app: light system-bar icons regardless of the system light/dark setting.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(getColor(R.color.system_bar_scrim)),
        )
        setContentView(R.layout.activity_main)
        if (savedInstanceState == null) {
            supportFragmentManager.commit {
                setReorderingAllowed(true)
                replace(R.id.navHost, EventsFragment())
            }
        }
    }

    override fun navigate(route: Route) {
        if (supportFragmentManager.isStateSaved) return // a click racing onSaveInstanceState: drop it rather than lose the transaction
        apply(NavRules.open(stack(), route))
    }

    override fun showPurchase(bookingId: String) {
        if (supportFragmentManager.isStateSaved) return
        apply(NavRules.afterPurchase(bookingId))
    }

    private fun apply(op: NavOp) {
        val fm = supportFragmentManager
        when (op) {
            is NavOp.Push -> push(op.route)
            is NavOp.PopTo -> fm.popBackStack(op.route.encode(), 0)
            is NavOp.ReplaceTop -> {
                fm.popBackStack() // pops and commits run in order
                push(op.route)
            }
            NavOp.ToRoot -> fm.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
            is NavOp.ResetAndPush -> {
                fm.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE) // pops and commits run in order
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

    /** Routes above Events, bottom first (each back stack entry is named by its route). */
    private fun stack(): List<Route> = supportFragmentManager.let { fm ->
        (0 until fm.backStackEntryCount).mapNotNull { fm.getBackStackEntryAt(it).name?.let(Route::decode) }
    }

    private fun screenFor(route: Route): Fragment = when (route) {
        is Route.SeatMap -> SeatMapFragment.newInstance(route.eventId)
        Route.Tickets -> TicketsFragment()
        Route.Account -> AccountFragment()
        is Route.Pass -> PassFragment.newInstance(route)
        is Route.EventDetail -> EventDetailFragment.newInstance(route.eventId)
        is Route.WaitingRoom -> WaitingRoomFragment.newInstance(route.eventId)
        is Route.Checkout -> CheckoutFragment.newInstance(route)
        Route.Events -> error("Events is the root and never pushed: NavRules.open pops to it")
    }
}
