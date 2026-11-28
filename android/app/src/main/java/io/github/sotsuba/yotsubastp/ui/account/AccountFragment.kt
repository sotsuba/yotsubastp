package io.github.sotsuba.yotsubastp.ui.account

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.account.AccountOverview
import io.github.sotsuba.yotsubastp.account.DemoAccountSource
import io.github.sotsuba.yotsubastp.account.EventAllowance
import io.github.sotsuba.yotsubastp.data.BookingRepository
import io.github.sotsuba.yotsubastp.data.PrefsAlertMarks
import io.github.sotsuba.yotsubastp.data.PrefsQueueStore
import io.github.sotsuba.yotsubastp.format.EventDateFormat
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.events.HubData
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation

/** Account (M2.27): the demo account, how many tickets it can still buy for each event on sale, and the demo reset. */
class AccountFragment : Fragment(R.layout.fragment_account) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
        view.findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }

        val account = DemoAccountSource.current()
        view.findViewById<TextView>(R.id.accountName).text = account.displayName
        view.findViewById<TextView>(R.id.accountPhone).text = getString(R.string.account_phone, account.maskedPhone)
        view.findViewById<View>(R.id.accountVerified).isVisible = account.phoneVerified

        bindAllowances(view)
        view.findViewById<View>(R.id.accountReset).setOnClickListener { confirmReset() }
    }

    private fun bindAllowances(view: View) {
        val rows = AccountOverview.onSale(HubData.load(requireContext()).events, BookingRepository.bookings(requireContext()))
        val list = view.findViewById<ViewGroup>(R.id.accountAllowances)
        list.removeAllViews()
        list.isVisible = rows.isNotEmpty()
        view.findViewById<View>(R.id.accountAllowancesEmpty).isVisible = rows.isEmpty()
        rows.forEach { list.addView(row(list, it)) }
    }

    /** "Reset demo data" (T2.27.4): after confirming, bookings, waiting-room places and alert marks are cleared. */
    private fun confirmReset() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.account_reset_title)
            .setMessage(R.string.account_reset_body)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.account_reset_confirm) { _, _ -> reset() }
            .show()
    }

    private fun reset() {
        val context = requireContext()
        BookingRepository.clear(context)
        PrefsQueueStore(context).clear()
        PrefsAlertMarks(context).clear()
        view?.let(::bindAllowances)
        Toast.makeText(context, R.string.account_reset_done, Toast.LENGTH_SHORT).show()
    }

    private fun row(parent: ViewGroup, item: EventAllowance): View {
        val row = layoutInflater.inflate(R.layout.item_account_allowance, parent, false)
        val (limit, owned) = item.allowance
        val left = item.allowance.remaining
        val date = EventDateFormat.format(item.event.date, item.event.time, locale())
        val leftText = if (left == 0) getString(R.string.account_allowance_none)
        else resources.getQuantityString(R.plurals.account_allowance_left, left, left)
        row.findViewById<TextView>(R.id.allowanceEvent).text = item.event.title
        row.findViewById<TextView>(R.id.allowanceLeft).text = getString(R.string.account_allowance_line, date, leftText)
        row.findViewById<TextView>(R.id.allowanceCount).apply {
            text = getString(R.string.account_allowance_count, owned, limit)
            contentDescription = resources.getQuantityString(R.plurals.account_allowance_count_desc, limit, owned, limit)
        }
        row.setOnClickListener { navigation().navigate(Route.EventDetail(item.event.id)) }
        return row
    }
}
