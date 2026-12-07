package dev.solarwallpaper.ui

import android.Manifest
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.solarwallpaper.data.SettingsRepository
import dev.solarwallpaper.data.WallpaperFolderRepository
import dev.solarwallpaper.data.WallpaperFrame
import dev.solarwallpaper.data.WallpaperSettings
import dev.solarwallpaper.render.WallpaperRenderer
import dev.solarwallpaper.service.SolarWallpaperService
import dev.solarwallpaper.solar.SolarCalculator
import dev.solarwallpaper.solar.SolarMappingMode
import dev.solarwallpaper.util.LocationHelper
import dev.solarwallpaper.worker.LocationSyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val settingsRepo = remember { SettingsRepository(context) }
    val settings by settingsRepo.settingsFlow.collectAsState(initial = WallpaperSettings())
    val snackbarHostState = remember { SnackbarHostState() }

    // Bilderliste aus dem gewählten Ordner
    var frames by remember { mutableStateOf<List<WallpaperFrame>>(emptyList()) }
    var isLoadingFolder by remember { mutableStateOf(false) }

    // 24h-Vorschau-Zustand
    val nowTime = remember { LocalTime.now() }
    var previewMinutes by remember {
        mutableFloatStateOf(nowTime.hour * 60f + nowTime.minute)
    }
    var isTimelapsePlaying by remember { mutableStateOf(false) }

    // Standort-Zustand & Berechtigungen
    var latInput by remember(settings.latitude) {
        mutableStateOf(String.format(Locale.US, "%.4f", settings.latitude))
    }
    var lonInput by remember(settings.longitude) {
        mutableStateOf(String.format(Locale.US, "%.4f", settings.longitude))
    }
    var isFetchingLocation by remember { mutableStateOf(false) }
    var hasBgLocationPermission by remember {
        mutableStateOf(LocationHelper.hasBackgroundLocationPermission(context))
    }
    var showBackgroundRationaleDialog by remember { mutableStateOf(false) }
    var pendingAutoLocationActivation by remember { mutableStateOf(false) }

    fun enableAutoLocationAndSchedule(intervalHours: Long) {
        scope.launch {
            settingsRepo.setAutoLocationEnabled(true)
            LocationSyncScheduler.schedulePeriodic(context, intervalHours)
            LocationSyncScheduler.triggerImmediateCheck(context)
            snackbarHostState.showSnackbar("Automatische Standort-Anpassung aktiv (alle $intervalHours Std. + bei Zeitzonenwechsel).")
        }
    }

    // Berechtigungsstatus aktualisieren, wenn der Nutzer aus den Android-Einstellungen zurückkehrt
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val grantedNow = LocationHelper.hasBackgroundLocationPermission(context)
                hasBgLocationPermission = grantedNow
                if (pendingAutoLocationActivation && grantedNow) {
                    pendingAutoLocationActivation = false
                    enableAutoLocationAndSchedule(settings.autoLocationIntervalHours)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Vorschau-Bitmap-Cache
    val previewFrameCache = remember {
        object : LruCache<String, Bitmap>(6) {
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
    }
    DisposableEffect(Unit) {
        onDispose { previewFrameCache.evictAll() }
    }

    LaunchedEffect(settings.folderUri) {
        previewFrameCache.evictAll()
        if (settings.folderUri == null) {
            frames = emptyList()
        } else {
            isLoadingFolder = true
            frames = WallpaperFolderRepository.listFramesFromTree(context, settings.folderUri)
            isLoadingFolder = false
        }
    }

    LaunchedEffect(isTimelapsePlaying) {
        while (isTimelapsePlaying) {
            previewMinutes = (previewMinutes + 8f) % 1440f
            delay(45L)
        }
    }

    val today = remember { LocalDate.now() }
    val zoneId = remember { ZoneId.systemDefault() }
    val snapshot = remember(
        settings.latitude,
        settings.longitude,
        settings.mappingMode,
        settings.phaseOffset,
        previewMinutes
    ) {
        SolarCalculator.calculateSnapshot(
            latitude = settings.latitude,
            longitude = settings.longitude,
            date = today,
            minuteOfDay = previewMinutes.toDouble(),
            zoneId = zoneId,
            mappingMode = settings.mappingMode,
            phaseOffset = settings.phaseOffset
        )
    }

    val blendState = remember(snapshot.normalizedPhase, frames.size, settings.crossfadeWidth) {
        SolarCalculator.computeFrameBlend(
            normalizedPhase = snapshot.normalizedPhase,
            frameCount = frames.size,
            crossfadeWidth = settings.crossfadeWidth
        )
    }

    var renderedPreview by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(
        snapshot.minuteOfDay,
        snapshot.elevationDeg,
        snapshot.normalizedPhase,
        frames,
        blendState,
        settings.parallaxEnabled
    ) {
        val previewBmp = withContext(Dispatchers.Default) {
            val w = 540
            val h = 760
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)

            if (frames.isNotEmpty()) {
                val pFrame = frames[blendState.primaryIndex]
                val pBmp = previewFrameCache.get(pFrame.uri.toString())?.takeIf { !it.isRecycled }
                    ?: WallpaperFolderRepository.decodeSampledBitmap(context, pFrame.uri, w, h)?.also {
                        previewFrameCache.put(pFrame.uri.toString(), it)
                    }

                val sBmp = if (blendState.blendAlpha > 0.005f && blendState.secondaryIndex != blendState.primaryIndex) {
                    val sFrame = frames[blendState.secondaryIndex]
                    previewFrameCache.get(sFrame.uri.toString())?.takeIf { !it.isRecycled }
                        ?: WallpaperFolderRepository.decodeSampledBitmap(context, sFrame.uri, w, h)?.also {
                            previewFrameCache.put
