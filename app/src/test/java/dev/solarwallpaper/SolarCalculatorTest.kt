package dev.solarwallpaper

import dev.solarwallpaper.data.DdwThemeParser
import dev.solarwallpaper.data.ImageDimensionCalculator
import dev.solarwallpaper.data.SavedTheme
import dev.solarwallpaper.data.SavedThemeSerializer
import dev.solarwallpaper.data.ThemeSourceType
import dev.solarwallpaper.render.ParallaxConfig
import dev.solarwallpaper.render.ParallaxMode
import dev.solarwallpaper.solar.DdwPhaseCounts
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
        assertTrue(summary.sunriseMinutes!! in 310.0..330.0)
        assertTrue(summary.sunsetMinutes!! in 1280.0..1300.0)
        assertTrue(summary.dayLengthMinutes!! > 930.0)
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
        assertTrue(summary.sunriseMinutes!! in 484.0..505.0)
        assertTrue(summary.sunsetMinutes!! in 978.0..1000.0)
        assertTrue(summary.dayLengthMinutes!! < 510.0)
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
    fun ddwParserParsesWinDynamicDesktopManifestAndPhaseCounts() {
        val json = """
            {
              "displayName": "Mojave Desert",
              "imageFilename": "mojave_*.jpg",
              "imageCredits": "Apple",
              "sunriseImageList": [1, 2],
              "dayImageList": [3, 4, 5, 6],
              "sunsetImageList": [7, 8],
              "nightImageList": [9, 10]
            }
        """.trimIndent()

        val entries = (1..10).map { "Mojave/mojave_%02d.jpg".format(it) } + listOf(
            "Mojave/theme.json",
            "__MACOSX/Mojave/._mojave_01.jpg"
        )

        val parsed = DdwThemeParser.parseArchiveEntries(entries, json, "Fallback")
        assertNotNull(parsed)
        assertEquals("Mojave Desert", parsed!!.displayName)
        assertEquals("Apple", parsed.credits)
        assertEquals(10, parsed.orderedEntryPaths.size)
        assertEquals("Mojave/mojave_01.jpg", parsed.orderedEntryPaths.first())
        assertEquals("Mojave/mojave_10.jpg", parsed.orderedEntryPaths.last())
        assertEquals(DdwPhaseCounts(2, 4, 2, 2), parsed.ddwPhases)
    }

    @Test
    fun ddwParserFallsBackToNaturalSortForPlainZipAndSupportsHeic() {
        val entries = listOf("img_10.heic", "img_2.heic", "img_1.heic", "__MACOSX/._img_1.heic")
        val parsed = DdwThemeParser.parseArchiveEntries(entries, null, "MyZip")
        assertNotNull(parsed)
        assertEquals("MyZip", parsed!!.displayName)
        assertEquals(listOf("img_1.heic", "img_2.heic", "img_10.heic"), parsed.orderedEntryPaths)
        assertEquals(null, parsed.ddwPhases)
    }

    @Test
    fun savedThemeSerializerRoundTripsAndEnforcesMaxFive() {
        val themes = (1..7).map { i ->
            SavedTheme(
                id = "id_$i",
                name = "Theme $i",
                credits = "Author $i",
                sourceType = if (i % 2 == 0) ThemeSourceType.DDW_ARCHIVE else ThemeSourceType.FOLDER,
                frameNames = listOf("a.jpg", "b.jpg", "c.jpg", "d.jpg"),
                cacheSizeBytes = 1024L * i,
                ddwPhases = if (i % 2 == 0) DdwPhaseCounts(1, 1, 1, 1) else null,
                createdAtMs = 1000L * i
            )
        }
        val json = SavedThemeSerializer.toJson(themes)
        val restored = SavedThemeSerializer.fromJson(json)
        assertEquals(SavedThemeSerializer.MAX_SAVED_THEMES, restored.size)
        assertEquals("Theme 1", restored[0].name)
        assertEquals(DdwPhaseCounts(1, 1, 1, 1), restored[1].ddwPhases)
    }

    @Test
    fun parallaxHomeLeftCentersImageOnLeftmostHomeScreenAndPansRight() {
        val config = ParallaxConfig(
            mode = ParallaxMode.HOME_LEFT,
            homeHorizontalAnchor = 0.5f,
            strength = 0.8f
        )
        assertEquals(0.5f, config.resolveHorizontalPosition(0.0f), 0.001f)
        assertEquals(0.7f, config.resolveHorizontalPosition(0.5f), 0.001f)
        assertEquals(0.9f, config.resolveHorizontalPosition(1.0f), 0.001f)
    }

    @Test
    fun imageDimensionCalculatorShrinksHuge6KImagesSafelyUnderGpuLimit() {
        val square = ImageDimensionCalculator.computeDisplayTarget(6016, 6016, 2856)
        assertEquals(2856, square.height)
        assertEquals(2856, square.width)
        assertTrue(square.width <= ImageDimensionCalculator.MAX_GPU_SAFE_EDGE)

        val wide = ImageDimensionCalculator.computeDisplayTarget(6016, 3384, 2856)
        assertEquals(3840, wide.width)
        assertEquals(2160, wide.height)
    }

    @Test
    fun naturalOrderAndHaversineWork() {
        val sorted = listOf("mojave_10.jpg", "mojave_2.jpg", "mojave_1.jpg").sortedWith(NaturalOrderComparator)
        assertEquals(listOf("mojave_1.jpg", "mojave_2.jpg", "mojave_10.jpg"), sorted)

        val dist = GeoMath.haversineDistanceKm(48.7758, 9.1829, 48.1351, 11.5820)
        assertTrue(dist in 180.0..205.0)
    }
}
