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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.solarwallpaper.R
import dev.solarwallpaper.data.LocationSource
import dev.solarwallpaper.data.SavedThemeSerializer
import dev.solarwallpaper.data.SettingsRepository
import dev.solarwallpaper.data.ThemeSourceType
import dev.solarwallpaper.data.WallpaperSettings
import dev.solarwallpaper.data.WallpaperThemeRepository
import dev.solarwallpaper.render.ParallaxMode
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
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val settingsRepo = remember { SettingsRepository(context) }
    val settings by settingsRepo.settingsFlow.collectAsState(initial = WallpaperSettings())
    val snackbarHostState = remember { SnackbarHostState() }

    val activeTheme = settings.activeTheme
    val canAddMoreThemes = settings.savedThemes.size < SavedThemeSerializer.MAX_SAVED_THEMES

    // Import progress state
    var isImporting by remember { mutableStateOf(false) }
    var importProgressDone by remember { mutableIntStateOf(0) }
    var importProgressTotal by remember { mutableIntStateOf(0) }

    // 24h preview & swipe test state
    val nowTime = remember { LocalTime.now() }
    var previewMinutes by remember { mutableFloatStateOf(nowTime.hour * 60f + nowTime.minute) }
    var isTimelapsePlaying by remember { mutableStateOf(false) }
    var previewSwipeOffset by remember(settings.parallaxMode) {
        mutableFloatStateOf(settings.parallaxMode.defaultHomeOffset())
    }

    // Location & permission state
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
            snackbarHostState.showSnackbar(
                context.getString(R.string.msg_auto_location_enabled, intervalHours)
            )
        }
    }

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

    // Byte-bounded RAM cache for smooth 24h slider scrubbing
    val previewFrameCache = remember {
        object : LruCache<String, Bitmap>(24_576) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { previewFrameCache.evictAll() }
    }

    LaunchedEffect(activeTheme?.id) {
        previewFrameCache.evictAll()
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
        activeTheme?.ddwPhases,
        previewMinutes
    ) {
        SolarCalculator.calculateSnapshot(
            latitude = settings.latitude,
            longitude = settings.longitude,
            date = today,
            minuteOfDay = previewMinutes.toDouble(),
            zoneId = zoneId,
            mappingMode = settings.mappingMode,
            phaseOffset = settings.phaseOffset,
            ddwPhases = activeTheme?.ddwPhases
        )
    }

    val frameCount = activeTheme?.frameCount ?: 0
    val blendState = remember(snapshot.normalizedPhase, frameCount, settings.crossfadeWidth) {
        SolarCalculator.computeFrameBlend(
            normalizedPhase = snapshot.normalizedPhase,
            frameCount = frameCount,
            crossfadeWidth = settings.crossfadeWidth
        )
    }

    var renderedPreview by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(
        snapshot.minuteOfDay,
        snapshot.elevationDeg,
        snapshot.normalizedPhase,
        activeTheme?.id,
        blendState,
        settings.parallaxConfig,
        previewSwipeOffset
    ) {
        val previewBmp = withContext(Dispatchers.Default) {
            val w = 540
            val h = 760
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)

            if (activeTheme != null && activeTheme.frameCount > 0) {
                val pKey = "${activeTheme.id}#${blendState.primaryIndex}"
                val pBmp = previewFrameCache.get(pKey)?.takeIf { !it.isRecycled }
                    ?: WallpaperThemeRepository.loadPreviewBitmap(context, activeTheme.id, blendState.primaryIndex)?.also {
                        previewFrameCache.put(pKey, it)
                    }

                val sBmp = if (blendState.blendAlpha > 0.005f && blendState.secondaryIndex != blendState.primaryIndex) {
                    val sKey = "${activeTheme.id}#${blendState.secondaryIndex}"
                    previewFrameCache.get(sKey)?.takeIf { !it.isRecycled }
                        ?: WallpaperThemeRepository.loadPreviewBitmap(context, activeTheme.id, blendState.secondaryIndex)?.also {
                            previewFrameCache.put(sKey, it)
                        }
                } else null

                if (pBmp != null) {
                    WallpaperRenderer.drawCrossfadedBitmaps(
                        canvas = canvas,
                        width = w,
                        height = h,
                        primary = pBmp,
                        secondary = sBmp,
                        blendAlpha = blendState.blendAlpha,
                        xOffset = previewSwipeOffset,
                        parallaxConfig = settings.parallaxConfig
                    )
                } else {
                    WallpaperRenderer.drawProceduralSolarScene(
                        canvas = canvas,
                        width = w,
                        height = h,
                        snapshot = snapshot,
                        xOffset = previewSwipeOffset,
                        parallaxConfig = settings.parallaxConfig
                    )
                }
            } else {
                WallpaperRenderer.drawProceduralSolarScene(
                    canvas = canvas,
                    width = w,
                    height = h,
                    snapshot = snapshot,
                    xOffset = previewSwipeOffset,
                    parallaxConfig = settings.parallaxConfig
                )
            }
            out
        }
        renderedPreview = previewBmp.asImageBitmap()
    }

    // Folder picker (SAF)
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            if (!canAddMoreThemes) {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.themes_limit_reached, SavedThemeSerializer.MAX_SAVED_THEMES)
                    )
                }
                return@rememberLauncherForActivityResult
            }
            scope.launch {
                isImporting = true
                importProgressDone = 0
                importProgressTotal = 0
                val imported = try {
                    WallpaperThemeRepository.importFromFolder(context, uri) { done, total ->
                        importProgressDone = done
                        importProgressTotal = total
                    }
                } catch (_: Exception) {
                    null
                }
                isImporting = false
                if (imported != null) {
                    settingsRepo.addThemeAndActivate(imported)
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.themes_import_success, imported.name, imported.frameCount)
                    )
                } else {
                    snackbarHostState.showSnackbar(context.getString(R.string.themes_import_empty))
                }
            }
        }
    }

    // .ddw / .zip archive picker
    val archivePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            if (!canAddMoreThemes) {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.themes_limit_reached, SavedThemeSerializer.MAX_SAVED_THEMES)
                    )
                }
                return@rememberLauncherForActivityResult
            }
            scope.launch {
                isImporting = true
                importProgressDone = 0
                importProgressTotal = 0
                val imported = try {
                    WallpaperThemeRepository.importFromArchive(context, uri) { done, total ->
                        importProgressDone = done
                        importProgressTotal = total
                    }
                } catch (_: Exception) {
                    null
                }
                isImporting = false
                if (imported != null) {
                    settingsRepo.addThemeAndActivate(imported)
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.themes_import_success, imported.name, imported.frameCount)
                    )
                } else {
                    snackbarHostState.showSnackbar(context.getString(R.string.themes_import_error))
                }
            }
        }
    }

    // Location fetch
    fun triggerLocationFetch() {
        scope.launch {
            isFetchingLocation = true
            val coords = LocationHelper.fetchCoarseLocation(context)
            isFetchingLocation = false
            if (coords != null) {
                settingsRepo.setLocation(
                    latitude = coords.latitude,
                    longitude = coords.longitude,
                    source = LocationSource.GPS,
                    checkedAtMs = System.currentTimeMillis()
                )
                val formatted = String.format(Locale.US, "%.4f, %.4f", coords.latitude, coords.longitude)
                snackbarHostState.showSnackbar(context.getString(R.string.msg_location_updated, formatted))
            } else {
                snackbarHostState.showSnackbar(context.getString(R.string.msg_location_failed))
            }
        }
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasBgLocationPermission = granted || LocationHelper.hasBackgroundLocationPermission(context)
        if (hasBgLocationPermission) {
            pendingAutoLocationActivation = false
            enableAutoLocationAndSchedule(settings.autoLocationIntervalHours)
        } else {
            pendingAutoLocationActivation = false
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.msg_bg_permission_needed))
            }
        }
    }

    val foregroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingAutoLocationActivation) {
                if (LocationHelper.hasBackgroundLocationPermission(context)) {
                    hasBgLocationPermission = true
                    pendingAutoLocationActivation = false
                    enableAutoLocationAndSchedule(settings.autoLocationIntervalHours)
                } else {
                    showBackgroundRationaleDialog = true
                }
            } else {
                triggerLocationFetch()
            }
        } else {
            pendingAutoLocationActivation = false
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.msg_location_denied))
            }
        }
    }

    if (showBackgroundRationaleDialog) {
        AlertDialog(
            onDismissRequest = {
                showBackgroundRationaleDialog = false
                pendingAutoLocationActivation = false
            },
            title = { Text(stringResource(R.string.dialog_bg_title)) },
            text = {
                Text(stringResource(R.string.dialog_bg_body, settings.autoLocationIntervalHours))
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBackgroundRationaleDialog = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        } else {
                            hasBgLocationPermission = true
                            pendingAutoLocationActivation = false
                            enableAutoLocationAndSchedule(settings.autoLocationIntervalHours)
                        }
                    }
                ) {
                    Text(stringResource(R.string.dialog_bg_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBackgroundRationaleDialog = false
                        pendingAutoLocationActivation = false
                    }
                ) {
                    Text(stringResource(R.string.dialog_bg_cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.WbSunny,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold)
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ---------------------------------------------------------------
            // 1. 24h Live Preview + Slider
            // ---------------------------------------------------------------
            ElevatedCard(
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.95f)
                            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                            .background(Color.Black)
                    ) {
                        renderedPreview?.let { img ->
                            Image(
                                bitmap = img,
                                contentDescription = stringResource(R.string.preview_live_cd),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xAA000000), Color.Transparent)
                                    )
                                )
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = SolarCalculator.formatMinutes(previewMinutes.toDouble()),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = stringResource(snapshot.phaseKind.labelRes()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFE5E5E5)
                                )
                            }

                            Surface(
                                color = Color(0x88000000),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    Text(
                                        text = stringResource(R.string.preview_sun_elevation, snapshot.elevationDeg),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White
                                    )
                                    val frameInfo = if (activeTheme != null && activeTheme.frameCount > 0) {
                                        val pct = (blendState.blendAlpha * 100).toInt()
                                        if (pct in 1..99 && blendState.primaryIndex != blendState.secondaryIndex) {
                                            stringResource(
                                                R.string.preview_frame_blend,
                                                blendState.primaryIndex + 1,
                                                blendState.secondaryIndex + 1,
                                                pct
                                            )
                                        } else {
                                            stringResource(
                                                R.string.preview_frame_single,
                                                blendState.primaryIndex + 1,
                                                activeTheme.frameCount
                                            )
                                        }
                                    } else {
                                        stringResource(R.string.preview_builtin_sky)
                                    }
                                    Text(
                                        text = frameInfo,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFFFD180)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(color = Color(0x99000000), shape = RoundedCornerShape(50)) {
                                IconButton(onClick = { isTimelapsePlaying = !isTimelapsePlaying }) {
                                    Icon(
                                        imageVector = if (isTimelapsePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(R.string.preview_timelapse_cd),
                                        tint = Color.White
                                    )
                                }
                            }
                            Surface(color = Color(0x99000000), shape = RoundedCornerShape(50)) {
                                IconButton(
                                    onClick = {
                                        isTimelapsePlaying = false
                                        val now = LocalTime.now()
                                        previewMinutes = now.hour * 60f + now.minute
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = stringResource(R.string.preview_current_time_cd),
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                    }

                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.preview_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.preview_phase_pct, (snapshot.normalizedPhase * 100).toInt()),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Slider(
                            value = previewMinutes,
                            onValueChange = {
                                isTimelapsePlaying = false
                                previewMinutes = it
                            },
                            valueRange = 0f..1439f
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.preview_sunrise_label,
                                    SolarCalculator.formatMinutes(snapshot.daySummary.sunriseMinutes)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(
                                    R.string.preview_noon_label,
                                    SolarCalculator.formatMinutes(snapshot.daySummary.solarNoonMinutes)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(
                                    R.string.preview_sunset_label,
                                    SolarCalculator.formatMinutes(snapshot.daySummary.sunsetMinutes)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // ---------------------------------------------------------------
            // 2. Primary CTA: Activate Live Wallpaper
            // ---------------------------------------------------------------
            Button(
                onClick = {
                    val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                        putExtra(
                            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                            ComponentName(context, SolarWallpaperService::class.java)
                        )
                    }
                    try {
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        try {
                            context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
                        } catch (_: Exception) {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.msg_wallpaper_picker_unavailable)
                                )
                            }
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Wallpaper, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.btn_activate_wallpaper), style = MaterialTheme.typography.titleMedium)
            }

            // ---------------------------------------------------------------
            // 3. Themes Library (up to 5 saved themes + .ddw/.zip + folder + windd.info)
            // ---------------------------------------------------------------
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.themes_section_title,
                            settings.savedThemes.size,
                            SavedThemeSerializer.MAX_SAVED_THEMES
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    // Horizontal Theme Switcher Strip (Built-in Sky + up to 5 saved themes)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        // Built-in Procedural Sky Card
                        item(key = "builtin_sky") {
                            val selected = activeTheme == null
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = if (selected) {
                                    BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                } else null,
                                modifier = Modifier
                                    .width(136.dp)
                                    .clickable {
                                        scope.launch { settingsRepo.setActiveThemeId(null) }
                                    }
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.themes_builtin_name),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(R.string.themes_builtin_subtitle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        // Saved Themes (max 5)
                        items(settings.savedThemes, key = { it.id }) { theme ->
                            val selected = activeTheme?.id == theme.id
                            val sizeStr = WallpaperThemeRepository.formatBytes(theme.cacheSizeBytes)
                            val subtitle = if (theme.sourceType == ThemeSourceType.DDW_ARCHIVE) {
                                stringResource(R.string.themes_slot_info_ddw, theme.frameCount, sizeStr)
                            } else {
                                stringResource(R.string.themes_slot_info_folder, theme.frameCount, sizeStr)
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = if (selected) {
                                    BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                } else null,
                                modifier = Modifier
                                    .width(176.dp)
                                    .clickable {
                                        scope.launch { settingsRepo.setActiveThemeId(theme.id) }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = theme.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                WallpaperThemeRepository.deleteThemeCache(context, theme.id)
                                                settingsRepo.removeTheme(theme.id)
                                                snackbarHostState.showSnackbar(
                                                    context.getString(R.string.themes_deleted_msg, theme.name)
                                                )
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.themes_delete_cd),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Active Theme Info & Credits
                    if (activeTheme != null) {
                        Text(
                            text = stringResource(
                                R.string.themes_active_info_custom,
                                activeTheme.name,
                                activeTheme.frameCount,
                                WallpaperThemeRepository.formatBytes(activeTheme.cacheSizeBytes)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (activeTheme.credits.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.themes_credits_format, activeTheme.credits),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (activeTheme.ddwPhases != null) {
                            Text(
                                text = stringResource(R.string.themes_ddw_timing_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        // Frame pill list for active theme
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            itemsIndexed(activeTheme.frameNames) { index, frameName ->
                                val isActiveFrame = index == blendState.primaryIndex ||
                                    (blendState.blendAlpha > 0.05f && index == blendState.secondaryIndex)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isActiveFrame) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    }
                                ) {
                                    Text(
                                        text = "#${index + 1} $frameName",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .width(116.dp)
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.themes_active_info_builtin),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Import Progress Indicator
                    if (isImporting) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (importProgressTotal > 0) {
                                val fraction = (importProgressDone.toFloat() / importProgressTotal.toFloat()).coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Text(
                                text = stringResource(
                                    R.string.themes_importing_progress,
                                    importProgressDone,
                                    importProgressTotal.coerceAtLeast(1)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (!canAddMoreThemes) {
                        Text(
                            text = stringResource(R.string.themes_limit_reached, SavedThemeSerializer.MAX_SAVED_THEMES),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    // Import Buttons: .ddw/.zip and Folder
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { archivePickerLauncher.launch(arrayOf("*/*")) },
                            enabled = !isImporting && canAddMoreThemes,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.themes_btn_import_ddw),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = { folderPickerLauncher.launch(null) },
                            enabled = !isImporting && canAddMoreThemes,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.themes_btn_import_folder),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // External Browser Link to windd.info/themes/
                    OutlinedButton(
                        onClick = {
                            val browserIntent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://windd.info/themes/")
                            )
                            try {
                                context.startActivity(browserIntent)
                            } catch (_: Exception) {
                                // No browser available
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.themes_btn_browse_windd))
                    }

                    Text(
                        text = stringResource(R.string.themes_heic_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ---------------------------------------------------------------
            // 4. Home Screen Framing & Parallax
            // ---------------------------------------------------------------
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.parallax_section_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ParallaxMode.entries) { mode ->
                            FilterChip(
                                selected = settings.parallaxMode == mode,
                                onClick = {
                                    previewSwipeOffset = mode.defaultHomeOffset()
                                    scope.launch { settingsRepo.setParallaxMode(mode) }
                                },
                                label = { Text(stringResource(mode.labelRes())) }
                            )
                        }
                    }

                    Text(
                        text = stringResource(settings.parallaxMode.descriptionRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.parallax_anchor_title), style = MaterialTheme.typography.bodyMedium)
                            val anchorPct = (settings.homeHorizontalAnchor * 100f).roundToInt()
                            val anchorLabel = when {
                                anchorPct in 48..52 -> stringResource(R.string.parallax_anchor_center)
                                anchorPct <= 5 -> stringResource(R.string.parallax_anchor_left, anchorPct)
                                anchorPct >= 95 -> stringResource(R.string.parallax_anchor_right, anchorPct)
                                else -> stringResource(R.string.parallax_anchor_pct, anchorPct)
                            }
                            Text(
                                text = anchorLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.homeHorizontalAnchor,
                            onValueChange = { value ->
                                previewSwipeOffset = settings.parallaxMode.defaultHomeOffset()
                                scope.launch { settingsRepo.setHomeHorizontalAnchor(value) }
                            },
                            valueRange = 0f..1f
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.parallax_edge_left), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(stringResource(R.string.parallax_edge_center), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(stringResource(R.string.parallax_edge_right), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    if (settings.parallaxMode != ParallaxMode.OFF) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(stringResource(R.string.parallax_strength_title), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = stringResource(R.string.parallax_anchor_pct, (settings.parallaxStrength * 100f).roundToInt()),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = settings.parallaxStrength,
                                onValueChange = { value ->
                                    scope.launch { settingsRepo.setParallaxStrength(value) }
                                },
                                valueRange = 0f..1f
                            )
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(stringResource(R.string.parallax_swipe_test_title), style = MaterialTheme.typography.bodyMedium)
                                val swipeLabel = when (settings.parallaxMode) {
                                    ParallaxMode.HOME_LEFT -> if (previewSwipeOffset < 0.05f) {
                                        stringResource(R.string.parallax_swipe_home_left)
                                    } else {
                                        stringResource(R.string.parallax_swipe_page_pct, (previewSwipeOffset * 100f).roundToInt())
                                    }
                                    ParallaxMode.HOME_CENTER -> when {
                                        kotlin.math.abs(previewSwipeOffset - 0.5f) < 0.05f -> stringResource(R.string.parallax_swipe_home_center)
                                        previewSwipeOffset < 0.5f -> stringResource(R.string.parallax_swipe_left)
                                        else -> stringResource(R.string.parallax_swipe_right)
                                    }
                                    ParallaxMode.HOME_RIGHT -> if (previewSwipeOffset > 0.95f) {
                                        stringResource(R.string.parallax_swipe_home_right)
                                    } else {
                                        stringResource(R.string.parallax_anchor_left, (previewSwipeOffset * 100f).roundToInt())
                                    }
                                    ParallaxMode.OFF -> stringResource(R.string.parallax_swipe_fixed)
                                }
                                Text(
                                    text = swipeLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = previewSwipeOffset,
                                onValueChange = { previewSwipeOffset = it },
                                valueRange = 0f..1f
                            )
                        }
                    }
                }
            }

            // ---------------------------------------------------------------
            // 5. Transitions, Mapping & Material You Colors
            // ---------------------------------------------------------------
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.transitions_section_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    if (activeTheme?.ddwPhases == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SolarMappingMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.mappingMode == mode,
                                    onClick = { scope.launch { settingsRepo.setMappingMode(mode) } },
                                    label = { Text(stringResource(mode.labelRes())) }
                                )
                            }
                        }

                        Text(
                            text = stringResource(settings.mappingMode.descriptionRes()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.themes_ddw_timing_badge),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.crossfade_title), style = MaterialTheme.typography.bodyMedium)
                            val crossfadeText = when {
                                settings.crossfadeWidth <= 0.02f -> stringResource(R.string.crossfade_hard)
                                settings.crossfadeWidth >= 0.98f -> stringResource(R.string.crossfade_continuous)
                                else -> stringResource(R.string.parallax_anchor_pct, (settings.crossfadeWidth * 100).toInt())
                            }
                            Text(
                                text = crossfadeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.crossfadeWidth,
                            onValueChange = { value ->
                                scope.launch { settingsRepo.setCrossfadeWidth(value) }
                            },
                            valueRange = 0f..1f
                        )
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.offset_title), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = String.format(Locale.getDefault(), "%+d%%", (settings.phaseOffset * 100).toInt()),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = stringResource(R.string.offset_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = settings.phaseOffset,
                            onValueChange = { value ->
                                scope.launch { settingsRepo.setPhaseOffset(value) }
                            },
                            valueRange = -0.5f..0.5f
                        )
                    }

                    HorizontalDivider()

                    // Dynamic Material You System Colors Toggle (Android 12+ / API 27+)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.material_you_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.material_you_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = settings.materialYouColorsEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { settingsRepo.setMaterialYouColorsEnabled(enabled) }
                            }
                        )
                    }
                }
            }

            // ---------------------------------------------------------------
            // 6. Offline Location & Travel Auto-Adjust
            // ---------------------------------------------------------------
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.location_section_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        text = stringResource(
                            R.string.location_day_length,
                            stringResource(settings.locationSource.labelRes()),
                            SolarCalculator.formatDuration(snapshot.daySummary.dayLengthMinutes)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.auto_location_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.auto_location_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = settings.autoLocationEnabled,
                            onCheckedChange = { wantEnabled ->
                                if (!wantEnabled) {
                                    pendingAutoLocationActivation = false
                                    scope.launch {
                                        settingsRepo.setAutoLocationEnabled(false)
                                        LocationSyncScheduler.cancel(context)
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.msg_auto_location_disabled)
                                        )
                                    }
                                } else {
                                    when {
                                        LocationHelper.hasBackgroundLocationPermission(context) -> {
                                            hasBgLocationPermission = true
                                            enableAutoLocationAndSchedule(settings.autoLocationIntervalHours)
                                        }
                                        LocationHelper.hasLocationPermission(context) -> {
                                            pendingAutoLocationActivation = true
                                            showBackgroundRationaleDialog = true
                                        }
                                        else -> {
                                            pendingAutoLocationActivation = true
                                            foregroundLocationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                                        }
                                    }
                                }
                            }
                        )
                    }

                    if (settings.autoLocationEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.auto_location_interval),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(6L, 12L, 24L).forEach { hours ->
                                    FilterChip(
                                        selected = settings.autoLocationIntervalHours == hours,
                                        onClick = {
                                            scope.launch {
                                                settingsRepo.setAutoLocationIntervalHours(hours)
                                                LocationSyncScheduler.schedulePeriodic(context, hours)
                                            }
                                        },
                                        label = { Text(stringResource(R.string.auto_location_hours, hours)) }
                                    )
                                }
                            }

                            val lastCheckText = if (settings.lastAutoLocationCheckMs > 0L) {
                                val fmt = DateTimeFormatter.ofPattern("dd.MM. HH:mm", Locale.getDefault())
                                val timeStr = Instant.ofEpochMilli(settings.lastAutoLocationCheckMs)
                                    .atZone(ZoneId.systemDefault())
                                    .format(fmt)
                                stringResource(R.string.auto_location_last_check, timeStr)
                            } else {
                                stringResource(R.string.auto_location_pending)
                            }

                            if (hasBgLocationPermission) {
                                Text(
                                    text = stringResource(R.string.auto_location_active_status, lastCheckText),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.auto_location_missing_permission),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            val appSettingsIntent = Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.fromParts("package", context.packageName, null)
                                            )
                                            context.startActivity(appSettingsIntent)
                                        }
                                    ) {
                                        Text(stringResource(R.string.btn_grant))
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = latInput,
                            onValueChange = { latInput = it },
                            label = { Text(stringResource(R.string.label_latitude)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lonInput,
                            onValueChange = { lonInput = it },
                            label = { Text(stringResource(R.string.label_longitude)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = {
                                pendingAutoLocationActivation = false
                                if (LocationHelper.hasLocationPermission(context)) {
                                    triggerLocationFetch()
                                } else {
                                    foregroundLocationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                                }
                            },
                            enabled = !isFetchingLocation,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (isFetchingLocation) stringResource(R.string.btn_searching)
                                else stringResource(R.string.btn_fetch_now)
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val parsedLat = latInput.replace(',', '.').toDoubleOrNull()
                                val parsedLon = lonInput.replace(',', '.').toDoubleOrNull()
                                if (parsedLat != null && parsedLon != null &&
                                    parsedLat in -89.9..89.9 && parsedLon in -180.0..180.0
                                ) {
                                    scope.launch {
                                        settingsRepo.setLocation(parsedLat, parsedLon, LocationSource.MANUAL)
                                        snackbarHostState.showSnackbar(context.getString(R.string.msg_coords_saved))
                                    }
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(context.getString(R.string.msg_coords_invalid))
                                    }
                                }
                            }
                        ) {
                            Text(stringResource(R.string.btn_apply))
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
