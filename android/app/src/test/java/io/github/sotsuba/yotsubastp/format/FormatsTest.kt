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
}
