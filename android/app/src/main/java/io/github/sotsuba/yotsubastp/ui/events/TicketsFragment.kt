package io.github.sotsuba.yotsubastp.ui.events

import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.RouteScreen
import io.github.sotsuba.yotsubastp.ui.formatVnd
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation

/** My tickets: every booking as a mini pass (soonest first), or an empty state. The full pass + QR comes in M2.19. */
class TicketsFragment : Fragment(R.layout.fragment_tickets), RouteScreen {
    override val route: Route = Route.Tickets

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val list = view.findViewById<RecyclerView>(R.id.ticketList)
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, bars.bottom)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
        view.findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
        val passes = HubData.load(requireContext()).passes
        val rows = passes.ifEmpty { listOf(HubRow.Empty(R.string.tickets_empty_title, R.string.tickets_empty_body)) }
        val adapter = HubAdapter(locale(), { formatVnd(it) }, onEvent = {}, onPass = { navigation().navigate(Route.Pass(it.id)) })
        val columns = resources.getInteger(R.integer.event_columns)
        list.layoutManager = GridLayoutManager(requireContext(), columns).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (rows[position] is HubRow.Empty) columns else 1
            }
        }
        list.adapter = adapter
        adapter.submitList(rows)
    }
}
