package io.github.sotsuba.yotsubastp.alerts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsTest {
    private class MemoryMarks : AlertMarks {
        val keys = HashSet<String>()
        override fun has(key: String) = key in keys
        override fun add(key: String) {
            keys += key
        }
        override fun clear() = keys.clear()
    }

    @Test
    fun `an alert fires once when its state is reached, never before`() {
        val alerts = Alerts(MemoryMarks())
        assertFalse(alerts.shouldFire(AlertKind.TURN, "ev-a@1000", inState = false)) // still waiting
        assertTrue(alerts.shouldFire(AlertKind.TURN, "ev-a@1000", inState = true)) // the turn
        assertFalse(alerts.shouldFire(AlertKind.TURN, "ev-a@1000", inState = true)) // next tick
    }

    @Test
    fun `rotation or a new screen with the same marks does not fire again`() {
        val marks = MemoryMarks()
        assertTrue(Alerts(marks).shouldFire(AlertKind.TURN, "ev-a@1000", inState = true))
        assertFalse(Alerts(marks).shouldFire(AlertKind.TURN, "ev-a@1000", inState = true))
    }

    @Test
    fun `a new subject or another kind fires on its own`() {
        val alerts = Alerts(MemoryMarks())
        assertTrue(alerts.shouldFire(AlertKind.TURN, "ev-a@1000", inState = true))
        assertTrue(alerts.shouldFire(AlertKind.TURN, "ev-a@2000", inState = true)) // a new place after a new draw
        assertTrue(alerts.shouldFire(AlertKind.HOLD_LAST_MINUTE, "ev-a@1000", inState = true))
    }
}
