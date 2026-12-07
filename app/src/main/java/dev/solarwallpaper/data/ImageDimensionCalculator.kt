package dev.solarwallpaper.data

import kotlin.math.roundToInt

data class TargetDimensions(
    val width: Int,
    val height: Int
)

/**
 * Berechnet sichere Zielauflösungen für den internen WebP-Cache, sodass selbst 40+ MB
 * 5K/6K-PNGs (z. B. 6016x6016) ohne Qualitätsverlust auf dem Display dargestellt werden,
 * das Seitenverhältnis für Parallax/Ausschnitt voll erhalten bleibt und das Android-GPU-Limit
 * (4096 px) niemals überschritten wird.
 */
object ImageDimensionCalculator {

    const val MAX_GPU_SAFE_EDGE = 3840
    const val PREVIEW_TARGET_HEIGHT = 640
    const val PREVIEW_MAX_EDGE = 1080

    fun computeDisplayTarget(
        srcWidth: Int,
        srcHeight: Int,
        screenMaxEdge: Int
    ): TargetDimensions {
        if (srcWidth <= 0 || srcHeight <= 0) return TargetDimensions(1080, 1920)
        val desiredHeight = screenMaxEdge.coerceIn(1920, 2880)

        // Ausgangspunkt: auf Bildschirmhöhe skalieren (niemals hochskalieren)
        var scale = if (srcHeight > desiredHeight) {
            desiredHeight.toDouble() / srcHeight.toDouble()
        } else {
            1.0
        }

        // Sicherstellen, dass weder Breite noch Höhe das GPU-Limit (3840 px) sprengen
        val maxAfterScale = maxOf(srcWidth * scale, srcHeight * scale)
        if (maxAfterScale > MAX_GPU_SAFE_EDGE) {
            scale *= MAX_GPU_SAFE_EDGE.toDouble() / maxAfterScale
        }

        val outW = (srcWidth * scale).roundToInt().coerceAtLeast(1)
        val outH = (srcHeight * scale).roundToInt().coerceAtLeast(1)
        return TargetDimensions(outW, outH)
    }

    fun computePreviewTarget(
        srcWidth: Int,
        srcHeight: Int
    ): TargetDimensions {
        if (srcWidth <= 0 || srcHeight <= 0) return TargetDimensions(540, 640)

        var scale = if (srcHeight > PREVIEW_TARGET_HEIGHT) {
            PREVIEW_TARGET_HEIGHT.toDouble() / srcHeight.toDouble()
        } else {
            1.0
        }

        val maxAfterScale = maxOf(srcWidth * scale, srcHeight * scale)
        if (maxAfterScale > PREVIEW_MAX_EDGE) {
            scale *= PREVIEW_MAX_EDGE.toDouble() / maxAfterScale
        }

        val outW = (srcWidth * scale).roundToInt().coerceAtLeast(1)
        val outH = (srcHeight * scale).roundToInt().coerceAtLeast(1)
        return TargetDimensions(outW, outH)
    }
}
