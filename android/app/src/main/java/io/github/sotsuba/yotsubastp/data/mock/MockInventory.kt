package io.github.sotsuba.yotsubastp.data.mock

import io.github.sotsuba.yotsubastp.model.SeatId
import io.github.sotsuba.yotsubastp.model.SeatStatus
import io.github.sotsuba.yotsubastp.model.StadiumLayout
import kotlin.random.Random

/** Deterministic fake inventory for any layout: ~25% booked, ~5% locked, rest available. */
object MockInventory {
    const val DEFAULT_SEED = 42
    private const val BOOKED_RATIO = 0.25
    private const val LOCKED_RATIO = 0.05

    operator fun invoke(layout: StadiumLayout, seed: Int = DEFAULT_SEED): Map<SeatId, SeatStatus> {
        val random = Random(seed)
        return layout.seats.associate { seat ->
            val roll = random.nextDouble()
            seat.id to when {
                roll < BOOKED_RATIO -> SeatStatus.BOOKED
                roll < BOOKED_RATIO + LOCKED_RATIO -> SeatStatus.LOCKED
                else -> SeatStatus.AVAILABLE
            }
        }
    }
}
