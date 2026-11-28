package io.github.sotsuba.yotsubastp.booking

/** How the picker groups the methods (Baymard: by type), in display order. */
enum class PaymentGroup { TRANSFER, CARD, WALLET }

/** A sandbox payment method: a stable id (saved as the recent choice) and its group. Labels live in resources (T2.28.2). */
data class PaymentMethod(val id: String, val group: PaymentGroup)

/** One block of the picker: the recently used method on its own, or one group without it. */
sealed interface PaymentSection {
    val methods: List<PaymentMethod>

    data class Recent(val method: PaymentMethod) : PaymentSection {
        override val methods get() = listOf(method)
    }

    data class Group(val group: PaymentGroup, override val methods: List<PaymentMethod>) : PaymentSection
}

/** The demo's methods (sandbox only; the wallets are fictional: Ví Lá, Mây Pay, Ví Sóng). */
object PaymentMethods {
    val QR = PaymentMethod("qr", PaymentGroup.TRANSFER)
    val all = listOf(
        QR,
        PaymentMethod("atm", PaymentGroup.CARD),
        PaymentMethod("intl", PaymentGroup.CARD),
        PaymentMethod("wallet-la", PaymentGroup.WALLET),
        PaymentMethod("wallet-may", PaymentGroup.WALLET),
        PaymentMethod("wallet-song", PaymentGroup.WALLET),
    )

    /** The method with [id], or [QR] for a missing or unknown id (e.g. an id saved by an older build). */
    fun byId(id: String?): PaymentMethod = all.firstOrNull { it.id == id } ?: QR

    /**
     * "Recently used" first (only when [recentId] names a known method), then each group in order without it;
     * a group left empty is dropped.
     */
    fun sections(recentId: String?): List<PaymentSection> {
        val recent = all.firstOrNull { it.id == recentId }
        val groups = PaymentGroup.entries.mapNotNull { group ->
            all.filter { it.group == group && it != recent }.takeIf { it.isNotEmpty() }?.let { PaymentSection.Group(group, it) }
        }
        return listOfNotNull(recent?.let { PaymentSection.Recent(it) }) + groups
    }
}
