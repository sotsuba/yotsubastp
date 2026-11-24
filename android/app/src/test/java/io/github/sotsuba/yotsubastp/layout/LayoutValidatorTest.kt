package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.fixtures.TinyLayout
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import io.github.sotsuba.yotsubastp.model.WorldRect
import org.junit.Assert.assertThrows
import org.junit.Test

class LayoutValidatorTest {
    private val base = TinyLayout.layout()

    private fun assertRejected(layout: StadiumLayout) {
        assertThrows(IllegalArgumentException::class.java) { LayoutValidator.check(layout) }
    }

    @Test
    fun rejectsDuplicateSeatId() {
        val seats = base.seats.toMutableList().also { it[1] = it[1].copy(id = it[0].id) }
        assertRejected(base.copy(seats = seats))
    }

    @Test
    fun rejectsUnknownZone() {
        val seats = base.seats.toMutableList().also { it[0] = it[0].copy(zoneId = "nope") }
        assertRejected(base.copy(seats = seats))
    }

    @Test
    fun rejectsOverlappingSeats() {
        val a = base.seats[0]
        val b = base.seats[1].copy(bounds = WorldRect(a.bounds.left + 5f, a.bounds.top, a.bounds.right + 5f, a.bounds.bottom))
        assertRejected(base.copy(seats = listOf(a, b)))
    }

    @Test
    fun rejectsSeatOutsideWorld() {
        val seats = base.seats.toMutableList().also { it[0] = it[0].copy(bounds = WorldRect(290f, 10f, 320f, 40f)) }
        assertRejected(base.copy(seats = seats))
    }

    @Test
    fun acceptsTinyLayout() = LayoutValidator.check(base)
}
