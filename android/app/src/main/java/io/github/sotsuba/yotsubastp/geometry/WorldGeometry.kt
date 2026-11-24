package io.github.sotsuba.yotsubastp.geometry

data class WorldPoint(val x: Float, val y: Float)

data class WorldRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(right >= left && bottom >= top) { "Invalid rect: $left,$top,$right,$bottom" }
    }

    val width: Float get() = right - left
    val height: Float get() = bottom - top
}
