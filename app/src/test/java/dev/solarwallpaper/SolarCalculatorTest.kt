package dev.solarwallpaper

import dev.solarwallpaper.data.ImageDimensionCalculator
import dev.solarwallpaper.render.ParallaxConfig
import dev.solarwallpaper.render.ParallaxMode
import dev.solarwallpaper.solar.SolarCalculator
import dev.solarwallpaper.solar.SolarMappingMode
import dev.solarwallpaper.util.GeoMath
import dev.solarwallpaper.util.NaturalOrderComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SolarCalculatorTest {

    @Test
    fun stuttgartSummerSolsticeHasLongDaylight() {
        val zone = ZoneId.of("Europe/Berlin")
        val summary = SolarCalculator.calculateDaySummary(
            latitude = 48.7758,
            longitude = 9.1829,
            date = LocalDate.of(2026, 6, 21),
            zoneId = zone
        )
        assertNotNull(summary.sunriseMinutes)
        assertNotNull(summary.sunsetMinutes)
        assertTrue("Sonnenaufgang erwartet ~05:20", summary.sunriseMinutes!! in 310.0..330.0)
        assertTrue("Sonnenuntergang erwartet ~21:30", summary.sunsetMinutes!! in 1280.0..1300.0)
        assertTrue("Tageslänge > 15,5 h", summary.dayLengthMinutes!! > 930.0)
    }

    @Test
    fun stuttgartWinterSolsticeHasShortDaylight() {
        val zone = ZoneId.of("Europe/Berlin")
        val summary = SolarCalculator.calculateDaySummary(
            latitude = 48.7758,
            longitude = 9.1829,
            date = LocalDate.of(2026, 12, 21),
            zoneId = zone
        )
        assertNotNull(summary.sunriseMinutes)
        assertNotNull(summary.sunsetMinutes)
        assertTrue("Sonnenaufgang erwartet ~08:14", summary.sunriseMinutes!! in 484.0..505.0)
        assertTrue("Sonnenuntergang erwartet ~16:29", summary.sunsetMinutes!! in 978.0..1000.0)
        assertTrue("Tageslänge < 8,5 h", summary.dayLengthMinutes!! < 510.0)
    }

    @Test
    fun balancedAnchorsMapSunriseToZeroAndSunsetToHalf() {
        val zone = ZoneId.of("Europe/Berlin")
        val date = LocalDate.of(2026, 6, 21)
        val summary = SolarCalculator.calculateDaySummary(48.7758, 9.1829, date, zone)

        val atSunrise = SolarCalculator.calculateSnapshot(
            48.7758, 9.1829, date, summary.sunriseMinutes!!, zone, SolarMappingMode.BALANCED, 0f
        )
        val atSunset = SolarCalculator.calculateSnapshot(
            48.7758, 9.1829, date, summary.sunsetMinutes!!, zone, SolarMappingMode.BALANCED, 0f
        )

        assertEquals(0.0, atSunrise.normalizedPhase, 0.01)
        assertEquals(0.5, atSunset.normalizedPhase, 0.01)
    }

    @Test
    fun crossfadeBlendWrapsCleanlyFromLastFrameToFirst() {
        val blend = SolarCalculator.computeFrameBlend(
            normalizedPhase = 0.99,
            frameCount = 16,
            crossfadeWidth = 1.0f
        )
        assertEquals(15, blend.primaryIndex)
        assertEquals(0, blend.secondaryIndex)
        assertTrue("Alpha sollte nahe 1 sein", blend.blendAlpha > 0.85f)
    }

    @Test
    fun naturalOrderSortsNumericFilenamesCorrectly() {
        val input = listOf("mojave_10.jpg", "mojave_2.jpg", "mojave_1.jpg", "mojave_16.jpg")
        val sorted = input.sortedWith(NaturalOrderComparator)
        assertEquals(listOf("mojave_1.jpg", "mojave_2.jpg", "mojave_10.jpg", "mojave_16.jpg"), sorted)
    }

    @Test
    fun haversineDistanceCalculatesTravelThresholdCorrectly() {
        val stuttgartToMunich = GeoMath.haversineDistanceKm(48.7758, 9.1829, 48.1351, 11.5820)
        assertTrue("Stuttgart-München erwartet ~190 km", stuttgartToMunich in 180.0..205.0)

        val localJitter = GeoMath.haversineDistanceKm(48.7758, 9.1829, 48.7848, 9.1829)
        assertTrue("Lokale Abweichung erwartet ~1 km", localJitter in 0.5..1.5)
    }

    @Test
    fun parallaxHomeLeftCentersImageOnLeftmostHomeScreenAndPansRight() {
        val config = ParallaxConfig(
            mode = ParallaxMode.HOME_LEFT,
            homeHorizontalAnchor = 0.5f,
            strength = 0.8f
        )
        // Seite 1 (Home links, xOffset = 0.0) -> exakt Bildmitte (0.5)
        assertEquals(0.5f, config.resolveHorizontalPosition(0.0f), 0.001f)
        // Mittlere Seite (xOffset = 0.5) -> bewegt sich nach rechts (0.7)
        assertEquals(0.7f, config.resolveHorizontalPosition(0.5f), 0.001f)
        // Letzte Seite rechts (xOffset = 1.0) -> bewegt sich weiter nach rechts (0.9)
        assertEquals(0.9f, config.resolveHorizontalPosition(1.0f), 0.001f)
    }

    @Test
    fun parallaxHomeCenterAndOffRespectCustomAnchor() {
        val centered = ParallaxConfig(
            mode = ParallaxMode.HOME_CENTER,
            homeHorizontalAnchor = 0.4f,
            strength = 0.5f
        )
        assertEquals(0.4f, centered.resolveHorizontalPosition(0.5f), 0.001f)
        assertEquals(0.2f, centered.resolveHorizontalPosition(0.0f), 0.001f)
        assertEquals(0.7f, centered.resolveHorizontalPosition(1.0f), 0.001f)

        val fixed = ParallaxConfig(
            mode = ParallaxMode.OFF,
            homeHorizontalAnchor = 0.35f,
            strength = 1.0f
        )
        assertEquals(0.35f, fixed.resolveHorizontalPosition(0.0f), 0.001f)
        assertEquals(0.35f, fixed.resolveHorizontalPosition(1.0f), 0.001f)
    }

    @Test
    fun imageDimensionCalculatorShrinksHuge6KImagesSafelyUnderGpuLimit() {
        // 6016x6016 macOS Mojave PNG auf 2856px Display
        val square = ImageDimensionCalculator.computeDisplayTarget(6016, 6016, 2856)
        assertEquals(2856, square.height)
        assertEquals(2856, square.width)
        assertTrue(square.width <= ImageDimensionCalculator.MAX_GPU_SAFE_EDGE)

        // 6016x3384 (16:9) -> Breite muss auf 3840 gekappt werden
        val wide = ImageDimensionCalculator.computeDisplayTarget(6016, 3384, 2856)
        assertEquals(3840, wide.width)
        assertEquals(2160, wide.height)

        // Kleines Bild darf nicht hochskaliert werden
        val small = ImageDimensionCalculator.computeDisplayTarget(1080, 1920, 2856)
        assertEquals(1080, small.width)
        assertEquals(1920, small.height)
    }
}
