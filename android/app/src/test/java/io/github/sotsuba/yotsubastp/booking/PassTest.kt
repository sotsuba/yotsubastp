package io.github.sotsuba.yotsubastp.booking

import com.google.zxing.BinaryBitmap
import com.google.zxing.LuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassTest {
    @Test
    fun `ticket codes use the booking id tail and a two-digit number`() {
        assertEquals("YTB-WYWAJ-01", TicketCodes.of("BMWYWAJ", 0))
        assertEquals("YTB-DEMO1-12", TicketCodes.of("BDEMO1", 11))
        assertEquals("YTB-AB-02", TicketCodes.of("ab", 1))
    }

    @Test
    fun `the QR window changes every 30 seconds and counts down from 30 to 1`() {
        assertEquals(QrWindow.of(60_000), QrWindow.of(89_999))
        assertNotEquals(QrWindow.of(89_999), QrWindow.of(90_000))
        assertEquals(30, QrWindow.secondsLeft(90_000))
        assertEquals(1, QrWindow.secondsLeft(119_999))
        assertEquals(0.5f, QrWindow.progress(105_000), 0.0001f)
        assertEquals("YTB-AAAAA-01:3", QrWindow.payload("YTB-AAAAA-01", QrWindow.of(90_000)))
    }

    @Test
    fun `the QR code decodes back to its payload`() {
        listOf("YTB-WYWAJ-01:59372915", "YTB-DEMO1-04:0", "Vé · Giao hưởng Mùa Đông").forEach { text ->
            assertEquals(text, decode(QrCode.of(text)))
        }
    }

    @Test
    fun `the code differs between windows`() {
        val a = QrCode.of(QrWindow.payload("YTB-AAAAA-01", 1))
        val b = QrCode.of(QrWindow.payload("YTB-AAAAA-01", 2))
        assertEquals(a.size, b.size)
        assertTrue((0 until a.size).any { y -> (0 until a.size).any { x -> a.isDark(x, y) != b.isDark(x, y) } })
    }

    @Test
    fun `calendar entry starts at the event time, lasts 3 hours and escapes text`() {
        val entry = CalendarEntry("B1", "Rock, Live; 2026", "Sky Arena, TP.HCM", "Section 104 · Row 1", "2026-12-24", "22:30")
        assertEquals("20261224T223000", entry.start)
        assertEquals("20261225T013000", entry.end) // past midnight
        val ics = entry.ics("20261127T120000")!!
        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"))
        assertTrue(ics.contains("\r\nSUMMARY:Rock\\, Live\\; 2026\r\n"))
        assertTrue(ics.contains("\r\nLOCATION:Sky Arena\\, TP.HCM\r\n"))
        assertTrue(ics.contains("\r\nUID:B1@yotsubastp\r\n"))
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
    }

    @Test
    fun `a malformed or impossible date gives no calendar entry`() {
        assertNull(CalendarEntry("B", "t", "l", "d", "2026-02-30", "20:00").ics("x"))
        assertNull(CalendarEntry("B", "t", "l", "d", "2026-12-24", "25:00").start)
        assertNull(CalendarEntry("B", "t", "l", "d", "soon", "20:00").start)
    }

    /** Renders the modules 4 px each with a 4-module quiet zone (as a phone camera would see it) and reads it back. */
    private fun decode(qr: QrCode): String {
        val scale = 4
        val quiet = 4
        val side = (qr.size + 2 * quiet) * scale
        val pixels = ByteArray(side * side) { i ->
            val x = (i % side) / scale - quiet
            val y = (i / side) / scale - quiet
            val dark = x in 0 until qr.size && y in 0 until qr.size && qr.isDark(x, y)
            if (dark) 0 else 0xFF.toByte()
        }
        val source = object : LuminanceSource(side, side) {
            override fun getRow(y: Int, row: ByteArray?): ByteArray = pixels.copyOfRange(y * side, (y + 1) * side)
            override fun getMatrix(): ByteArray = pixels
        }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    }
}
