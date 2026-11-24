package io.github.sotsuba.yotsubastp.layout

import io.github.sotsuba.yotsubastp.model.Seat
import io.github.sotsuba.yotsubastp.model.WorldPoint
import io.github.sotsuba.yotsubastp.model.WorldRect
import io.github.sotsuba.yotsubastp.model.Zone

/** Spec of a rectangular block of seats. Seats are numbered row-major from 1: label = "$labelPrefix-$n". */
data class GridStand(
    val zone: Zone,
    val origin: WorldPoint,
    val cols: Int,
    val rows: Int,
    val pitch: Float,
    val seatSize: Float,
    val labelPrefix: String,
) {
    init {
        require(cols > 0 && rows > 0) { "cols and rows must be positive" }
        require(seatSize > 0f && pitch >= seatSize) { "pitch must be >= seatSize > 0" }
    }

    /** Bounding rect of all seats in this stand. */
    val area: WorldRect
        get() = WorldRect(
            origin.x,
            origin.y,
            origin.x + (cols - 1) * pitch + seatSize,
            origin.y + (rows - 1) * pitch + seatSize,
        )
}

fun buildStand(spec: GridStand): List<Seat> = buildList(spec.cols * spec.rows) {
    for (row in 0 until spec.rows) {
        for (col in 0 until spec.cols) {
            val label = "${spec.labelPrefix}-${row * spec.cols + col + 1}"
            val left = spec.origin.x + col * spec.pitch
            val top = spec.origin.y + row * spec.pitch
            add(Seat(label, label, spec.zone.id, WorldRect(left, top, left + spec.seatSize, top + spec.seatSize)))
        }
    }
}
