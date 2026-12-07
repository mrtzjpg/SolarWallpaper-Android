package dev.solarwallpaper.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import dev.solarwallpaper.solar.SolarSnapshot
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Gemeinsamer Renderer für sowohl den Live-Wallpaper-Service als auch die 24h-Vorschau in der App.
 * Unterstützt Center-Crop-Zeichnung mit Parallax und sanftem Alpha-Crossfade sowie eine
 * integrierte prozedurale Himmels-/Berglandschaft als Fallback ohne Bilderordner.
 */
object WallpaperRenderer {

    fun drawCrossfadedBitmaps(
        canvas: Canvas,
        width: Int,
        height: Int,
        primary: Bitmap,
        secondary: Bitmap?,
        blendAlpha: Float,
        xOffset: Float,
        parallaxEnabled: Boolean
    ) {
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        paint.alpha = 255
        drawCenterCropBitmap(canvas, width, height, primary, xOffset, parallaxEnabled, paint)

        val alphaInt = (blendAlpha.coerceIn(0f, 1f) * 255f).toInt()
        if (secondary != null && secondary !== primary && alphaInt > 1) {
            paint.alpha = alphaInt
            drawCenterCropBitmap(canvas, width, height, secondary, xOffset, parallaxEnabled, paint)
        }
    }

    private fun drawCenterCropBitmap(
        canvas: Canvas,
        viewWidth: Int,
        viewHeight: Int,
        bitmap: Bitmap,
        xOffset: Float,
        parallaxEnabled: Boolean,
        paint: Paint
    ) {
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val vw = viewWidth.toFloat()
        val vh = viewHeight.toFloat()
        if (bw <= 0f || bh <= 0f || vw <= 0f || vh <= 0f) return

        val baseScale = maxOf(vw / bw, vh / bh)
        // Bei aktiviertem Parallax leicht hineinzoomen, falls das Bild im Hochformat kaum horizontalen Überhang hat
        val scale = if (parallaxEnabled) {
            val minWidthForParallax = vw * 1.12f
            maxOf(baseScale, minWidthForParallax / bw)
        } else {
            baseScale
        }

        val scaledW = bw * scale
        val scaledH = bh * scale

        val extraX = (scaledW - vw).coerceAtLeast(0f)
        val clampedOffset = if (parallaxEnabled) xOffset.coerceIn(0f, 1f) else 0.5f
        val dx = -extraX * clampedOffset
        val dy = (vh - scaledH) * 0.5f

        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(bitmap, matrix, paint)
    }

    /**
     * Prozedurale Berglandschaft, die sich fließend an den berechneten Sonnenhöhenwinkel anpasst.
     * Wird automatisch genutzt, solange kein eigener Bilderordner gewählt wurde.
     */
    fun drawProceduralSolarScene(
        canvas: Canvas,
        width: Int,
        height: Int,
        snapshot: SolarSnapshot,
        xOffset: Float,
        parallaxEnabled: Boolean
    ) {
        val w = width.toFloat()
        val h = height.toFloat()
        val elev = snapshot.elevationDeg.toFloat()

        val palette = interpolatePalette(elev)

        // 1. Himmel-Gradient
        val skyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h * 0.85f,
                intArrayOf(palette.skyTop, palette.skyMid, palette.skyHorizon),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, skyPaint)

        // 2. Sterne bei Nacht & Dämmerung
        val starVisibility = ((-elev - 1.5f) / 14f).coerceIn(0f, 1f)
        if (starVisibility > 0.02f) {
            drawStars(canvas, w, h, starVisibility)
        }

        // 3. Sonne oder Mond
        val dayProgress = computeSunArcProgress(snapshot)
        val horizonY = h * 0.72f
        val arcHeight = h * 0.52f
        val shiftX = if (parallaxEnabled) (xOffset - 0.5f) * w * 0.14f else 0f

        if (elev > -6f) {
            val sunAlpha = ((elev + 6f) / 9f).coerceIn(0f, 1f)
            val sunX = w * (0.12f + 0.76f * dayProgress) - shiftX * 0.35f
            val normalizedElev = (elev / 58f).coerceIn(-0.12f, 1f)
            val sunY = horizonY - normalizedElev * arcHeight

            val glowRadius = minOf(w, h) * (0.34f + (1f - normalizedElev.coerceIn(0f, 1f)) * 0.16f)
            val glowColor = blendColor(0xFFFF9E5E.toInt(), 0xFFFFF4C2.toInt(), (elev / 25f).coerceIn(0f, 1f))

            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    sunX, sunY, glowRadius,
                    intArrayOf(
                        withAlpha(glowColor, (175 * sunAlpha).toInt()),
                        withAlpha(glowColor, (60 * sunAlpha).toInt()),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(sunX, sunY, glowRadius, glowPaint)

            val discRadius = minOf(w, h) * 0.055f
            val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(0xFFFFF8DC.toInt(), (245 * sunAlpha).toInt())
            }
            canvas.drawCircle(sunX, sunY, discRadius, discPaint)
        } else {
            val moonAlpha = ((-elev - 6f) / 10f).coerceIn(0f, 1f)
            val moonX = w * 0.74f - shiftX * 0.25f
            val moonY = h * 0.24f
            val moonRadius = minOf(w, h) * 0.042f

            val moonGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    moonX, moonY, moonRadius * 3.8f,
                    intArrayOf(withAlpha(0xFFC9DCFF.toInt(), (90 * moonAlpha).toInt()), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(moonX, moonY, moonRadius * 3.8f, moonGlow)

            val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(0xFFEAF1FF.toInt(), (230 * moonAlpha).toInt())
            }
            canvas.drawCircle(moonX, moonY, moonRadius, moonPaint)
        }

        // 4. Drei gestaffelte Bergketten mit Parallax
        drawMountainLayer(
            canvas = canvas,
            width = w,
            height = h,
            baseY = h * 0.64f,
            amplitude = h * 0.09f,
            freq1 = 1.9f,
            freq2 = 4.3f,
            phase = 0.6f,
            parallaxShift = shiftX * 0.45f,
            color = palette.mountainFar
        )
        drawMountainLayer(
            canvas = canvas,
            width = w,
            height = h,
            baseY = h * 0.73f,
            amplitude = h * 0.085f,
            freq1 = 2.4f,
            freq2 = 5.1f,
            phase = 2.1f,
            parallaxShift = shiftX * 0.85f,
            color = palette.mountainMid
        )
        drawMountainLayer(
            canvas = canvas,
            width = w,
            height = h,
            baseY = h * 0.83f,
            amplitude = h * 0.065f,
            freq1 = 1.6f,
            freq2 = 3.8f,
            phase = 4.0f,
            parallaxShift = shiftX * 1.35f,
            color = palette.mountainNear
        )
    }

    private fun computeSunArcProgress(snapshot: SolarSnapshot): Float {
        val sr = snapshot.daySummary.sunriseMinutes ?: 360.0
        val ss = snapshot.daySummary.sunsetMinutes ?: 1080.0
        val span = (ss - sr).let { if (it <= 1.0) 720.0 else it }
        return ((snapshot.minuteOfDay - sr) / span).toFloat().coerceIn(0f, 1f)
    }

    private fun drawStars(canvas: Canvas, w: Float, h: Float, visibility: Float) {
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 75) {
            // Deterministische Verteilung
            val rx = ((i * 73856093) xor (i * 19349663)).and(0x7FFF) / 32767f
            val ry = ((i * 83492791) xor (i * 297121507)).and(0x7FFF) / 32767f
            val size = 1.0f + (i % 3) * 0.75f
            val alpha = ((0.35f + 0.65f * ((i * 37) % 100) / 100f) * visibility * 255f).toInt()
            starPaint.color = Color.argb(alpha.coerceIn(0, 255), 240, 246, 255)
            canvas.drawCircle(rx * w, ry * h * 0.62f, size, starPaint)
        }
    }

    private fun drawMountainLayer(
        canvas: Canvas,
        width: Float,
        height: Float,
        baseY: Float,
        amplitude: Float,
        freq1: Float,
        freq2: Float,
        phase: Float,
        parallaxShift: Float,
        color: Int
    ) {
        val path = Path()
        val steps = 48
        path.moveTo(-width * 0.1f, height)
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = -width * 0.1f + t * width * 1.2f
            val sampleX = (x + parallaxShift) / width
            val ridge = sin(sampleX * PI * freq1 + phase).toFloat() * 0.65f +
                cos(sampleX * PI * freq2 + phase * 1.7f).toFloat() * 0.35f
            val y = baseY - ridge * amplitude
            path.lineTo(x, y)
        }
        path.lineTo(width * 1.1f, height)
        path.close()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        canvas.drawPath(path, paint)
    }

    private data class SkyPalette(
        val elevationAnchor: Float,
        val skyTop: Int,
        val skyMid: Int,
        val skyHorizon: Int,
        val mountainFar: Int,
        val mountainMid: Int,
        val mountainNear: Int
    )

    private val keyframes = listOf(
        // Tiefe Nacht
        SkyPalette(
            elevationAnchor = -18f,
            skyTop = 0xFF070B1A.toInt(),
            skyMid = 0xFF0E1730.toInt(),
            skyHorizon = 0xFF1A2748.toInt(),
            mountainFar = 0xFF131D36.toInt(),
            mountainMid = 0xFF0D1426.toInt(),
            mountainNear = 0xFF080C18.toInt()
        ),
        // Blaue Stunde
        SkyPalette(
            elevationAnchor = -6f,
            skyTop = 0xFF121D42.toInt(),
            skyMid = 0xFF33366B.toInt(),
            skyHorizon = 0xFF8C5375.toInt(),
            mountainFar = 0xFF3A355E.toInt(),
            mountainMid = 0xFF232242.toInt(),
            mountainNear = 0xFF131429.toInt()
        ),
        // Sonnenauf-/untergang
        SkyPalette(
            elevationAnchor = 0f,
            skyTop = 0xFF2B4170.toInt(),
            skyMid = 0xFF9F5B72.toInt(),
            skyHorizon = 0xFFF39C6B.toInt(),
            mountainFar = 0xFF6B4C6E.toInt(),
            mountainMid = 0xFF423152.toInt(),
            mountainNear = 0xFF231B33.toInt()
        ),
        // Goldene Stunde
        SkyPalette(
            elevationAnchor = 8f,
            skyTop = 0xFF2E6BA8.toInt(),
            skyMid = 0xFF7FA6C9.toInt(),
            skyHorizon = 0xFFF7CE8B.toInt(),
            mountainFar = 0xFF6E7D96.toInt(),
            mountainMid = 0xFF475770.toInt(),
            mountainNear = 0xFF29354A.toInt()
        ),
        // Tag / Mittag
        SkyPalette(
            elevationAnchor = 35f,
            skyTop = 0xFF1D64B5.toInt(),
            skyMid = 0xFF5FA5E3.toInt(),
            skyHorizon = 0xFFBDE0F7.toInt(),
            mountainFar = 0xFF6891B8.toInt(),
            mountainMid = 0xFF3E658C.toInt(),
            mountainNear = 0xFF213D5C.toInt()
        )
    )

    private fun interpolatePalette(elevation: Float): SkyPalette {
        if (elevation <= keyframes.first().elevationAnchor) return keyframes.first()
        if (elevation >= keyframes.last().elevationAnchor) return keyframes.last()

        for (i in 0 until keyframes.lastIndex) {
            val a = keyframes[i]
            val b = keyframes[i + 1]
            if (elevation >= a.elevationAnchor && elevation <= b.elevationAnchor) {
                val t = ((elevation - a.elevationAnchor) / (b.elevationAnchor - a.elevationAnchor))
                    .coerceIn(0f, 1f)
                return SkyPalette(
                    elevationAnchor = elevation,
                    skyTop = blendColor(a.skyTop, b.skyTop, t),
                    skyMid = blendColor(a.skyMid, b.skyMid, t),
                    skyHorizon = blendColor(a.skyHorizon, b.skyHorizon, t),
                    mountainFar = blendColor(a.mountainFar, b.mountainFar, t),
                    mountainMid = blendColor(a.mountainMid, b.mountainMid, t),
                    mountainNear = blendColor(a.mountainNear, b.mountainNear, t)
                )
            }
        }
        return keyframes.last()
    }

    private fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(c1) * inv + Color.red(c2) * ratio).toInt()
        val g = (Color.green(c1) * inv + Color.green(c2) * ratio).toInt()
        val b = (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt()
        return Color.rgb(r, g, b)
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }
}
