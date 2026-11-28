package io.github.sotsuba.yotsubastp.booking

import io.github.sotsuba.yotsubastp.booking.PaymentGroup.CARD
import io.github.sotsuba.yotsubastp.booking.PaymentGroup.TRANSFER
import io.github.sotsuba.yotsubastp.booking.PaymentGroup.WALLET
import org.junit.Assert.assertEquals
import org.junit.Test

class PaymentMethodsTest {
    private fun ids(sections: List<PaymentSection>) = sections.map { it.methods.map(PaymentMethod::id) }
    private fun kinds(sections: List<PaymentSection>) =
        sections.map { if (it is PaymentSection.Group) it.group.name else "RECENT" }

    @Test fun `without a recent id the groups come in order`() {
        val sections = PaymentMethods.sections(null)
        assertEquals(listOf("TRANSFER", "CARD", "WALLET"), kinds(sections))
        assertEquals(listOf(listOf("qr"), listOf("atm", "intl"), listOf("wallet-la", "wallet-may", "wallet-song")), ids(sections))
    }

    @Test fun `the recent method comes first and leaves its group`() {
        val sections = PaymentMethods.sections("wallet-may")
        assertEquals(listOf("RECENT", "TRANSFER", "CARD", "WALLET"), kinds(sections))
        assertEquals(listOf("wallet-may"), sections.first().methods.map(PaymentMethod::id))
        assertEquals(listOf("wallet-la", "wallet-song"), sections.last().methods.map(PaymentMethod::id))
        assertEquals(6, sections.sumOf { it.methods.size })
    }

    @Test fun `a group emptied by the recent method is dropped`() {
        assertEquals(listOf("RECENT", "CARD", "WALLET"), kinds(PaymentMethods.sections("qr")))
    }

    @Test fun `an unknown recent id is ignored`() {
        assertEquals(PaymentMethods.sections(null), PaymentMethods.sections("visa"))
    }

    @Test fun `byId finds a method and falls back to qr`() {
        assertEquals(PaymentMethod("intl", CARD), PaymentMethods.byId("intl"))
        assertEquals(PaymentMethod("qr", TRANSFER), PaymentMethods.byId("CARD")) // old PayMethod value
        assertEquals(PaymentMethods.QR, PaymentMethods.byId(null))
        assertEquals(WALLET, PaymentMethods.byId("wallet-song").group)
    }
}
