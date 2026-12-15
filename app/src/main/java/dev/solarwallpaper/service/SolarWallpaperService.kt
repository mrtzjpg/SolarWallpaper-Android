package dev.solarwallpaper.service

import android.app.WallpaperColors
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.util.LruCache
import android.view.SurfaceHolder
import androidx.annotation.RequiresApi
import dev.solarwallpaper.data.SavedTheme
import dev.solarwallpaper.data.SettingsRepository
import dev.solarwallpaper.data.WallpaperSettings
import dev.solarwallpaper.data.WallpaperThemeRepository
import dev.solarwallpaper.render.ParallaxMode
import dev.solarwallpaper.render.WallpaperRenderer
import dev.solarwallpaper.solar.SolarCalculator
import dev.solarwallpaper.solar.SolarSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Battery-friendly Live Wallpaper Service:
 * - Instant switching between up to 5 cached WebP themes (folder or .ddw/.zip)
 * - Byte-bounded RAM cache
 * - Dynamic Material You (Android 12+) color extraction via onComputeColors() + notifyColorsChanged()
 */
class SolarWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = SolarEngine()

    inner class SolarEngine : Engine() {

        private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val settingsRepo = SettingsRepository(applicationContext)
        private val mainHandler = Handler(Looper.getMainLooper())

        private var currentSettings = WallpaperSettings()
        private var lastActiveThemeId: String? = null

        private var surfaceWidth = 1080
        private var surfaceHeight = 2400
        private var hasReceivedOffset = false
        private var xOffset = 0.0f
        private var isVisibleNow = false

        // Material You color state (stored as Any? to stay 100% safe on API 26 verification)
        @Volatile
        private var cachedWallpaperColorsObj: Any? = null
        private var lastColorKey: String? = null
        private var lastColorNotifyMs: Long = 0L

        private val maxCacheKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L)
            .toInt()
            .coerceIn(16_384, 65_536)

        private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheKb) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }

        private val periodicRedrawRunnable = object : Runnable {
            override fun run() {
                if (isVisibleNow) {
                    requestRender()
                    mainHandler.postDelayed(this, 60_000L)
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(true)

            serviceScope.launch {
                settingsRepo.settingsFlow.collectLatest { settings ->
                    val themeChanged = settings.activeThemeId != lastActiveThemeId
                    val colorsTurnedOn = settings.materialYouColorsEnabled && !currentSettings.materialYouColorsEnabled
                    currentSettings = settings
                    if (themeChanged) {
                        lastActiveThemeId = settings.activeThemeId
                        bitmapCache.evictAll()
                    }
                    if (themeChanged || colorsTurnedOn) {
                        lastColorKey = null
                    }
                    if (isVisibleNow || themeChanged || colorsTurnedOn) {
                        requestRender(forceColorUpdate = themeChanged || colorsTurnedOn)
                    }
                }
            }
        }

        @RequiresApi(Build.VERSION_CODES.O_MR1)
        override fun onComputeColors(): WallpaperColors? {
            return cachedWallpaperColorsObj as? WallpaperColors
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            requestRender()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            isVisibleNow = visible
            mainHandler.removeCallbacks(periodicRedrawRunnable)
            if (visible) {
                requestRender()
                mainHandler.postDelayed(periodicRedrawRunnable, 60_000L)
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int
        ) {
            super.onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset)
            val changed = !hasReceivedOffset || kotlin.math.abs(this.xOffset - xOffset) > 0.002f
            hasReceivedOffset = true
            if (changed) {
                this.xOffset = xOffset
                if (isVisibleNow && currentSettings.parallaxMode != ParallaxMode.OFF) {
                    requestRender()
                }
            }
        }

        override fun onDestroy() {
            mainHandler.removeCallbacks(periodicRedrawRunnable)
            serviceScope.cancel()
            bitmapCache.evictAll()
            super.onDestroy()
        }

        private fun requestRender(forceColorUpdate: Boolean = false) {
            serviceScope.launch {
                drawFrameInternal(forceColorUpdate)
            }
        }

        @Synchronized
        private fun drawFrameInternal(forceColorUpdate: Boolean) {
            val holder = surfaceHolder ?: return
            if (surfaceWidth <= 0 || surfaceHeight <= 0) return

            val settings = currentSettings
            val activeTheme = settings.activeTheme
            val effectiveOffset = if (hasReceivedOffset) {
                xOffset
            } else {
                settings.parallaxMode.defaultHomeOffset()
            }

            val snapshot = SolarCalculator.calculateNow(
                latitude = settings.latitude,
                longitude = settings.longitude,
                mappingMode = settings.mappingMode,
                phaseOffset = settings.phaseOffset,
                ddwPhases = activeTheme?.ddwPhases
            )

            var primaryBitmap: Bitmap? = null
            var secondaryBitmap: Bitmap? = null
            var blendAlpha = 0f
            var activeFrameIndex = -1

            if (activeTheme != null && activeTheme.frameCount > 0) {
                val blend = SolarCalculator.computeFrameBlend(
                    normalizedPhase = snapshot.normalizedPhase,
                    frameCount = activeTheme.frameCount,
                    crossfadeWidth = settings.crossfadeWidth
                )
                activeFrameIndex = blend.primaryIndex
                blendAlpha = blend.blendAlpha
                primaryBitmap = getOrLoadCachedBitmap(activeTheme.id, blend.primaryIndex)
                if (blend.blendAlpha > 0.005f && blend.secondaryIndex != blend.primaryIndex) {
                    secondaryBitmap = getOrLoadCachedBitmap(activeTheme.id, blend.secondaryIndex)
                }
            }

            val canvas = try {
                holder.lockHardwareCanvas()
            } catch (_: Exception) {
                try {
                    holder.lockCanvas()
                } catch (_: Exception) {
                    null
                }
            }

            if (canvas != null) {
                try {
                    if (primaryBitmap != null && !primaryBitmap.isRecycled) {
                        val safeSecondary = secondaryBitmap?.takeIf { !it.isRecycled }
                        WallpaperRenderer.drawCrossfadedBitmaps(
                            canvas = canvas,
                            width = surfaceWidth,
                            height = surfaceHeight,
                            primary = primaryBitmap,
                            secondary = safeSecondary,
                            blendAlpha = blendAlpha,
                            xOffset = effectiveOffset,
                            parallaxConfig = settings.parallaxConfig
                        )
                    } else {
                        WallpaperRenderer.drawProceduralSolarScene(
                            canvas = canvas,
                            width = surfaceWidth,
                            height = surfaceHeight,
                            snapshot = snapshot,
                            xOffset = effectiveOffset,
                            parallaxConfig = settings.parallaxConfig
                        )
                    }
                } finally {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (_: Exception) {
                        // Surface closed
                    }
                }
            }

            // Material You dynamic colors update (API 27+ / Android 12+ Monet)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && settings.materialYouColorsEnabled) {
                maybeNotifyMaterialYouColors(
                    activeTheme = activeTheme,
                    activeFrameIndex = activeFrameIndex,
                    snapshot = snapshot,
                    settings = settings,
                    forceUpdate = forceColorUpdate
                )
            }
        }

        @RequiresApi(Build.VERSION_CODES.O_MR1)
        private fun maybeNotifyMaterialYouColors(
            activeTheme: SavedTheme?,
            activeFrameIndex: Int,
            snapshot: SolarSnapshot,
            settings: WallpaperSettings,
            forceUpdate: Boolean
        ) {
            val colorKey = if (activeTheme != null && activeFrameIndex >= 0) {
                "theme:${activeTheme.id}:$activeFrameIndex"
            } else {
                "procedural:${snapshot.phaseKind.name}"
            }

            val nowMs = System.currentTimeMillis()
            val keyChanged = colorKey != lastColorKey
            val throttleElapsed = (nowMs - lastColorNotifyMs) >= COLOR_UPDATE_MIN_INTERVAL_MS

            if (!forceUpdate && (!keyChanged || (lastColorKey != null && !throttleElapsed))) {
                return
            }

            val computedColors = try {
                if (activeTheme != null && activeFrameIndex >= 0) {
                    val sample = WallpaperThemeRepository.loadPreviewBitmap(
                        applicationContext,
                        activeTheme.id,
                        activeFrameIndex
                    )
                    if (sample != null) {
                        try {
                            WallpaperColors.fromBitmap(sample)
                        } finally {
                            if (!sample.isRecycled) sample.recycle()
                        }
                    } else null
                } else {
                    val tiny = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
                    try {
                        val c = Canvas(tiny)
                        WallpaperRenderer.drawProceduralSolarScene(
                            canvas = c,
                            width = 128,
                            height = 128,
                            snapshot = snapshot,
                            xOffset = settings.parallaxMode.defaultHomeOffset(),
                            parallaxConfig = settings.parallaxConfig
                        )
                        WallpaperColors.fromBitmap(tiny)
                    } finally {
                        if (!tiny.isRecycled) tiny.recycle()
                    }
                }
            } catch (_: Throwable) {
                null
            }

            if (computedColors != null) {
                cachedWallpaperColorsObj = computedColors
                lastColorKey = colorKey
                lastColorNotifyMs = nowMs
                mainHandler.post {
                    try {
                        notifyColorsChanged()
                    } catch (_: Exception) {
                        // Engine already destroyed
                    }
                }
            }
        }

        private fun getOrLoadCachedBitmap(themeId: String, frameIndex: Int): Bitmap? {
            val key = "$themeId#$frameIndex"
            bitmapCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

            val loaded = WallpaperThemeRepository.loadDisplayBitmap(
                context = applicationContext,
                themeId = themeId,
                frameIndex = frameIndex
            )
            if (loaded != null) {
                bitmapCache.put(key, loaded)
            }
            return loaded
        }
    }

    companion object {
        private const val COLOR_UPDATE_MIN_INTERVAL_MS = 5 * 60 * 1000L
    }
}
