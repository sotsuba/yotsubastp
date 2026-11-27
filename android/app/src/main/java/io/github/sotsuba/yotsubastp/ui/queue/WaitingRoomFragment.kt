package io.github.sotsuba.yotsubastp.ui.queue

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.progressindicator.CircularProgressIndicator
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.alerts.AlertKind
import io.github.sotsuba.yotsubastp.alerts.Alerts
import io.github.sotsuba.yotsubastp.data.CatalogRepository
import io.github.sotsuba.yotsubastp.data.PrefsAlertMarks
import io.github.sotsuba.yotsubastp.data.PrefsQueueStore
import io.github.sotsuba.yotsubastp.format.EventDateFormat
import io.github.sotsuba.yotsubastp.model.Event
import io.github.sotsuba.yotsubastp.nav.Route
import io.github.sotsuba.yotsubastp.queue.QueuePhase
import io.github.sotsuba.yotsubastp.queue.QueueTicket
import io.github.sotsuba.yotsubastp.queue.WaitingRoom
import io.github.sotsuba.yotsubastp.ui.Buzzer
import io.github.sotsuba.yotsubastp.ui.RouteScreen
import io.github.sotsuba.yotsubastp.ui.events.EventArtDrawable
import io.github.sotsuba.yotsubastp.ui.locale
import io.github.sotsuba.yotsubastp.ui.navigation
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Virtual waiting room for hot events (prototype "queue", simulated): before sale open → device check → random draw
 * → place in line → admitted. At the turn it shows "It's your turn!" for [OPEN_MAP_DELAY_MS], then opens the event's
 * map by itself (like a real queue redirecting to the sale); "Pick seats" goes there at once. There is no skip: the
 * whole wait is about 20 s (user, 2026-11-27).
 *
 * The place belongs to the account, not the screen: it is stored ([PrefsQueueStore]) and every frame is
 * [WaitingRoom.phaseAt] of the stored ticket and the clock, so rotation, leaving and coming back, or a process restart
 * resume the same place. No ViewModel: there is no screen state besides the ticket. Entering the map ends the visit.
 */
class WaitingRoomFragment : Fragment(R.layout.fragment_waiting_room), RouteScreen {
    private val eventId: String by lazy { requireNotNull(requireArguments().getString(ARG_EVENT_ID)) }

    override val route: Route get() = Route.WaitingRoom(eventId)

    private var haloPulse: ValueAnimator? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val catalog = CatalogRepository.get(requireContext())
        val event = catalog.event(eventId)
        val store = PrefsQueueStore(requireContext())
        val total = event.queueSize.takeIf { it > 0 } ?: WaitingRoom.DEFAULT_QUEUE
        val ticket = WaitingRoom.resume(store, eventId, total, System.currentTimeMillis(), Random.Default)
        val (startColor, endColor) = EventArtDrawable.colorsOf(event)

        bindEvent(view, event)
        bindRules(view, event.purchaseLimit, catalog.holdMinutes)
        view.background = glow(startColor, endColor)
        view.findViewById<CircularProgressIndicator>(R.id.queueRing).setIndicatorColor(endColor)
        val halo = view.findViewById<View>(R.id.queueHalo)
        halo.background = haloDrawable(startColor)
        haloPulse = ObjectAnimator.ofPropertyValuesHolder(
            halo,
            PropertyValuesHolder.ofFloat(View.ALPHA, 1f, HALO_MIN_ALPHA),
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, HALO_MIN_SCALE),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, HALO_MIN_SCALE),
        ).apply {
            duration = HALO_PULSE_MS
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }

        view.findViewById<View>(R.id.queueBack).setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        ViewCompat.setAccessibilityHeading(view.findViewById(R.id.queueBarTitle), true)
        val enter = {
            store.clear(eventId)
            navigation().navigate(Route.SeatMap(eventId))
        }
        view.findViewById<View>(R.id.queueGo).setOnClickListener { enter() }
        bindInsets(view)

        val alerts = Alerts(PrefsAlertMarks(requireContext()))
        val buzzer = Buzzer(requireContext())
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val phase = WaitingRoom.phaseAt(ticket, System.currentTimeMillis())
                    render(view, ticket, phase, event.purchaseLimit)
                    // One buzz per place in line (a new draw is a new place), never again after rotating or returning.
                    if (alerts.shouldFire(AlertKind.TURN, "${ticket.eventId}@${ticket.joinedAtMs}", phase == QueuePhase.Admitted)) {
                        buzzer.buzz(Buzzer.TURN)
                    }
                    if (phase == QueuePhase.Admitted) {
                        // Only while the screen is visible: if the user left, this runs when they come back.
                        delay(OPEN_MAP_DELAY_MS)
                        enter()
                        break
                    }
                    delay(TICK_MS)
                }
            }
        }
    }

    override fun onDestroyView() {
        haloPulse?.cancel()
        haloPulse = null
        super.onDestroyView()
    }

    private fun bindEvent(view: View, event: Event) {
        view.findViewById<TextView>(R.id.queueBarEvent).text = event.title
        view.findViewById<ImageView>(R.id.queueEventArt).setImageDrawable(EventArtDrawable.of(event))
        view.findViewById<TextView>(R.id.queueEventTitle).text = event.title
        view.findViewById<TextView>(R.id.queueEventMeta).text =
            getString(R.string.queue_event_meta, EventDateFormat.format(event.date, event.time, locale()), event.venueName)
    }

    private fun bindRules(view: View, limit: Int, holdMinutes: Int) {
        val res = resources
        bindRule(view, R.id.queueRuleDraw, R.drawable.ic_shuffle, getString(R.string.detail_rule_draw_title), getString(R.string.queue_rule_draw_body))
        bindRule(
            view, R.id.queueRuleLimit, R.drawable.ic_person,
            res.getQuantityString(R.plurals.detail_rule_limit_title, limit, limit), getString(R.string.detail_rule_limit_body),
        )
        bindRule(view, R.id.queueRuleTabs, R.drawable.ic_tab, getString(R.string.queue_rule_tabs_title), getString(R.string.queue_rule_tabs_body))
        bindRule(
            view, R.id.queueRuleTime, R.drawable.ic_timer, getString(R.string.queue_rule_time_title),
            res.getQuantityString(R.plurals.queue_rule_time_body, holdMinutes, holdMinutes, TURN_MINUTES),
        )
        bindRule(view, R.id.queueRuleReload, R.drawable.ic_refresh, getString(R.string.queue_rule_reload_title), getString(R.string.queue_rule_reload_body))
    }

    private fun bindRule(view: View, id: Int, icon: Int, title: String, body: String) {
        val rule = view.findViewById<View>(id)
        rule.findViewById<ImageView>(R.id.ruleIcon).setImageResource(icon)
        rule.findViewById<TextView>(R.id.ruleTitle).text = title
        rule.findViewById<TextView>(R.id.ruleBody).text = body
    }

    /** What one phase shows. [big] null = no number (device check spinner or admitted check). */
    private class Look(
        val title: String,
        val text: String,
        val small: String,
        val big: String?,
        val sub: String,
        val progress: Int,
        val stats: List<Pair<Int, String>>,
    )

    private fun render(view: View, ticket: QueueTicket, phase: QueuePhase, limit: Int) {
        val res = resources
        val n = NumberFormat.getIntegerInstance(locale())
        val look = when (phase) {
            is QueuePhase.BeforeOpen -> Look(
                getString(R.string.queue_before_title),
                getString(R.string.queue_before_text, clock(ticket.joinedAtMs)),
                getString(R.string.queue_before_small),
                String.format(Locale.ROOT, "%02d:%02d", phase.secondsLeft / 60, phase.secondsLeft % 60),
                getString(R.string.queue_at, clock(ticket.opensAtMs)),
                0,
                listOf(
                    R.drawable.ic_person to res.getQuantityString(R.plurals.queue_stat_waiting, ticket.total, n.format(ticket.total)),
                    R.drawable.ic_shuffle to getString(R.string.queue_stat_draw_at_open),
                ),
            )
            QueuePhase.DeviceCheck -> Look(
                getString(R.string.queue_check_title), getString(R.string.queue_check_text), getString(R.string.queue_check_small),
                null, "", 0, emptyList(),
            )
            is QueuePhase.InLine -> Look(
                getString(R.string.queue_line_title),
                res.getQuantityString(R.plurals.queue_line_text, phase.position - 1, n.format(phase.position - 1)),
                getString(R.string.queue_line_small),
                "#" + n.format(phase.position),
                getString(R.string.queue_line_sub, n.format(ticket.total)),
                (phase.progress * RING_MAX).toInt(),
                listOf(
                    R.drawable.ic_timer to getString(R.string.queue_stat_eta, phase.etaMinutes),
                    R.drawable.ic_shuffle to getString(R.string.queue_stat_drawn_at, clock(ticket.drawnAtMs)),
                ),
            )
            QueuePhase.Admitted -> Look(
                getString(R.string.queue_admitted_title),
                res.getQuantityString(R.plurals.queue_admitted_text, limit, limit, TURN_MINUTES),
                getString(R.string.queue_admitted_small),
                null, getString(R.string.queue_admitted_opening), RING_MAX,
                listOf(
                    R.drawable.ic_timer to getString(R.string.queue_stat_turn, String.format(Locale.ROOT, "%d:00", TURN_MINUTES)),
                    R.drawable.ic_person to res.getQuantityString(R.plurals.queue_stat_limit, limit, limit),
                ),
            )
        }
        view.findViewById<TextView>(R.id.queueTitle).setIfChanged(look.title)
        view.findViewById<TextView>(R.id.queueText).setIfChanged(look.text)
        view.findViewById<TextView>(R.id.queueSmall).setIfChanged(look.small)
        view.findViewById<TextView>(R.id.queueBig).apply {
            isVisible = look.big != null
            setIfChanged(look.big.orEmpty())
        }
        view.findViewById<TextView>(R.id.queueSub).apply {
            isVisible = look.sub.isNotEmpty()
            setIfChanged(look.sub)
        }
        view.findViewById<View>(R.id.queueSpinner).isVisible = phase == QueuePhase.DeviceCheck
        val admitted = phase == QueuePhase.Admitted
        view.findViewById<View>(R.id.queueDone).isVisible = admitted
        view.findViewById<View>(R.id.queueGo).isVisible = admitted
        view.findViewById<CircularProgressIndicator>(R.id.queueRing).apply {
            if (progress != look.progress) setProgressCompat(look.progress, true)
            if (admitted) setIndicatorColor(color(R.color.queue_admitted))
        }
        if (admitted) view.findViewById<View>(R.id.queueHalo).background = haloDrawable(color(R.color.queue_admitted))
        listOf(R.id.queueStat1, R.id.queueStat2).forEachIndexed { i, id ->
            val stat = look.stats.getOrNull(i)
            view.findViewById<TextView>(id).apply {
                isVisible = stat != null
                if (stat != null) {
                    setIfChanged(stat.second)
                    setCompoundDrawablesRelativeWithIntrinsicBounds(stat.first, 0, 0, 0)
                    TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(color(R.color.md_on_surface_variant)))
                }
            }
        }
    }

    /** Only touch text that changed: the title is a live region, and a tick every 250 ms must not re-announce it. */
    private fun TextView.setIfChanged(value: String) {
        if (text.toString() != value) text = value
    }

    private fun clock(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(ms))

    /** Prototype .glow-bg: two soft radial glows of the event's colors over the page color. */
    private fun glow(startColor: Int, endColor: Int): LayerDrawable {
        val width = resources.displayMetrics.widthPixels.toFloat()
        fun spot(color: Int, x: Float, y: Float) = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(ColorUtils.setAlphaComponent(color, GLOW_ALPHA), ColorUtils.setAlphaComponent(color, 0))
            setGradientCenter(x, y)
            gradientRadius = width * GLOW_RADIUS
        }
        val page = GradientDrawable().apply { setColor(color(R.color.md_surface)) }
        return LayerDrawable(arrayOf(page, spot(startColor, 0.15f, 0f), spot(endColor, 1f, 0.38f)))
    }

    /** Prototype .q-halo: blurred disc of the event color behind the ring. */
    private fun haloDrawable(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        gradientType = GradientDrawable.RADIAL_GRADIENT
        colors = intArrayOf(ColorUtils.setAlphaComponent(color, HALO_ALPHA), ColorUtils.setAlphaComponent(color, 0))
        gradientRadius = resources.getDimension(R.dimen.queue_ring_size) / 2f
    }

    /** Edge-to-edge: side and top insets pad the screen; the scroll content clears the navigation bar. */
    private fun bindInsets(view: View) {
        val scroll = view.findViewById<NestedScrollView>(R.id.queueScroll)
        val scrollBottom = scroll.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            scroll.updatePadding(bottom = scrollBottom + bars.bottom)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
    }

    private fun color(res: Int) = ContextCompat.getColor(requireContext(), res)

    companion object {
        private const val ARG_EVENT_ID = "event_id"
        private const val TICK_MS = 250L
        private const val OPEN_MAP_DELAY_MS = 2_000L
        private const val RING_MAX = 1000 // the ring's android:max
        private val TURN_MINUTES = (WaitingRoom.TURN_MS / 60_000).toInt()
        private const val HALO_PULSE_MS = 1500L
        private const val HALO_MIN_ALPHA = 0.45f
        private const val HALO_MIN_SCALE = 0.86f
        private const val HALO_ALPHA = 0x99
        private const val GLOW_ALPHA = 0x6B // prototype opacity .42
        private const val GLOW_RADIUS = 0.9f // × screen width

        fun newInstance(eventId: String) = WaitingRoomFragment().apply { arguments = bundleOf(ARG_EVENT_ID to eventId) }
    }
}
