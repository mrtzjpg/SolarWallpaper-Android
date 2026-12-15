package dev.solarwallpaper.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.solarwallpaper.render.ParallaxConfig
import dev.solarwallpaper.render.ParallaxMode
import dev.solarwallpaper.solar.SolarMappingMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.solarDataStore: DataStore<Preferences> by preferencesDataStore(name = "solar_wallpaper_settings")

data class WallpaperSettings(
    val savedThemes: List<SavedTheme> = emptyList(),
    val activeThemeId: String? = null,
    val latitude: Double = 51.1657,
    val longitude: Double = 10.4515,
    val locationSource: LocationSource = LocationSource.DEFAULT,
    val autoLocationEnabled: Boolean = false,
    val autoLocationIntervalHours: Long = 6L,
    val lastAutoLocationCheckMs: Long = 0L,
    val mappingMode: SolarMappingMode = SolarMappingMode.BALANCED,
    val crossfadeWidth: Float = 0.65f,
    val phaseOffset: Float = 0f,
    val parallaxMode: ParallaxMode = ParallaxMode.HOME_LEFT,
    val homeHorizontalAnchor: Float = 0.5f,
    val parallaxStrength: Float = 0.6f,
    val materialYouColorsEnabled: Boolean = true
) {
    val activeTheme: SavedTheme?
        get() = activeThemeId?.let { id -> savedThemes.firstOrNull { it.id == id } }

    val parallaxConfig: ParallaxConfig
        get() = ParallaxConfig(
            mode = parallaxMode,
            homeHorizontalAnchor = homeHorizontalAnchor,
            strength = parallaxStrength
        )
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val SAVED_THEMES_JSON = stringPreferencesKey("saved_themes_json")
        val ACTIVE_THEME_ID = stringPreferencesKey("active_theme_id")
        val LATITUDE = doublePreferencesKey("latitude")
        val LONGITUDE = doublePreferencesKey("longitude")
        val LOCATION_SOURCE = stringPreferencesKey("location_source")
        val AUTO_LOCATION_ENABLED = booleanPreferencesKey("auto_location_enabled")
        val AUTO_LOCATION_INTERVAL_HOURS = longPreferencesKey("auto_location_interval_hours")
        val LAST_AUTO_LOCATION_CHECK_MS = longPreferencesKey("last_auto_location_check_ms")
        val MAPPING_MODE = stringPreferencesKey("mapping_mode")
        val CROSSFADE_WIDTH = floatPreferencesKey("crossfade_width")
        val PHASE_OFFSET = floatPreferencesKey("phase_offset")
        val PARALLAX_MODE = stringPreferencesKey("parallax_mode")
        val HOME_HORIZONTAL_ANCHOR = floatPreferencesKey("home_horizontal_anchor")
        val PARALLAX_STRENGTH = floatPreferencesKey("parallax_strength")
        val MATERIAL_YOU_ENABLED = booleanPreferencesKey("material_you_colors_enabled")
    }

    val settingsFlow: Flow<WallpaperSettings> = context.solarDataStore.data.map { prefs ->
        val themes = SavedThemeSerializer.fromJson(prefs[Keys.SAVED_THEMES_JSON])
        val rawActiveId = prefs[Keys.ACTIVE_THEME_ID]
        val validActiveId = rawActiveId?.takeIf { id -> themes.any { it.id == id } }

        WallpaperSettings(
            savedThemes = themes,
            activeThemeId = validActiveId,
            latitude = prefs[Keys.LATITUDE] ?: 51.1657,
            longitude = prefs[Keys.LONGITUDE] ?: 10.4515,
            locationSource = LocationSource.fromId(prefs[Keys.LOCATION_SOURCE]),
            autoLocationEnabled = prefs[Keys.AUTO_LOCATION_ENABLED] ?: false,
            autoLocationIntervalHours = prefs[Keys.AUTO_LOCATION_INTERVAL_HOURS] ?: 6L,
            lastAutoLocationCheckMs = prefs[Keys.LAST_AUTO_LOCATION_CHECK_MS] ?: 0L,
            mappingMode = SolarMappingMode.fromId(prefs[Keys.MAPPING_MODE]),
            crossfadeWidth = prefs[Keys.CROSSFADE_WIDTH] ?: 0.65f,
            phaseOffset = prefs[Keys.PHASE_OFFSET] ?: 0f,
            parallaxMode = ParallaxMode.fromId(prefs[Keys.PARALLAX_MODE]),
            homeHorizontalAnchor = prefs[Keys.HOME_HORIZONTAL_ANCHOR] ?: 0.5f,
            parallaxStrength = prefs[Keys.PARALLAX_STRENGTH] ?: 0.6f,
            materialYouColorsEnabled = prefs[Keys.MATERIAL_YOU_ENABLED] ?: true
        )
    }

    suspend fun addThemeAndActivate(theme: SavedTheme) {
        context.solarDataStore.edit { prefs ->
            val current = SavedThemeSerializer.fromJson(prefs[Keys.SAVED_THEMES_JSON]).toMutableList()
            current.removeAll { it.id == theme.id }
            if (current.size < SavedThemeSerializer.MAX_SAVED_THEMES) {
                current.add(theme)
                prefs[Keys.SAVED_THEMES_JSON] = SavedThemeSerializer.toJson(current)
                prefs[Keys.ACTIVE_THEME_ID] = theme.id
            }
        }
    }

    suspend fun setActiveThemeId(themeId: String?) {
        context.solarDataStore.edit { prefs ->
            if (themeId == null) {
                prefs.remove(Keys.ACTIVE_THEME_ID)
            } else {
                prefs[Keys.ACTIVE_THEME_ID] = themeId
            }
        }
    }

    suspend fun removeTheme(themeId: String) {
        context.solarDataStore.edit { prefs ->
            val current = SavedThemeSerializer.fromJson(prefs[Keys.SAVED_THEMES_JSON]).toMutableList()
            current.removeAll { it.id == themeId }
            prefs[Keys.SAVED_THEMES_JSON] = SavedThemeSerializer.toJson(current)
            if (prefs[Keys.ACTIVE_THEME_ID] == themeId) {
                val fallback = current.firstOrNull()?.id
                if (fallback != null) {
                    prefs[Keys.ACTIVE_THEME_ID] = fallback
                } else {
                    prefs.remove(Keys.ACTIVE_THEME_ID)
                }
            }
        }
    }

    suspend fun setLocation(
        latitude: Double,
        longitude: Double,
        source: LocationSource,
        checkedAtMs: Long? = null
    ) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.LATITUDE] = latitude.coerceIn(-89.9, 89.9)
            prefs[Keys.LONGITUDE] = longitude.coerceIn(-180.0, 180.0)
            prefs[Keys.LOCATION_SOURCE] = source.id
            if (checkedAtMs != null) {
                prefs[Keys.LAST_AUTO_LOCATION_CHECK_MS] = checkedAtMs
            }
        }
    }

    suspend fun setAutoLocationEnabled(enabled: Boolean) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCATION_ENABLED] = enabled
        }
    }

    suspend fun setAutoLocationIntervalHours(hours: Long) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCATION_INTERVAL_HOURS] = hours.coerceIn(1L, 24L)
        }
    }

    suspend fun recordAutoLocationCheck(timestampMs: Long) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.LAST_AUTO_LOCATION_CHECK_MS] = timestampMs
        }
    }

    suspend fun setMappingMode(mode: SolarMappingMode) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.MAPPING_MODE] = mode.id
        }
    }

    suspend fun setCrossfadeWidth(width: Float) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.CROSSFADE_WIDTH] = width.coerceIn(0f, 1f)
        }
    }

    suspend fun setPhaseOffset(offset: Float) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.PHASE_OFFSET] = offset.coerceIn(-0.5f, 0.5f)
        }
    }

    suspend fun setParallaxMode(mode: ParallaxMode) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.PARALLAX_MODE] = mode.id
        }
    }

    suspend fun setHomeHorizontalAnchor(anchor: Float) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.HOME_HORIZONTAL_ANCHOR] = anchor.coerceIn(0f, 1f)
        }
    }

    suspend fun setParallaxStrength(strength: Float) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.PARALLAX_STRENGTH] = strength.coerceIn(0f, 1f)
        }
    }

    suspend fun setMaterialYouColorsEnabled(enabled: Boolean) {
        context.solarDataStore.edit { prefs ->
            prefs[Keys.MATERIAL_YOU_ENABLED] = enabled
        }
    }
}
