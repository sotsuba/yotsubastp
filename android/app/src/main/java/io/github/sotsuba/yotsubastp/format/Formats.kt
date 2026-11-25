package io.github.sotsuba.yotsubastp.format

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Locale-aware display formats (pure Kotlin + java.text, so they run in JVM tests).
 * Vietnamese: "1.000.000 ₫"; any other language: grouping of that locale + " VND" (en: "1,000,000 VND").
 * The space before the currency is a no-break space, so an amount never wraps away from its currency.
 */
object VndFormat {
    private const val NBSP = ' '

    fun format(amountVnd: Int, locale: Locale): String {
        val symbols = DecimalFormatSymbols.getInstance(locale).apply {
            if (locale.language == VI) groupingSeparator = '.'
        }
        val number = DecimalFormat("#,##0", symbols).format(amountVnd.toLong())
        return if (locale.language == VI) "$number$NBSP₫" else "$number${NBSP}VND"
    }
}

/** Event date and time from the catalog ("2026-12-24", "20:00"): vi "Thứ Năm, 24/12/2026 · 20:00", en "Thu, Dec 24, 2026 · 20:00". */
object EventDateFormat {
    fun format(isoDate: String, time: String, locale: Locale): String {
        val date = try {
            SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { isLenient = false }.parse(isoDate)
        } catch (_: ParseException) {
            null
        } ?: return "$isoDate · $time"
        val pattern = if (locale.language == VI) "EEEE, dd/MM/yyyy" else "EEE, MMM d, yyyy"
        return "${SimpleDateFormat(pattern, locale).format(date)} · $time"
    }
}

/** Calendar arithmetic on catalog dates (yyyy-MM-dd), in UTC so time zones and DST never shift a day. */
object CatalogDates {
    private const val DAY_MS = 86_400_000L

    private fun parse(isoDate: String): Date? = try {
        SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }.parse(isoDate)
    } catch (_: ParseException) {
        null
    }

    /** Days from [todayIso] to [isoDate]: 0 = today, negative = past. Null when either date is malformed. */
    fun daysUntil(isoDate: String, todayIso: String): Int? {
        val day = parse(isoDate) ?: return null
        val today = parse(todayIso) ?: return null
        return ((day.time - today.time) / DAY_MS).toInt()
    }

    /** Date badge parts: day of month and short month (vi "Th12", other languages "DEC"). */
    fun dayAndMonth(isoDate: String, locale: Locale): Pair<String, String>? {
        val date = parse(isoDate) ?: return null
        val utc = TimeZone.getTimeZone("UTC")
        val day = SimpleDateFormat("d", locale).apply { timeZone = utc }.format(date)
        val month = if (locale.language == VI) {
            "Th" + SimpleDateFormat("M", locale).apply { timeZone = utc }.format(date)
        } else {
            SimpleDateFormat("MMM", locale).apply { timeZone = utc }.format(date).uppercase(locale)
        }
        return day to month
    }
}

private const val VI = "vi"
