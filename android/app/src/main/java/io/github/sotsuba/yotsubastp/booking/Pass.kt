package io.github.sotsuba.yotsubastp.booking

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/**
 * Ticket pass rules (prototype "tickets"), pure Kotlin. Every seat of a booking is one ticket with its own code; the
 * QR shows the code plus a 30-second time window, so the code on screen changes every 30 s and a screenshot goes stale.
 */
object TicketCodes {
    /** Prototype code: "YTB-" + the booking id's last 5 characters + "-" + the 1-based ticket number, two digits. */
    fun of(bookingId: String, index: Int): String =
        "YTB-" + bookingId.takeLast(5).uppercase(Locale.ROOT) + "-" + String.format(Locale.ROOT, "%02d", index + 1)
}

object QrWindow {
    const val LENGTH_MS = 30_000L

    /** The window [nowMs] (wall clock) falls in; the QR content changes when it does. */
    fun of(nowMs: Long): Long = Math.floorDiv(nowMs, LENGTH_MS)

    /** Whole seconds until the next window, 1..30 (shown as "changes in Ns"). */
    fun secondsLeft(nowMs: Long): Int = ((LENGTH_MS - Math.floorMod(nowMs, LENGTH_MS) + 999) / 1000).toInt()

    /** Share of the window gone, 0..1 (the progress ring). */
    fun progress(nowMs: Long): Float = Math.floorMod(nowMs, LENGTH_MS).toFloat() / LENGTH_MS

    /** What the QR encodes: the ticket code and the window, as in the prototype ("YTB-XXXXX-01:59372915"). */
    fun payload(code: String, window: Long): String = "$code:$window"
}

/**
 * A calendar entry for an event (prototype `icsFor`): starts at the event's date and time, lasts [DURATION_HOURS].
 * Times are local wall-clock values ("floating" in iCalendar), as the catalog has no time zone.
 */
data class CalendarEntry(
    val uid: String,
    val title: String,
    val location: String,
    val description: String,
    val date: String, // yyyy-MM-dd
    val time: String, // HH:mm
) {
    /** Start as "yyyyMMdd'T'HHmm00", or null when the date or time is malformed. */
    val start: String? get() = stamp(date, time, 0)

    val end: String? get() = stamp(date, time, DURATION_HOURS)

    /** iCalendar text (RFC 5545), CRLF line ends; text values escaped. Null when the date or time is malformed. */
    fun ics(nowStamp: String): String? {
        val s = start ?: return null
        val e = end ?: return null
        return listOf(
            "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//yotsubastp//ticket-demo//EN", "BEGIN:VEVENT",
            "UID:$uid@yotsubastp", "DTSTAMP:$nowStamp", "DTSTART:$s", "DTEND:$e",
            "SUMMARY:${escape(title)}", "LOCATION:${escape(location)}", "DESCRIPTION:${escape(description)}",
            "END:VEVENT", "END:VCALENDAR",
        ).joinToString("\r\n", postfix = "\r\n")
    }

    companion object {
        const val DURATION_HOURS = 3

        private fun escape(text: String) = text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n")

        private fun stamp(date: String, time: String, plusHours: Int): String? {
            val d = date.split('-').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 } ?: return null
            val t = time.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 && it[0] in 0..23 && it[1] in 0..59 } ?: return null
            return try {
                val c = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
                    isLenient = false // an impossible date (2026-02-30) throws below
                    clear()
                    set(d[0], d[1] - 1, d[2], t[0], t[1])
                    timeInMillis // validates before the shift
                    add(Calendar.HOUR_OF_DAY, plusHours)
                }
                String.format(
                    Locale.ROOT, "%04d%02d%02dT%02d%02d00",
                    c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                )
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
