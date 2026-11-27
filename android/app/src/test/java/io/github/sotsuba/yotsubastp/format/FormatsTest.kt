package io.github.sotsuba.yotsubastp.format

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class FormatsTest {
    private val vi = Locale.forLanguageTag("vi-VN")

    @Test
    fun `vnd in vietnamese uses dots and the dong sign`() {
        assertEquals("1.000.000 ₫", VndFormat.format(1_000_000, vi))
        assertEquals("0 ₫", VndFormat.format(0, vi))
    }

    @Test
    fun `vnd in english uses commas and VND`() {
        assertEquals("1,000,000 VND", VndFormat.format(1_000_000, Locale.US))
        assertEquals("950,000 VND", VndFormat.format(950_000, Locale.ENGLISH))
    }

    @Test
    fun `event date in english`() {
        assertEquals("Thu, Dec 24, 2026 · 20:00", EventDateFormat.format("2026-12-24", "20:00", Locale.US))
    }

    @Test
    fun `event date in vietnamese`() {
        assertEquals("Thứ Năm, 24/12/2026 · 20:00", EventDateFormat.format("2026-12-24", "20:00", vi))
    }

    @Test
    fun `a malformed date is shown as is`() {
        assertEquals("soon · 20:00", EventDateFormat.format("soon", "20:00", Locale.US))
    }

    @Test
    fun `days until counts calendar days`() {
        assertEquals(28, CatalogDates.daysUntil("2026-12-24", "2026-11-26"))
        assertEquals(1, CatalogDates.daysUntil("2026-11-27", "2026-11-26"))
        assertEquals(0, CatalogDates.daysUntil("2026-11-26", "2026-11-26"))
        assertEquals(-1, CatalogDates.daysUntil("2026-11-25", "2026-11-26"))
        assertEquals(null, CatalogDates.daysUntil("bad", "2026-11-26"))
    }

    @Test
    fun `date badge in both languages`() {
        assertEquals("24" to "DEC", CatalogDates.dayAndMonth("2026-12-24", Locale.US))
        assertEquals("9" to "Th1", CatalogDates.dayAndMonth("2027-01-09", vi))
    }

    @Test
    fun `doors open time is the event time minus the lead time`() {
        assertEquals("18:00", CatalogDates.timeBefore("20:00", 120))
        assertEquals("17:30", CatalogDates.timeBefore("19:30", 120))
        assertEquals("09:05", CatalogDates.timeBefore("09:05", 0))
    }

    @Test
    fun `doors open time wraps past midnight`() {
        assertEquals("23:30", CatalogDates.timeBefore("01:30", 120))
        assertEquals("00:00", CatalogDates.timeBefore("02:00", 120))
    }

    @Test
    fun `a malformed time has no doors open time`() {
        listOf("", "20", "20:00:00", "24:00", "20:60", "ab:cd").forEach {
            assertEquals(it, null, CatalogDates.timeBefore(it, 120))
        }
    }
}
