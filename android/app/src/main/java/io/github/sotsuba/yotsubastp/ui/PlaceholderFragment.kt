package io.github.sotsuba.yotsubastp.ui

import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.nav.Route

/**
 * Stand-in for the event detail (M2.16) and waiting room (M2.17) screens until their milestones replace it.
 * Shows the route's title and a back arrow; the waiting room also offers "Skip waiting room (demo)" to the event's map.
 */
class PlaceholderFragment : Fragment(R.layout.fragment_placeholder), RouteScreen {
    override val route: Route by lazy { requireNotNull(Route.decode(requireArguments().getString(ARG_ROUTE).orEmpty())) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = when (val r = route) {
            Route.Events -> getString(R.string.events_title)
            Route.Tickets -> getString(R.string.my_tickets)
            is Route.EventDetail -> CatalogRepository.get(requireContext()).event(r.eventId).title
            is Route.WaitingRoom -> getString(R.string.waiting_room_title)
            is Route.SeatMap -> ""
        }
        val skip = view.findViewById<View>(R.id.skipWaitingRoom)
        (route as? Route.WaitingRoom)?.let { r ->
            skip.visibility = View.VISIBLE
            skip.setOnClickListener { navigation().navigate(Route.SeatMap(r.eventId)) }
        }
        toolbar.setNavigationOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
    }

    companion object {
        private const val ARG_ROUTE = "route"

        fun newInstance(route: Route) = PlaceholderFragment().apply { arguments = Bundle().apply { putString(ARG_ROUTE, route.encode()) } }
    }
}
