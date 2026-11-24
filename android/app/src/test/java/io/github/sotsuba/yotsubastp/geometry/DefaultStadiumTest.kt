package io.github.sotsuba.yotsubastp.geometry

import org.junit.Test
import org.junit.Assert.assertEquals

class DefaultStadiumTest {
    private val layout = DefaultStadium.layout()

    @Test
    fun passesValidator() = LayoutValidator.check(layout)

    @Test
    fun hasExactly200Seats() {
        assertEquals(200, layout.seats.size)
        assertEquals(4, layout.zones.size)
        assertEquals(layout.zones.map { it.id }.toSet(), layout.zoneAreas.keys)
    }

    @Test
    fun tinyLayoutHas12Seats() = assertEquals(12, TinyLayout.layout().seats.size)
}
