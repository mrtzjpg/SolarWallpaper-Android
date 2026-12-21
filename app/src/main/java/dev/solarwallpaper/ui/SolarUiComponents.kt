package dev.solarwallpaper.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.solarwallpaper.data.SavedTheme
import dev.solarwallpaper.data.WallpaperThemeRepository
import dev.solarwallpaper.render.ParallaxConfig
import dev.solarwallpaper.render.ParallaxMode
import dev.solarwallpaper.render.WallpaperRenderer
import dev.solarwallpaper.solar.SolarSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Compact status pill displayed in the TopAppBar actions slot
 * (e.g. "● Live", "4 / 5", "Parallax", "Offline NOAA").
 */
@Composable
fun SolarStatusChip(
    text: String,
    modifier: Modifier = Modifier,
    showLiveDot: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (showLiveDot) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1
            )
        }
    }
}

/**
 * Clean tonal metric tile used for Sunrise / Noon / Sunset inside the 24h Preview card.
 */
@Composable
fun SolarTimeMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

/**
 * Asynchronously renders a real preview thumbnail for either the built-in procedural sky
 * or an imported theme's cached WebP frame #0.
 */
@Composable
fun ThemeThumbnail(
    theme: SavedTheme?,
    snapshot: SolarSnapshot,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bitmap by remember(theme?.id) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(theme?.id, snapshot.daySummary.sunriseMinutes) {
        val loaded = withContext(Dispatchers.IO) {
            if (theme != null) {
                WallpaperThemeRepository.loadPreviewBitmap(context, theme.id, 0)
            } else {
                val out = Bitmap.createBitmap(128, 160, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(out)
                val previewSnap = snapshot.copy(elevationDeg = 2.0, minuteOfDay = (snapshot.daySummary.sunriseMinutes ?: 420.0) + 12.0)
                WallpaperRenderer.drawProceduralSolarScene(
                    canvas = canvas,
                    width = out.width,
                    height = out.height,
                    snapshot = previewSnap,
                    xOffset = 0.5f,
                    parallaxConfig = ParallaxConfig(mode = ParallaxMode.OFF)
                )
                out
            }
        }
        bitmap = loaded?.asImageBitmap()
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF1A2442), Color(0xFF49396B), Color(0xFFE07A5F))
                )
            )
    ) {
        bitmap?.let { img ->
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Interactive wide framing & parallax visualizer showing the active home screen crop window,
 * dimmed out-of-frame regions, dashed bounds, and real-time horizontal anchor movement.
 */
@Composable
fun FramingPreviewBox(
    previewBitmap: ImageBitmap?,
    parallaxConfig: ParallaxConfig,
    swipeOffset: Float,
    badgeLabel: String,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val horizontalPos = parallaxConfig.resolveHorizontalPosition(swipeOffset).coerceIn(0f, 1f)
    val cropFraction = 0.50f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(196.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0E1018))
    ) {
        if (previewBitmap != null) {
            Image(
                bitmap = previewBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF2B4170), Color(0xFF9F5B72), Color(0xFFF39C6B))
                        )
                    )
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val cropW = size.width * cropFraction
            val maxLeft = (size.width - cropW).coerceAtLeast(0f)
            val cropLeft = maxLeft * horizontalPos
            val cropRight = cropLeft + cropW
            val scrimColor = Color(0x9A080A10)

            // Dimmed out-of-frame margins
            if (cropLeft > 0f) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset.Zero,
                    size = Size(cropLeft, size.height)
                )
            }
            if (cropRight < size.width) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset(cropRight, 0f),
                    size = Size(size.width - cropRight, size.height)
                )
            }

            // Dashed vertical guides
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
            drawLine(
                color = primaryColor.copy(alpha = 0.85f),
                start = Offset(cropLeft, 0f),
                end = Offset(cropLeft, size.height),
                strokeWidth = 3f,
                pathEffect = dashEffect
            )
            drawLine(
                color = primaryColor.copy(alpha = 0.85f),
                start = Offset(cropRight, 0f),
                end = Offset(cropRight, size.height),
                strokeWidth = 3f,
                pathEffect = dashEffect
            )

            // Active home screen crop border
            drawRoundRect(
                color = primaryColor,
                topLeft = Offset(cropLeft + 1.5f, 1.5f),
                size = Size((cropW - 3f).coerceAtLeast(0f), (size.height - 3f).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(14f, 14f),
                style = Stroke(width = 4f)
            )
        }

        if (parallaxConfig.mode != ParallaxMode.OFF) {
            if (horizontalPos > 0.08f) {
                Text(
                    text = "←",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White.copy(alpha = 0.86f),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 14.dp)
                )
            }
            if (horizontalPos < 0.92f) {
                Text(
                    text = "→",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White.copy(alpha = 0.86f),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 14.dp)
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = primaryContainer.copy(alpha = 0.90f),
            border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.5f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Text(
                text = badgeLabel.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = onPrimaryContainer,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}
