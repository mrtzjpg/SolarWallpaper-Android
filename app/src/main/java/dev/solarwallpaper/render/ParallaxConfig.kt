package dev.solarwallpaper.render

enum class ParallaxMode(val id: String, val label: String, val description: String) {
    HOME_LEFT(
        id = "home_left",
        label = "Home links →",
        description = "Homebildschirm ist ganz links (Standard bei Pixel/Android): Zeigt dort deinen gewählten Bildausschnitt und schwenkt beim Wischen nach rechts."
    ),
    HOME_CENTER(
        id = "home_center",
        label = "← Home mittig →",
        description = "Homebildschirm liegt in der Mitte: Zeigt dort deinen Bildausschnitt und schwenkt nach links und rechts."
    ),
    HOME_RIGHT(
        id = "home_right",
        label = "← Home rechts",
        description = "Homebildschirm liegt ganz rechts: Zeigt dort deinen Bildausschnitt und schwenkt beim Wischen nach links."
    ),
    OFF(
        id = "off",
        label = "Aus (Fixiert)",
        description = "Kein Parallax-Effekt – das Hintergrundbild bleibt dauerhaft exakt auf dem gewählten Bildausschnitt."
    );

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
    /**
     * Wandelt den Launcher-Scrollwert xOffset (0..1) in die horizontale Zielposition (0..1)
     * innerhalb des Bildes um: 0 = linker Bildrand, 0.5 = exakte Bildmitte, 1 = rechter Bildrand.
     */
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
                val delta = (offset - 0.5f) * 2f // -1..+1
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
