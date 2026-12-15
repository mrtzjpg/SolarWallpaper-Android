package dev.solarwallpaper.ui

import androidx.annotation.StringRes
import dev.solarwallpaper.R
import dev.solarwallpaper.data.LocationSource
import dev.solarwallpaper.render.ParallaxMode
import dev.solarwallpaper.solar.SolarMappingMode
import dev.solarwallpaper.solar.SolarPhaseKind

@StringRes
fun SolarPhaseKind.labelRes(): Int = when (this) {
    SolarPhaseKind.DEEP_NIGHT -> R.string.phase_deep_night
    SolarPhaseKind.ASTRONOMICAL_DAWN -> R.string.phase_astro_dawn
    SolarPhaseKind.ASTRONOMICAL_DUSK -> R.string.phase_astro_dusk
    SolarPhaseKind.BLUE_HOUR_MORNING -> R.string.phase_blue_morning
    SolarPhaseKind.BLUE_HOUR_EVENING -> R.string.phase_blue_evening
    SolarPhaseKind.DAWN -> R.string.phase_dawn
    SolarPhaseKind.DUSK -> R.string.phase_dusk
    SolarPhaseKind.SUNRISE_GOLDEN -> R.string.phase_sunrise_golden
    SolarPhaseKind.SUNSET_GOLDEN -> R.string.phase_sunset_golden
    SolarPhaseKind.MORNING -> R.string.phase_morning
    SolarPhaseKind.NOON -> R.string.phase_noon
    SolarPhaseKind.AFTERNOON -> R.string.phase_afternoon
    SolarPhaseKind.LATE_AFTERNOON -> R.string.phase_late_afternoon
}

@StringRes
fun SolarMappingMode.labelRes(): Int = when (this) {
    SolarMappingMode.BALANCED -> R.string.mapping_balanced_label
    SolarMappingMode.DAYLIGHT_FOCUSED -> R.string.mapping_daylight_label
}

@StringRes
fun SolarMappingMode.descriptionRes(): Int = when (this) {
    SolarMappingMode.BALANCED -> R.string.mapping_balanced_desc
    SolarMappingMode.DAYLIGHT_FOCUSED -> R.string.mapping_daylight_desc
}

@StringRes
fun ParallaxMode.labelRes(): Int = when (this) {
    ParallaxMode.HOME_LEFT -> R.string.parallax_mode_home_left
    ParallaxMode.HOME_CENTER -> R.string.parallax_mode_home_center
    ParallaxMode.HOME_RIGHT -> R.string.parallax_mode_home_right
    ParallaxMode.OFF -> R.string.parallax_mode_off
}

@StringRes
fun ParallaxMode.descriptionRes(): Int = when (this) {
    ParallaxMode.HOME_LEFT -> R.string.parallax_mode_home_left_desc
    ParallaxMode.HOME_CENTER -> R.string.parallax_mode_home_center_desc
    ParallaxMode.HOME_RIGHT -> R.string.parallax_mode_home_right_desc
    ParallaxMode.OFF -> R.string.parallax_mode_off_desc
}

@StringRes
fun LocationSource.labelRes(): Int = when (this) {
    LocationSource.DEFAULT -> R.string.location_source_default
    LocationSource.MANUAL -> R.string.location_source_manual
    LocationSource.GPS -> R.string.location_source_gps
    LocationSource.AUTO_BACKGROUND -> R.string.location_source_auto
}
