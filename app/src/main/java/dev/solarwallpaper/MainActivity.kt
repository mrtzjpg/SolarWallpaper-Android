package dev.solarwallpaper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.solarwallpaper.ui.MainScreen
import dev.solarwallpaper.ui.theme.SolarWallpaperTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SolarWallpaperTheme {
                MainScreen()
            }
        }
    }
}
