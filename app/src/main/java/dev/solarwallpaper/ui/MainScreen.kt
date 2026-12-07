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
                            previewFrameCache.put(sFrame.uri.toString(), it)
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
                        xOffset = 0.5f,
                        parallaxEnabled = false
                    )
                } else {
                    WallpaperRenderer.drawProceduralSolarScene(canvas, w, h, snapshot, 0.5f, false)
                }
            } else {
                WallpaperRenderer.drawProceduralSolarScene(canvas, w, h, snapshot, 0.5f, false)
            }
            out
        }
        renderedPreview = previewBmp.asImageBitmap()
    }

    // SAF Ordner-Picker
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Provider benötigt kein explizites Persist-Flag
            }
            val displayName = WallpaperFolderRepository.getFolderDisplayName(context, uri)
            scope.launch {
                settingsRepo.setFolder(uri.toString(), displayName)
                val count = WallpaperFolderRepository.listFramesFromTree(context, uri.toString()).size
                snackbarHostState.showSnackbar(
                    if (count > 0) "Ordner „$displayName“ mit $count Bildern geladen."
                    else "Keine unterstützten Bilder (JPG/PNG/WebP) in „$displayName“ gefunden."
                )
            }
        }
    }

    // Einmaliger Standortabruf
    fun triggerLocationFetch() {
        scope.launch {
            isFetchingLocation = true
            val coords = LocationHelper.fetchCoarseLocation(context)
            isFetchingLocation = false
            if (coords != null) {
                settingsRepo.setLocation(
                    latitude = coords.latitude,
                    longitude = coords.longitude,
                    label = "GPS-Standort",
                    checkedAtMs = System.currentTimeMillis()
                )
                snackbarHostState.showSnackbar(
                    "Standort aktualisiert: ${String.format(Locale.US, "%.4f, %.4f", coords.latitude, coords.longitude)}"
                )
            } else {
                snackbarHostState.showSnackbar("Standort konnte nicht abgerufen werden – bitte Standortdienste aktivieren oder Koordinaten manuell eingeben.")
            }
        }
    }

    // Schritt 2 (Android 10+): Hintergrund-Standort anfragen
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
                snackbarHostState.showSnackbar("Für die Reise-Automatik bitte in den Android-Einstellungen „Immer zulassen“ wählen.")
            }
        }
    }

    // Schritt 1: Grober Standort (Vordergrund)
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
                snackbarHostState.showSnackbar("Standortberechtigung abgelehnt. Koordinaten können jederzeit manuell eingetragen werden.")
            }
        }
    }

    // Erklärungsdialog für Androids „Immer zulassen“-Freigabe
    if (showBackgroundRationaleDialog) {
        AlertDialog(
            onDismissRequest = {
                showBackgroundRationaleDialog = false
                pendingAutoLocationActivation = false
            },
            title = { Text("Standort im Hintergrund erlauben") },
            text = {
                Text(
                    "Damit sich Sonnenauf- und -untergang auf Reisen vollautomatisch anpassen, benötigt Android die Freigabe „Immer zulassen“.\n\n" +
                        "Die App nutzt kein dauerhaftes GPS, sondern fragt nur alle ${settings.autoLocationIntervalHours} Stunden (sowie bei einem Zeitzonenwechsel) stromsparend den groben Standort ab und aktualisiert erst ab 20 km Distanz."
                )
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
                    Text("Weiter zur Freigabe")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBackgroundRationaleDialog = false
                        pendingAutoLocationActivation = false
                    }
                ) {
                    Text("Abbrechen")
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
                        Text("SolarWallpaper", fontWeight = FontWeight.SemiBold)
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
            // 1. 24h Live-Vorschau + Slider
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
                                contentDescription = "Live-Vorschau",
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
                                    text = snapshot.phaseLabel,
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
                                        text = String.format(Locale.GERMAN, "Sonne: %+.1f°", snapshot.elevationDeg),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White
                                    )
                                    val frameInfo = if (frames.isNotEmpty()) {
                                        val pct = (blendState.blendAlpha * 100).toInt()
                                        if (pct in 1..99 && blendState.primaryIndex != blendState.secondaryIndex) {
                                            "Bild ${blendState.primaryIndex + 1} → ${blendState.secondaryIndex + 1} ($pct%)"
                                        } else {
                                            "Bild ${blendState.primaryIndex + 1} / ${frames.size}"
                                        }
                                    } else {
                                        "Integrierter Himmel"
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
                            Surface(
                                color = Color(0x99000000),
                                shape = RoundedCornerShape(50)
                            ) {
                                IconButton(
                                    onClick = { isTimelapsePlaying = !isTimelapsePlaying }
                                ) {
                                    Icon(
                                        imageVector = if (isTimelapsePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = "24h Zeitraffer",
                                        tint = Color.White
                                    )
                                }
                            }
                            Surface(
                                color = Color(0x99000000),
                                shape = RoundedCornerShape(50)
                            ) {
                                IconButton(
                                    onClick = {
                                        isTimelapsePlaying = false
                                        val now = LocalTime.now()
                                        previewMinutes = now.hour * 60f + now.minute
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = "Aktuelle Uhrzeit",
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
                                text = "24h-Vorschau",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Phase ${(snapshot.normalizedPhase * 100).toInt()} %",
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
                                text = "Aufgang ${SolarCalculator.formatMinutes(snapshot.daySummary.sunriseMinutes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Mittag ${SolarCalculator.formatMinutes(snapshot.daySummary.solarNoonMinutes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Untergang ${SolarCalculator.formatMinutes(snapshot.daySummary.sunsetMinutes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // ---------------------------------------------------------------
            // 2. Primär-Button: Live-Wallpaper aktivieren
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
                                snackbarHostState.showSnackbar("Live-Wallpaper-Auswahl konnte auf diesem Gerät nicht direkt geöffnet werden.")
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
                Text("Als Live-Wallpaper aktivieren", style = MaterialTheme.typography.titleMedium)
            }

            // ---------------------------------------------------------------
            // 3. Bilderordner-Import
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
                        text = "Bilderordner (macOS-Serien / eigene Fotos)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        text = when {
                            isLoadingFolder -> "Lade Bilder aus Ordner…"
                            frames.isNotEmpty() -> "Ordner „${settings.folderDisplayName ?: "Aktiv"}“ • ${frames.size} Bilder natürlich sortiert"
                            settings.folderUri != null -> "Ordner enthält keine lesbaren JPG/PNG/WebP-Dateien – nutze integrierten Himmel."
                            else -> "Kein Ordner gewählt – aktuell läuft die integrierte dynamische Berglandschaft."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (frames.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            itemsIndexed(frames) { index, frame ->
                                val isActive = index == blendState.primaryIndex ||
                                    (blendState.blendAlpha > 0.05f && index == blendState.secondaryIndex)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    }
                                ) {
                                    Text(
                                        text = "#${index + 1} ${frame.name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .width(120.dp)
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = { folderPickerLauncher.launch(null) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Ordner wählen")
                        }

                        if (settings.folderUri != null) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        settingsRepo.setFolder(null, null)
                                        snackbarHostState.showSnackbar("Zurückgesetzt auf integrierten Sonnenstands-Himmel.")
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reset")
                            }
                        }
                    }
                }
            }

            // ---------------------------------------------------------------
            // 4. Standort, Sonnenzeiten & Automatische Reise-Anpassung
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
                        text = "Standort & Sonnenzeiten (Offline)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        text = "${settings.locationLabel} • Tageslänge heute: ${SolarCalculator.formatDuration(snapshot.daySummary.dayLengthMinutes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Automatische Hintergrund-Standortanpassung auf Reisen
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Automatisch auf Reisen anpassen",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Prüft stromsparend im Hintergrund (und bei Zeitzonenwechsel) und aktualisiert ab 20 km Distanz.",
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
                                        snackbarHostState.showSnackbar("Automatische Standort-Anpassung deaktiviert.")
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
                                text = "Prüfintervall",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(6L to "6 Std.", 12L to "12 Std.", 24L to "24 Std.").forEach { (hours, label) ->
                                    FilterChip(
                                        selected = settings.autoLocationIntervalHours == hours,
                                        onClick = {
                                            scope.launch {
                                                settingsRepo.setAutoLocationIntervalHours(hours)
                                                LocationSyncScheduler.schedulePeriodic(context, hours)
                                            }
                                        },
                                        label = { Text(label) }
                                    )
                                }
                            }

                            val lastCheckText = if (settings.lastAutoLocationCheckMs > 0L) {
                                val fmt = DateTimeFormatter.ofPattern("dd.MM. HH:mm", Locale.GERMAN)
                                val timeStr = Instant.ofEpochMilli(settings.lastAutoLocationCheckMs)
                                    .atZone(ZoneId.systemDefault())
                                    .format(fmt)
                                "Zuletzt geprüft: $timeStr"
                            } else {
                                "Erste Hintergrundprüfung geplant"
                            }

                            if (hasBgLocationPermission) {
                                Text(
                                    text = "Hintergrund-Freigabe aktiv • $lastCheckText",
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
                                        text = "Hinweis: „Immer zulassen“ fehlt – Automatik pausiert.",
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
                                        Text("Freigeben")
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
                            label = { Text("Breitengrad") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lonInput,
                            onValueChange = { lonInput = it },
                            label = { Text("Längengrad") },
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
                            Text(if (isFetchingLocation) "Suche…" else "Jetzt abrufen")
                        }

                        OutlinedButton(
                            onClick = {
                                val parsedLat = latInput.replace(',', '.').toDoubleOrNull()
                                val parsedLon = lonInput.replace(',', '.').toDoubleOrNull()
                                if (parsedLat != null && parsedLon != null &&
                                    parsedLat in -89.9..89.9 && parsedLon in -180.0..180.0
                                ) {
                                    scope.launch {
                                        settingsRepo.setLocation(parsedLat, parsedLon, "Manuelle Koordinaten")
                                        snackbarHostState.showSnackbar("Koordinaten gespeichert.")
                                    }
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Bitte gültige Koordinaten eingeben (z. B. 48.7758 und 9.1829).")
                                    }
                                }
                            }
                        ) {
                            Text("Übernehmen")
                        }
                    }
                }
            }

            // ---------------------------------------------------------------
            // 5. Crossfade, Zuordnung & Parallax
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
                        text = "Übergänge & Zuordnung",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SolarMappingMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.mappingMode == mode,
                                onClick = {
                                    scope.launch { settingsRepo.setMappingMode(mode) }
                                },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    Text(
                        text = settings.mappingMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Crossfade-Weichheit", style = MaterialTheme.typography.bodyMedium)
                            val crossfadeText = when {
                                settings.crossfadeWidth <= 0.02f -> "Hart (0 %)"
                                settings.crossfadeWidth >= 0.98f -> "Kontinuierlich (100 %)"
                                else -> "${(settings.crossfadeWidth * 100).toInt()} %"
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
                            Text("Startbild-Versatz (Offset)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = String.format(Locale.GERMAN, "%+d %%", (settings.phaseOffset * 100).toInt()),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "Praktisch, falls Bild #1 deiner Serie nicht beim Sonnenaufgang, sondern z. B. bei Mitternacht beginnt.",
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Homescreen-Parallax", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Verschiebt das Hintergrundbild leicht beim Wischen zwischen Seiten.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.parallaxEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { settingsRepo.setParallaxEnabled(enabled) }
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
