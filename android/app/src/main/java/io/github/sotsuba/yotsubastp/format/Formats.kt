package io.github.sotsuba.yotsubastp.format

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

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

private const val VI = "vi"
