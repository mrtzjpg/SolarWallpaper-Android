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
 * Zeichnet nur bei Sichtbarkeit, bei Scroll-Parallax, bei Einstellungsänderungen
 * sowie einmal pro Minute während der Bildschirm aktiv auf dem Homescreen ist.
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
        private var xOffset = 0.5f
        private var isVisibleNow = false

        // Hält maximal 3 dekodierte Bitmaps im RAM (aktuelles + nächstes + Reserve)
        private val bitmapCache = object : LruCache<String, Bitmap>(3) {
            override fun entryRemoved(
                evicted: Boolean,
                key: String?,
                oldValue: Bitmap?,
                newValue: Bitmap?
            ) {
                if (evicted && oldValue != null && oldValue != newValue && !oldValue.isRecycled) {
                    oldValue.recycle()
                }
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
            val sizeChanged = width != surfaceWidth || height != surfaceHeight
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            if (sizeChanged) {
                bitmapCache.evictAll()
            }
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
            if (kotlin.math.abs(this.xOffset - xOffset) > 0.002f) {
                this.xOffset = xOffset
                if (isVisibleNow && currentSettings.parallaxEnabled) {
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
                primaryBitmap = getOrDecodeBitmap(localFrames[blend.primaryIndex])
                if (blend.blendAlpha > 0.005f && blend.secondaryIndex != blend.primaryIndex) {
                    secondaryBitmap = getOrDecodeBitmap(localFrames[blend.secondaryIndex])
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
                        xOffset = xOffset,
                        parallaxEnabled = settings.parallaxEnabled
                    )
                } else {
                    WallpaperRenderer.drawProceduralSolarScene(
                        canvas = canvas,
                        width = surfaceWidth,
                        height = surfaceHeight,
                        snapshot = snapshot,
                        xOffset = xOffset,
                        parallaxEnabled = settings.parallaxEnabled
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

        private fun getOrDecodeBitmap(frame: WallpaperFrame): Bitmap? {
            val key = "${frame.uri}@${surfaceWidth}x${surfaceHeight}"
            bitmapCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

            val decoded = WallpaperFolderRepository.decodeSampledBitmap(
                context = applicationContext,
                uri = frame.uri,
                reqWidth = surfaceWidth,
                reqHeight = surfaceHeight
            )
            if (decoded != null) {
                bitmapCache.put(key, decoded)
            }
            return decoded
        }
    }
}
