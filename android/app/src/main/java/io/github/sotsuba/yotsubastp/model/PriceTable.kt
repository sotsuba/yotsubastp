package io.github.sotsuba.yotsubastp.model

/** Ticket price in VND by zone category (demo values, PROJECT_CONTEXT.md). */
object PriceTable {
    fun priceVnd(category: ZoneCategory): Int = when (category) {
        ZoneCategory.STANDARD -> 300_000
        ZoneCategory.VIP -> 1_000_000
        ZoneCategory.STANDING -> 150_000
    }
}
