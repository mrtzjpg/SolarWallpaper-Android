package dev.solarwallpaper

import dev.solarwallpaper.solar.SolarCalculator
import dev.solarwallpaper.solar.SolarMappingMode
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
        // Sonnenaufgang ca. 05:20 (320 min), Untergang ca. 21:30 (1290 min)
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
        // Sonnenaufgang ca. 08:14 (494 min), Untergang ca. 16:29 (989 min)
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
}
