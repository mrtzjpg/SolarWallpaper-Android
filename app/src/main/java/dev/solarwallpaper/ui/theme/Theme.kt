package dev.solarwallpaper.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val FallbackDarkColors = darkColorScheme(
    primary = Color(0xFFFFB77C),
    onPrimary = Color(0xFF4D2700),
    primaryContainer = Color(0xFF6E3900),
    onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFBAC6EA),
    onSecondary = Color(0xFF23304F),
    secondaryContainer = Color(0xFF2A2E3A),
    onSecondaryContainer = Color(0xFFE8EAF2),
    background = Color(0xFF121318),
    onBackground = Color(0xFFE8E6E3),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFF2EFEA),
    onSurfaceVariant = Color(0xFF9EA4B3),
    surfaceContainerLowest = Color(0xFF0D0E12),
    surfaceContainerLow = Color(0xFF1A1C23),
    surfaceContainer = Color(0xFF1E2028),
    surfaceContainerHigh = Color(0xFF232630),
    surfaceContainerHighest = Color(0xFF2C303A),
    outline = Color(0xFF494D5A),
    outlineVariant = Color(0xFF2C303A)
)

private val FallbackLightColors = lightColorScheme(
    primary = Color(0xFF904D00),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDCC2),
    onPrimaryContainer = Color(0xFF2E1500),
    secondary = Color(0xFF4B5C82),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE4FF),
    onSecondaryContainer = Color(0xFF13203B),
    background = Color(0xFFF8F6F3),
    onBackground = Color(0xFF1A1C22),
    surface = Color(0xFFF8F6F3),
    onSurface = Color(0xFF1A1C22),
    onSurfaceVariant = Color(0xFF565B68),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2EFEA),
    surfaceContainer = Color(0xFFECE8E2),
    surfaceContainerHigh = Color(0xFFE5E0D9),
    surfaceContainerHighest = Color(0xFFDDD8D0),
    outline = Color(0xFF7B808E),
    outlineVariant = Color(0xFFD0CCC4)
)

@Composable
fun SolarWallpaperTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> FallbackDarkColors
        else -> FallbackLightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
