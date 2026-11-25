package io.github.sotsuba.yotsubastp.selection

/** Inclusive price interval in VND. */
data class PriceRange(val minVnd: Int, val maxVnd: Int) {
    init {
        require(minVnd <= maxVnd) { "Invalid price range: $minVnd..$maxVnd" }
    }

    operator fun contains(priceVnd: Int) = priceVnd in minVnd..maxVnd

    fun covers(other: PriceRange) = minVnd <= other.minVnd && maxVnd >= other.maxVnd

    companion object {
        /** Slider step; slider bounds are multiples of it. */
        const val STEP_VND = 50_000

        /**
         * Smallest range of multiples of [STEP_VND] that holds every price, at least one step wide (a slider needs
         * from < to). Null when there are no prices.
         */
        fun enclosing(prices: Collection<Int>): PriceRange? {
            val lo = prices.minOrNull() ?: return null
            val hi = prices.maxOrNull() ?: return null
            val from = lo / STEP_VND * STEP_VND
            val to = maxOf((hi + STEP_VND - 1) / STEP_VND * STEP_VND, from + STEP_VND)
            return PriceRange(from, to)
        }
    }
}
