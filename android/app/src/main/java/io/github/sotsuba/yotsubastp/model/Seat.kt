package io.github.sotsuba.yotsubastp.model

typealias SeatId = String

/** How a seat is drawn and hit-tested. [bounds] is always the seat's bounding box; a circle fills it (square bounds). */
enum class SeatShape { RECT, CIRCLE }

data class Seat(
    val id: SeatId,
    val label: String,
    val zoneId: ZoneId,
    val bounds: WorldRect,
    val shape: SeatShape = SeatShape.RECT,
)
