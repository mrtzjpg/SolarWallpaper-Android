package dev.solarwallpaper.service

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.util.LruCache
import android.view.SurfaceHolder
import dev.solarwallpaper.data.SettingsRepository
import dev.solarwallpaper.data.WallpaperFolderRepository
import dev.solarwallpaper.data.WallpaperFrame
import dev.solarwallpaper.data.WallpaperSettings
import dev.solarwallpaper.render.ParallaxMode
import dev.solarwallpaper.render.WallpaperRenderer
import dev.solarwallpaper.solar.SolarCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Akkuschonender Android Live-Wallpaper-Service:
 * - Liest vorkomprimierte WebP-Bilder aus dem lokalen App-Cache (~20 ms Ladezeit selbst bei 40+ MB Originalen).
 * - Begrenzt den RAM-Cache sauber nach Megabyte statt Stückzahl.
 * - Unterstützt konfigurierbare Home-Position & Parallax-Richtung.
 */
class SolarWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = SolarEngine()

    inner class SolarEngine : Engine() {

        private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val settingsRepo = SettingsRepository(applicationContext)
        private val mainHandler = Handler(Looper.getMainLooper())

        private var currentSettings = WallpaperSettings()
        private var loadedFolderUri: String? = null
        private var frames: List<WallpaperFrame> = emptyList()

        private var surfaceWidth = 1080
        private var surfaceHeight = 2400
        private var hasReceivedOffset = false
        private var xOffset = 0.0f
        private var isVisibleNow = false

        // Byte-basierter RAM-Cache (max. 1/8 des App-Heaps, gekappt zwischen 16 und 64 MB)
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
                    val folderChanged = settings.folderUri != loadedFolderUri
                    currentSettings = settings
                    if (folderChanged) {
                        loadedFolderUri = settings.folderUri
                        bitmapCache.evictAll()
                        frames = WallpaperFolderRepository.listFramesFromTree(
                            applicationContext,
                            settings.folderUri
                        )
                    }
                    if (isVisibleNow) {
                        requestRender()
                    }
                }
            }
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

        private fun requestRender() {
            serviceScope.launch {
                drawFrameInternal()
            }
        }

        @Synchronized
        private fun drawFrameInternal() {
            val holder = surfaceHolder ?: return
            if (surfaceWidth <= 0 || surfaceHeight <= 0) return

            val settings = currentSettings
            val effectiveOffset = if (hasReceivedOffset) {
                xOffset
            } else {
                settings.parallaxMode.defaultHomeOffset()
            }

            val snapshot = SolarCalculator.calculateNow(
                latitude = settings.latitude,
                longitude = settings.longitude,
                mappingMode = settings.mappingMode,
                phaseOffset = settings.phaseOffset
            )

            val localFrames = frames
            var primaryBitmap: Bitmap? = null
            var secondaryBitmap: Bitmap? = null
            var blendAlpha = 0f

            if (localFrames.isNotEmpty()) {
                val blend = SolarCalculator.computeFrameBlend(
                    normalizedPhase = snapshot.normalizedPhase,
                    frameCount = localFrames.size,
                    crossfadeWidth = settings.crossfadeWidth
                )
                blendAlpha = blend.blendAlpha
                primaryBitmap = getOrLoadCachedBitmap(settings.folderUri, localFrames[blend.primaryIndex])
                if (blend.blendAlpha > 0.005f && blend.secondaryIndex != blend.primaryIndex) {
                    secondaryBitmap = getOrLoadCachedBitmap(settings.folderUri, localFrames[blend.secondaryIndex])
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

            if (canvas == null) return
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
                    // Surface wurde zwischenzeitlich geschlossen
                }
            }
        }

        private fun getOrLoadCachedBitmap(folderUri: String?, frame: WallpaperFrame): Bitmap? {
            val key = frame.cacheKey.ifBlank { frame.uri.toString() }
            bitmapCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

            val loaded = WallpaperFolderRepository.loadDisplayBitmap(
                context = applicationContext,
                folderUri = folderUri,
                frame = frame
            )
            if (loaded != null) {
                bitmapCache.put(key, loaded)
            }
            return loaded
        }
    }
}
