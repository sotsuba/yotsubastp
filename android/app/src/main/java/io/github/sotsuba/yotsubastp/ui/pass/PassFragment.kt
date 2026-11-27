package io.github.sotsuba.yotsubastp.ui.pass

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.CalendarContract
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.progressindicator.CircularProgressIndicator
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.booking.Booking
import io.github.sotsuba.yotsubastp.booking.CalendarEntry
import io.github.sotsuba.yotsubastp.booking.PriceBreakdown
import io.github.sotsuba.yotsubastp.booking.QrCode
import io.github.sotsuba.yotsubastp.booking.QrWindow
import io.github.sotsuba.yotsubastp.booking.SeatGroup
import io.github.sotsuba.yotsubastp.booking.TicketCodes
import io.github.sotsuba.yotsubastp.booking.Tickets
import io.github.sotsuba.yotsubastp.data.BookingRepository
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.format.CatalogDates
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.model.SectionTier
import io.github.sotsuba.yotsubastp.model.TicketType
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.ui.RouteScreen
import io.github.sotsuba.yotsubastp.ui.events.EventArtDrawable
import io.github.sotsuba.yotsubastp.ui.formatVnd
import io.github.sotsuba.yotsubastp.ui.locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * The passes of one booking (prototype "tickets"): one page per seat (dots when several), each with a live QR code
 * that changes every 30 seconds, a tap-to-enlarge view at full brightness, and a back face with the route to the seat.
 * Actions: add to calendar, route (turn the card), resale (simulated). Nothing here changes data, so no ViewModel;
 * page, turned cards and the enlarged code are kept in the saved state.
 */
class PassFragment : Fragment(R.layout.fragment_pass), RouteScreen {
    override val route: Route.Pass by lazy {
        requireNotNull(Route.decode(requireArguments().getString(ARG_ROUTE).orEmpty()) as? Route.Pass)
    }

    private val flipped = HashSet<Int>()
    private var page = 0
    private var zoomed: Int? = null
    private var window = QrWindow.of(System.currentTimeMillis())
    private val codes = HashMap<Int, QrCode>()
    private var tickets: List<PassTicket> = emptyList()
    private var zoomBack: OnBackPressedCallback? = null
    private var lastZoomPadding = -1
    private val zoomDrawable by lazy { QrDrawable(ContextCompat.getColor(requireContext(), R.color.qr_dark)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let { state ->
            page = state.getInt(KEY_PAGE)
            state.getIntArray(KEY_FLIPPED)?.let { flipped += it.toList() }
            zoomed = state.getInt(KEY_ZOOMED, -1).takeIf { it >= 0 }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()
        val booking = BookingRepository.bookings(context).firstOrNull { it.id == route.bookingId }
        if (booking == null) {
            Toast.makeText(context, R.string.pass_not_found, Toast.LENGTH_SHORT).show()
            view.post { if (isAdded) parentFragmentManager.popBackStack() }
            return
        }
        val catalog = CatalogRepository.get(context)
        val data = EventData.of(catalog, booking.eventId)
        val event = data.event
        val venue = catalog.venue(event.venueId)
        tickets = booking.seatIds.mapIndexedNotNull { i, id ->
            val seat = Tickets.seatOf(venue, id) ?: return@mapIndexedNotNull null
            PassTicket(TicketCodes.of(booking.id, i), id, seat, typeLabel(data.offers[id]?.type), tierName(seat.tier), tierColor(seat.tier))
        }
        val paid = PriceBreakdown.of(booking.seatIds.map { data.offers[it]?.priceVnd ?: 0 }, catalog.serviceFeeRate).totalVnd
        val doorsOpen = CatalogDates.timeBefore(event.time, catalog.doorsOpenMinutes) ?: event.time

        bindTopBar(view, booking, formatVnd(paid))
        bindGlow(view, event)
        val header = header(event, doorsOpen)
        val clock = object : PassClock {
            override fun qr(index: Int): QrCode = codes.getOrPut(index) { QrCode.of(QrWindow.payload(tickets[index].code, window)) }
            override fun secondsLeft() = QrWindow.secondsLeft(System.currentTimeMillis())
            override fun progress() = (QrWindow.progress(System.currentTimeMillis()) * 1000).toInt()
        }
        val pager = view.findViewById<RecyclerView>(R.id.passPager)
        val adapter = PassAdapter(tickets, header, data.layout, clock, flipped, onQr = { showZoom(view, it, clock) })
        pager.adapter = adapter
        PagerSnapHelper().attachToRecyclerView(pager)
        page = page.coerceIn(0, (tickets.size - 1).coerceAtLeast(0))
        pager.scrollToPosition(page)
        arrangeForOrientation(view)
        bindDots(view, pager)
        bindActions(view, pager, adapter, event, booking)
        bindZoom(view)
        bindInsets(view)
        zoomed?.let { index -> view.doOnLayout { showZoom(view, index, clock) } }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val now = System.currentTimeMillis()
                    val current = QrWindow.of(now)
                    val newCode = current != window
                    if (newCode) {
                        window = current
                        codes.clear()
                    }
                    adapter.notifyItemRangeChanged(0, tickets.size, if (newCode) PassAdapter.PAYLOAD_QR else PassAdapter.PAYLOAD_TICK)
                    zoomed?.let { renderZoomClock(view, it, clock) }
                    delay(TICK_MS - now % TICK_MS) // on the second, so the countdown and the code change together
                }
            }
        }
    }

    private fun header(event: Event, doorsOpen: String): PassHeader {
        val loc = locale()
        val (day, month) = CatalogDates.dayAndMonth(event.date, loc) ?: ("" to "")
        val weekday = CatalogDates.weekday(event.date, loc).orEmpty()
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val days = CatalogDates.daysUntil(event.date, today) ?: 0
        val countdown = when {
            days > 1 -> resources.getQuantityString(R.plurals.pass_in_days, days, days)
            days == 1 -> getString(R.string.pass_tomorrow)
            days == 0 -> getString(R.string.pass_today)
            else -> getString(R.string.pass_past)
        }
        return PassHeader(
            art = { EventArtDrawable.of(event) },
            day = day,
            dateSide = getString(R.string.pass_date_side, month, weekday, event.time),
            title = event.title,
            venueLine = getString(R.string.pass_venue_line, event.venueName, countdown),
            doorsOpen = doorsOpen,
            start = event.time,
        )
    }

    private fun bindTopBar(view: View, booking: Booking, paid: String) {
        view.findViewById<View>(R.id.passBackButton).setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        val title = view.findViewById<TextView>(R.id.passScreenTitle)
        title.setText(if (route.purchased) R.string.pass_purchased_title else R.string.pass_title)
        ViewCompat.setAccessibilityHeading(title, true)
        view.findViewById<TextView>(R.id.passScreenSubtitle).apply {
            isVisible = route.purchased
            text = getString(R.string.pass_purchased_body, booking.id, paid)
        }
    }

    /** The event's color glows behind the top of the screen (prototype .tix-bg). */
    private fun bindGlow(view: View, event: Event) {
        val (start, _) = EventArtDrawable.colorsOf(event)
        view.findViewById<View>(R.id.passGlow).background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(ColorUtils.setAlphaComponent(start, GLOW_ALPHA), 0),
        )
    }

    /** Landscape: the actions become a column at the end, so the pass keeps the full height. */
    private fun arrangeForOrientation(view: View) {
        if (resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) return
        view.findViewById<LinearLayout>(R.id.passBody).orientation = LinearLayout.HORIZONTAL
        view.findViewById<View>(R.id.passColumn).layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        view.findViewById<LinearLayout>(R.id.passActions).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            updatePadding(top = 0, bottom = 0, right = (ACTIONS_END_DP * resources.displayMetrics.density).toInt())
        }
    }

    private fun bindDots(view: View, pager: RecyclerView) {
        val dots = view.findViewById<LinearLayout>(R.id.passDots)
        dots.isVisible = tickets.size > 1
        if (tickets.size <= 1) return
        val density = resources.displayMetrics.density
        pager.updatePadding(bottom = (DOTS_ROOM_DP * density).toInt()) // the dots sit over this strip
        repeat(tickets.size) {
            dots.addView(
                View(requireContext()).apply {
                    setBackgroundResource(R.drawable.bg_pass_dot)
                    layoutParams = LinearLayout.LayoutParams((DOT_DP * density).toInt(), (DOT_DP * density).toInt()).apply {
                        marginStart = (3 * density).toInt()
                        marginEnd = (3 * density).toInt()
                    }
                },
            )
        }
        fun render() {
            for (i in 0 until dots.childCount) {
                val dot = dots.getChildAt(i)
                dot.layoutParams.width = ((if (i == page) DOT_ON_DP else DOT_DP) * density).toInt()
                dot.alpha = if (i == page) 1f else DOT_OFF_ALPHA
                dot.requestLayout()
            }
            pager.contentDescription = getString(R.string.pass_page_desc, page + 1, tickets.size)
        }
        render()
        pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                val lm = recyclerView.layoutManager as LinearLayoutManager
                val p = lm.findFirstCompletelyVisibleItemPosition().takeIf { it != RecyclerView.NO_POSITION } ?: return
                if (p != page) {
                    page = p
                    render()
                }
            }
        })
    }

    private fun bindActions(view: View, pager: RecyclerView, adapter: PassAdapter, event: Event, booking: Booking) {
        fun action(id: Int, icon: Int, label: Int, onClick: () -> Unit) {
            val v = view.findViewById<View>(id)
            v.findViewById<ImageView>(R.id.actionIcon).setImageResource(icon)
            v.findViewById<TextView>(R.id.actionLabel).setText(label)
            v.setOnClickListener { onClick() }
        }
        action(R.id.actionCalendar, R.drawable.ic_event, R.string.pass_action_calendar) { addToCalendar(event, booking) }
        action(R.id.actionRoute, R.drawable.ic_info, R.string.pass_action_route) {
            (pager.findViewHolderForAdapterPosition(page) as? PassAdapter.Holder)?.let(adapter::flip)
        }
        action(R.id.actionResale, R.drawable.ic_swap, R.string.pass_action_resale) {
            Toast.makeText(requireContext(), R.string.pass_resale_message, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Opens the calendar app with the event filled in (no permission needed); without one, shares the event as an
     * .ics text through the share sheet.
     */
    private fun addToCalendar(event: Event, booking: Booking) {
        val seats = SeatGroup.of(booking.seatIds).joinToString(" | ") {
            resources.getQuantityString(R.plurals.checkout_seat_group, it.numbers.size, it.section, it.row, it.numbersText)
        }
        val entry = CalendarEntry(
            booking.id, event.title, "${event.venueName}, ${event.city}", getString(R.string.pass_calendar_desc, seats, booking.id), event.date, event.time,
        )
        val start = try {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).parse("${event.date} ${event.time}")?.time
        } catch (_: ParseException) {
            null
        } ?: return
        val insert = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + CalendarEntry.DURATION_HOURS * HOUR_MS)
            .putExtra(CalendarContract.Events.TITLE, entry.title)
            .putExtra(CalendarContract.Events.EVENT_LOCATION, entry.location)
            .putExtra(CalendarContract.Events.DESCRIPTION, entry.description)
        try {
            startActivity(insert)
        } catch (_: ActivityNotFoundException) {
            val stamp = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.ROOT).format(Date())
            val ics = entry.ics(stamp) ?: return
            val share = Intent(Intent.ACTION_SEND).setType("text/calendar").putExtra(Intent.EXTRA_TEXT, ics).putExtra(Intent.EXTRA_SUBJECT, event.title)
            try {
                startActivity(Intent.createChooser(share, getString(R.string.pass_calendar_share)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(requireContext(), R.string.pass_calendar_none, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bindZoom(view: View) {
        val zoom = view.findViewById<View>(R.id.qrZoom)
        view.findViewById<ImageView>(R.id.qrZoomImage).setImageDrawable(zoomDrawable)
        view.findViewById<View>(R.id.qrZoomClose).setOnClickListener { hideZoom(view) }
        zoom.setOnClickListener { hideZoom(view) } // tap outside the code closes it
        view.findViewById<View>(R.id.qrZoomCard).setOnClickListener { } // a tap on the code itself does not
        zoom.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob ->
            if (zoomed != null && (r - l != or - ol || b - t != ob - ot || v.paddingTop + v.paddingBottom != lastZoomPadding)) {
                lastZoomPadding = v.paddingTop + v.paddingBottom
                v.post { if (zoomed != null) sizeZoom(view) }
            }
        }
        zoomBack = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = hideZoom(view)
        }.also { requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, it) }
    }

    /**
     * The enlarged code, screen at full brightness. Portrait: the details under the code, which takes ≤ 86% of the
     * width and 55% of the height. Landscape: the details beside it, the code takes ≤ 85% of the height and half the
     * width. Never more than 380 dp.
     */
    private fun showZoom(view: View, index: Int, clock: PassClock) {
        val t = tickets.getOrNull(index) ?: return
        zoomed = index
        sizeZoom(view)
        view.findViewById<TextView>(R.id.qrZoomWay).text = getString(R.string.pass_zoom_way, t.seat.gateId, t.seat.section, t.seat.row, t.seat.number)
        view.findViewById<TextView>(R.id.qrZoomCode).text = t.code
        view.findViewById<CircularProgressIndicator>(R.id.qrZoomRing).setIndicatorColor(t.tierColor)
        renderZoomClock(view, index, clock)
        view.findViewById<View>(R.id.qrZoom).isVisible = true
        view.findViewById<View>(R.id.qrZoomClose).requestFocus()
        zoomBack?.isEnabled = true
        setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL)
    }

    /** Fits the code to the overlay's current size and insets; runs again whenever they change (rotation, insets). */
    private fun sizeZoom(view: View) {
        val density = resources.displayMetrics.density
        val root = view.findViewById<ViewGroup>(R.id.qrZoom)
        val content = view.findViewById<LinearLayout>(R.id.qrZoomContent)
        val w = (root.width - root.paddingLeft - root.paddingRight - content.paddingLeft - content.paddingRight).toFloat()
        val h = (root.height - root.paddingTop - root.paddingBottom - content.paddingTop - content.paddingBottom).toFloat()
        val wide = w > h
        content.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        (view.findViewById<View>(R.id.qrZoomInfo).layoutParams as LinearLayout.LayoutParams).apply {
            topMargin = if (wide) 0 else (ZOOM_GAP_DP * density).toInt()
            marginStart = if (wide) (ZOOM_GAP_DP * density).toInt() else 0
        }
        val side = if (wide) min(h * ZOOM_LANDSCAPE_HEIGHT, w * ZOOM_LANDSCAPE_WIDTH) else min(w * ZOOM_WIDTH, h * ZOOM_HEIGHT)
        val px = min(side, ZOOM_MAX_DP * density).toInt()
        val card = view.findViewById<View>(R.id.qrZoomCard)
        if (px > 0 && card.layoutParams.width != px) {
            card.layoutParams = card.layoutParams.apply {
                width = px
                height = px
            }
        }
    }

    private fun renderZoomClock(view: View, index: Int, clock: PassClock) {
        zoomDrawable.setCode(clock.qr(index))
        val seconds = clock.secondsLeft()
        view.findViewById<TextView>(R.id.qrZoomCountdown).text = resources.getQuantityString(R.plurals.pass_qr_changes, seconds, seconds)
        view.findViewById<CircularProgressIndicator>(R.id.qrZoomRing).progress = clock.progress()
    }

    private fun hideZoom(view: View) {
        zoomed = null
        view.findViewById<View>(R.id.qrZoom).isVisible = false
        zoomBack?.isEnabled = false
        setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
    }

    private fun setBrightness(value: Float) {
        val window = activity?.window ?: return
        window.attributes = window.attributes.apply { screenBrightness = value }
    }

    private fun bindInsets(view: View) {
        val content = view.findViewById<View>(R.id.passContent)
        val zoom = view.findViewById<ViewGroup>(R.id.qrZoom)
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            content.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            zoom.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
    }

    private fun typeLabel(type: TicketType?): String = getString(
        when (type) {
            TicketType.VIP -> R.string.legend_type_vip
            TicketType.RESALE -> R.string.legend_type_resale
            TicketType.ACCESSIBLE -> R.string.legend_type_accessible
            TicketType.STANDARD, null -> R.string.legend_type_standard
        },
    ).uppercase(locale())

    private fun tierName(tier: SectionTier) = getString(
        when (tier) {
            SectionTier.FLOOR -> R.string.zone_floor
            SectionTier.LOWER -> R.string.zone_lower
            SectionTier.UPPER -> R.string.zone_upper
        },
    )

    private fun tierColor(tier: SectionTier) = ContextCompat.getColor(
        requireContext(),
        when (tier) {
            SectionTier.FLOOR -> R.color.tier_floor
            SectionTier.LOWER -> R.color.tier_lower
            SectionTier.UPPER -> R.color.tier_upper
        },
    )

    override fun onDestroyView() {
        setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) // shown again after rotation from the saved state
        zoomBack = null
        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PAGE, page)
        outState.putIntArray(KEY_FLIPPED, flipped.toIntArray())
        outState.putInt(KEY_ZOOMED, zoomed ?: -1)
    }

    companion object {
        private const val ARG_ROUTE = "route"
        private const val KEY_PAGE = "page"
        private const val KEY_FLIPPED = "flipped"
        private const val KEY_ZOOMED = "zoomed"
        private const val TICK_MS = 1_000L
        private const val HOUR_MS = 3_600_000L
        private const val GLOW_ALPHA = 0x66
        private const val DOT_DP = 8
        private const val DOT_ON_DP = 20
        private const val DOT_OFF_ALPHA = 0.3f
        private const val ZOOM_WIDTH = 0.86f
        private const val ZOOM_HEIGHT = 0.55f
        private const val ZOOM_LANDSCAPE_HEIGHT = 0.85f
        private const val ZOOM_LANDSCAPE_WIDTH = 0.5f
        private const val ZOOM_GAP_DP = 16
        private const val ACTIONS_END_DP = 12
        private const val DOTS_ROOM_DP = 16
        private const val ZOOM_MAX_DP = 380

        fun newInstance(route: Route.Pass) = PassFragment().apply { arguments = Bundle().apply { putString(ARG_ROUTE, route.encode()) } }
    }
}
