package io.github.sotsuba.yotsubastp.ui.detail

import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.view.updatePaddingRelative
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.account.Allowance
import io.github.sotsuba.yotsubastp.account.DemoAccountSource
import io.github.sotsuba.yotsubastp.data.BookingRepository
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.data.LiveInventory
import io.github.sotsuba.yotsubastp.events.DetailStatus
import io.github.sotsuba.yotsubastp.events.EventDetailInfo
import io.github.sotsuba.yotsubastp.format.CatalogDates
import io.github.sotsuba.yotsubastp.format.EventDateFormat
import io.github.sotsuba.yotsubastp.model.Catalog
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.nav.NavRules
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.events.CategoryNames
import io.github.sotsuba.yotsubastp.ui.events.EventArtDrawable
import io.github.sotsuba.yotsubastp.ui.formatVnd
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation

/**
 * Event detail (prototype "detail"), opened from an Events card or the seat map's info button: poster, status line,
 * info card, description, fair-sale rules, mini venue map and the demo note. "Choose seats" and the mini map go on to
 * the seats; back returns to where it was opened from. Everything is read once from the catalog and the bookings: nothing here changes while the screen
 * is open, so there is no ViewModel (like My tickets); the scroll position survives rotation through the view state.
 */
class EventDetailFragment : Fragment(R.layout.fragment_event_detail) {
    private val eventId: String by lazy { requireNotNull(requireArguments().getString(ARG_EVENT_ID)) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val catalog = CatalogRepository.get(requireContext())
        val data = EventData.of(catalog, eventId)
        val offers = LiveInventory.snapshot(requireContext(), eventId, data.offers) // seats taken or bought this session
        val info = EventDetailInfo.of(data.event, offers, BookingRepository.bookings(requireContext()))

        bindPoster(view, data.event, catalog)
        bindStatus(view.findViewById(R.id.detailStatus), info.status)
        bindInfoCard(view, data.event, catalog, data.layout, info)
        view.findViewById<TextView>(R.id.detailDescription).text = data.event.description
        bindRules(view, Allowance.of(eventId, data.event.purchaseLimit, BookingRepository.bookings(requireContext())))
        view.findViewById<ImageView>(R.id.miniMapImage).setImageDrawable(
            VenueThumbDrawable(data.layout, color(R.color.venue_thumb_section), color(R.color.venue_thumb_stage)),
        )
        view.findViewById<View>(R.id.miniMap).setOnClickListener { chooseSeats(data.event) }
        view.findViewById<View>(R.id.ctaPrice).isInvisible = info.priceRange == null
        view.findViewById<TextView>(R.id.ctaPriceValue).text = info.priceRange?.let { formatVnd(it.first) }
        view.findViewById<View>(R.id.ctaChooseSeats).setOnClickListener { chooseSeats(data.event) }
        view.findViewById<View>(R.id.detailBack).setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        bindInsets(view)
    }

    /**
     * Opened from Events: hot events go to the waiting room, others to their map (NavRules.pick). Opened from the map's
     * info button: the map is under this screen, so both routes just pop back to it (NavRules.open).
     */
    private fun chooseSeats(event: Event) = navigation().navigate(NavRules.pick(event.id, event.hot))

    private fun bindPoster(view: View, event: Event, catalog: Catalog) {
        view.findViewById<ImageView>(R.id.heroArt).setImageDrawable(EventArtDrawable.of(event))
        val category = catalog.categories.firstOrNull { it.id == event.categoryId }
        view.findViewById<TextView>(R.id.heroCategory).apply {
            isVisible = category != null
            text = category?.let { CategoryNames.of(requireContext(), it) }
        }
        view.findViewById<View>(R.id.heroHot).isVisible = event.hot
        val (day, month) = CatalogDates.dayAndMonth(event.date, locale()) ?: ("" to "")
        view.findViewById<TextView>(R.id.heroDay).text = day
        view.findViewById<TextView>(R.id.heroMonth).text = month
        view.findViewById<TextView>(R.id.heroTime).text = event.time
        view.findViewById<TextView>(R.id.heroTitle).apply {
            text = event.title
            ViewCompat.setAccessibilityHeading(this, true)
        }
        view.findViewById<TextView>(R.id.heroSubtitle).apply {
            text = event.subtitle
            isVisible = event.subtitle.isNotEmpty()
        }
    }

    private class StatusLook(val text: String, val icon: Int, val background: Int, val content: Int)

    private fun bindStatus(line: TextView, status: DetailStatus) {
        val look = when (status) {
            is DetailStatus.Owned -> StatusLook(
                resources.getQuantityString(R.plurals.detail_status_owned, status.tickets, status.tickets),
                R.drawable.ic_check_circle, R.color.md_primary_container, R.color.md_on_primary_container,
            )
            DetailStatus.SoldOut -> StatusLook(
                getString(R.string.detail_status_sold_out), R.drawable.ic_block, R.color.md_surface_container_high, R.color.md_on_surface_variant,
            )
            DetailStatus.WaitingRoom -> StatusLook(
                getString(R.string.detail_status_waiting_room), R.drawable.ic_shuffle, R.color.md_tertiary_container, R.color.md_on_tertiary_container,
            )
            DetailStatus.OnSale -> StatusLook(
                getString(R.string.detail_status_on_sale), R.drawable.ic_event_seat, R.color.md_secondary_container, R.color.md_on_secondary_container,
            )
        }
        line.text = look.text
        line.setTextColor(color(look.content))
        line.setCompoundDrawablesRelativeWithIntrinsicBounds(look.icon, 0, 0, 0)
        TextViewCompat.setCompoundDrawableTintList(line, ColorStateList.valueOf(color(look.content)))
        ViewCompat.setBackgroundTintList(line, ColorStateList.valueOf(color(look.background)))
    }

    private fun bindInfoCard(view: View, event: Event, catalog: Catalog, layout: StadiumLayout, info: EventDetailInfo) {
        val res = resources
        bindRow(
            view.findViewById(R.id.infoDate), R.drawable.ic_event,
            EventDateFormat.format(event.date, event.time, locale()),
            CatalogDates.timeBefore(event.time, catalog.doorsOpenMinutes)?.let { getString(R.string.detail_doors_open, it) },
        )
        bindRow(
            view.findViewById(R.id.infoPlace), R.drawable.ic_place,
            getString(R.string.event_place, event.venueName, event.city),
            getString(
                R.string.detail_venue_facts,
                res.getQuantityString(R.plurals.detail_sections, layout.sections.size, layout.sections.size),
                res.getQuantityString(R.plurals.detail_seats_total, layout.seats.size, layout.seats.size),
            ),
        )
        val range = info.priceRange
        bindRow(
            view.findViewById(R.id.infoPrice), R.drawable.ic_tickets,
            when {
                range == null -> getString(R.string.detail_sold_out)
                range.first == range.last -> formatVnd(range.first)
                else -> getString(R.string.detail_price_range, formatVnd(range.first), formatVnd(range.last))
            },
            res.getQuantityString(R.plurals.detail_seats_left, info.seatsLeft, info.seatsLeft),
        )
    }

    private fun bindRow(row: View, icon: Int, title: String, body: String?) {
        row.findViewById<ImageView>(R.id.infoIcon).setImageResource(icon)
        row.findViewById<TextView>(R.id.infoTitle).text = title
        row.findViewById<TextView>(R.id.infoBody).apply {
            text = body
            isVisible = body != null
        }
    }

    /** The limit rule adds this account's count for the event and opens the Account screen (M2.27). */
    private fun bindRules(view: View, allowance: Allowance) {
        val limit = allowance.limit
        val account = DemoAccountSource.current()
        val yours = getString(R.string.detail_rule_limit_yours, account.maskedPhone, allowance.owned, limit)
        val ruleLimit = view.findViewById<View>(R.id.ruleLimit)
        bindRule(
            ruleLimit, R.drawable.ic_person, resources.getQuantityString(R.plurals.detail_rule_limit_title, limit, limit),
            getString(R.string.detail_rule_limit_body) + "\n" + yours,
        )
        ruleLimit.findViewById<View>(R.id.ruleOpen).isVisible = true
        ruleLimit.setBackgroundResource(selectableBackground())
        ruleLimit.setOnClickListener { navigation().navigate(Route.Account) }
        bindRule(view.findViewById(R.id.ruleDraw), R.drawable.ic_shuffle, getString(R.string.detail_rule_draw_title), getString(R.string.detail_rule_draw_body))
        bindRule(view.findViewById(R.id.ruleOwn), R.drawable.ic_tickets, getString(R.string.detail_rule_own_title), getString(R.string.detail_rule_own_body))
    }

    private fun bindRule(rule: View, icon: Int, title: String, body: String) {
        rule.findViewById<ImageView>(R.id.ruleIcon).setImageResource(icon)
        rule.findViewById<TextView>(R.id.ruleTitle).text = title
        rule.findViewById<TextView>(R.id.ruleBody).text = body
    }

    private fun selectableBackground(): Int = TypedValue().also {
        requireContext().theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
    }.resourceId

    /**
     * Edge-to-edge. The poster runs under the status bar; back sits below it; the action bar clears the navigation bar.
     * Portrait: side insets pad the screen; the body scrolls under a status bar backdrop that fades in as the poster
     * scrolls away. Landscape: the poster pane also runs under the start-side inset (camera cutout or navigation bar),
     * with its text and back moved clear of it and of the bottom bar; the body pane starts below the status bar.
     */
    private fun bindInsets(view: View) {
        val back = view.findViewById<View>(R.id.detailBack)
        val backTop = (back.layoutParams as ViewGroup.MarginLayoutParams).topMargin
        val backStart = (back.layoutParams as ViewGroup.MarginLayoutParams).marginStart
        val posterText = view.findViewById<View>(R.id.heroText)
        val posterTextStart = posterText.paddingStart
        val posterTextBottom = posterText.paddingBottom
        val cta = view.findViewById<View>(R.id.detailCta)
        val ctaBottom = cta.paddingBottom
        val side: View? = view.findViewById(R.id.detailSide) // landscape only
        val scrim: View? = view.findViewById(R.id.statusScrim) // portrait only
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val rtl = v.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val start = if (rtl) bars.right else bars.left
            val end = if (rtl) bars.left else bars.right
            if (side == null) {
                v.updatePadding(left = bars.left, right = bars.right)
            } else {
                posterText.updatePaddingRelative(start = posterTextStart + start, bottom = posterTextBottom + bars.bottom)
                side.updatePaddingRelative(top = bars.top, end = end)
            }
            back.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = backTop + bars.top
                marginStart = backStart + if (side == null) 0 else start
            }
            scrim?.updateLayoutParams { height = bars.top }
            cta.updatePadding(bottom = ctaBottom + bars.bottom)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
        if (scrim != null) {
            val poster = view.findViewById<View>(R.id.detailHero)
            view.findViewById<NestedScrollView>(R.id.detailScroll).setOnScrollChangeListener(
                NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, _ ->
                    scrim.alpha = (scrollY.toFloat() / (poster.height - scrim.height).coerceAtLeast(1)).coerceIn(0f, 1f)
                },
            )
        }
    }

    private fun color(res: Int) = ContextCompat.getColor(requireContext(), res)

    companion object {
        private const val ARG_EVENT_ID = "event_id"

        fun newInstance(eventId: String) = EventDetailFragment().apply { arguments = bundleOf(ARG_EVENT_ID to eventId) }
    }
}
