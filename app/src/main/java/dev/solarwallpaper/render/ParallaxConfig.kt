package dev.solarwallpaper.render

enum class ParallaxMode(val id: String) {
    HOME_LEFT("home_left"),
    HOME_CENTER("home_center"),
    HOME_RIGHT("home_right"),
    OFF("off");

    fun defaultHomeOffset(): Float = when (this) {
        HOME_LEFT -> 0.0f
        HOME_CENTER -> 0.5f
        HOME_RIGHT -> 1.0f
        OFF -> 0.5f
    }

    companion object {
        fun fromId(id: String?): ParallaxMode =
            entries.firstOrNull { it.id == id } ?: HOME_LEFT
    }
}

data class ParallaxConfig(
    val mode: ParallaxMode = ParallaxMode.HOME_LEFT,
    val homeHorizontalAnchor: Float = 0.5f,
    val strength: Float = 0.6f
) {
    fun resolveHorizontalPosition(xOffset: Float): Float {
        val anchor = homeHorizontalAnchor.coerceIn(0f, 1f)
        val offset = xOffset.coerceIn(0f, 1f)
        val clampedStrength = strength.coerceIn(0f, 1f)

        return when (mode) {
            ParallaxMode.OFF -> anchor
            ParallaxMode.HOME_LEFT -> {
                val roomRight = (1f - anchor).coerceAtLeast(0f)
                (anchor + offset * roomRight * clampedStrength).coerceIn(0f, 1f)
            }
            ParallaxMode.HOME_CENTER -> {
                val delta = (offset - 0.5f) * 2f
                val room = if (delta >= 0f) (1f - anchor) else anchor
                (anchor + delta * room * clampedStrength).coerceIn(0f, 1f)
            }
            ParallaxMode.HOME_RIGHT -> {
                val distFromRight = 1f - offset
                val roomLeft = anchor.coerceAtLeast(0f)
                (anchor - distFromRight * roomLeft * clampedStrength).coerceIn(0f, 1f)
            }
        }
    }
}
