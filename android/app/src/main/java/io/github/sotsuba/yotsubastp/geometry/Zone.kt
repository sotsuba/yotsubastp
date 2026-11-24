package io.github.sotsuba.yotsubastp.geometry

typealias ZoneId = String

/** Small fixed set the renderer styles (tint). A new venue adds zones, not categories. */
enum class ZoneCategory { STANDARD, VIP, STANDING }

data class Zone(val id: ZoneId, val name: String, val category: ZoneCategory)
