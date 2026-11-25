package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.fixtures.TestCatalog
import io.github.sotsuba.yotsubastp.model.SectionOutline
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SectionHitTesterTest {
    private val layout = TestCatalog.featured().layout
    private val tester = SectionHitTester(layout)

    @Test fun everySeatCenterIsInsideItsOwnSection() {
        for (seat in layout.seats) {
            val c = WorldPoint((seat.bounds.left + seat.bounds.right) / 2f, (seat.bounds.top + seat.bounds.bottom) / 2f)
            val section = tester.sectionAt(c)
            assertTrue("${seat.id} not in ${section?.id}", section != null && seat.id.startsWith(section.id + "-"))
        }
    }

    @Test fun stageAndFarOutsideAreNoSection() {
        val stage = layout.stage!!.rect
        assertNull(tester.sectionAt(WorldPoint((stage.left + stage.right) / 2, (stage.top + stage.bottom) / 2)))
        assertNull(tester.sectionAt(WorldPoint(-500f, -500f)))
    }

    @Test fun boundsHoldEverySeatOfTheSection() {
        for (section in layout.sections) {
            val b = SectionShapes.bounds(section.outline)
            for (seat in layout.seats.filter { it.id.startsWith(section.id + "-") }) {
                assertTrue("${seat.id} outside bounds of ${section.id}", seat.bounds.left >= b.left - 0.5f && seat.bounds.right <= b.right + 0.5f)
                assertTrue(seat.bounds.top >= b.top - 0.5f && seat.bounds.bottom <= b.bottom + 0.5f)
            }
        }
    }

    @Test fun arcBandChecksRadiusAndAngle() {
        val band = SectionOutline.ArcBand(WorldPoint(0f, 0f), -10f, 10f, 100f, 150f)
        fun at(deg: Double, r: Double) = WorldPoint((r * Math.sin(Math.toRadians(deg))).toFloat(), (r * Math.cos(Math.toRadians(deg))).toFloat())
        assertTrue(SectionShapes.contains(band, at(0.0, 120.0)))
        assertTrue(SectionShapes.contains(band, at(-9.0, 101.0)))
        assertFalse(SectionShapes.contains(band, at(0.0, 90.0)))
        assertFalse(SectionShapes.contains(band, at(0.0, 160.0)))
        assertFalse(SectionShapes.contains(band, at(12.0, 120.0)))
        assertFalse(SectionShapes.contains(band, at(180.0, 120.0)))
    }

    @Test fun arcBandAcrossTheAngleWrapStillWorks() {
        val band = SectionOutline.ArcBand(WorldPoint(0f, 0f), 170f, 190f, 100f, 150f) // straddles 180 (straight up)
        assertTrue(SectionShapes.contains(band, WorldPoint(0f, -120f)))
        assertFalse(SectionShapes.contains(band, WorldPoint(0f, 120f)))
    }

    @Test fun roundedRectIsItsRect() {
        val r = SectionOutline.RoundedRect(WorldRect(10f, 10f, 20f, 30f), 4f)
        assertTrue(SectionShapes.contains(r, WorldPoint(15f, 20f)))
        assertFalse(SectionShapes.contains(r, WorldPoint(25f, 20f)))
        assertEquals(WorldRect(10f, 10f, 20f, 30f), SectionShapes.bounds(r))
    }
}
