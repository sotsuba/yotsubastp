package io.github.sotsuba.yotsubastp.data.mock

import io.github.sotsuba.yotsubastp.fixtures.TinyLayout
import io.github.sotsuba.yotsubastp.layout.LayoutValidator
import org.junit.Assert.assertEquals
import org.junit.Test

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
