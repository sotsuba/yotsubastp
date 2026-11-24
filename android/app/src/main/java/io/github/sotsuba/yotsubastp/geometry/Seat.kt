package io.github.sotsuba.yotsubastp.geometry

typealias SeatId = String

data class Seat(val id: SeatId, val label: String, val zoneId: ZoneId, val bounds: WorldRect)
