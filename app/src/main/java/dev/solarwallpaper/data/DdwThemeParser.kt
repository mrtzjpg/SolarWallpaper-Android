package dev.solarwallpaper.data

import dev.solarwallpaper.solar.DdwPhaseCounts
import dev.solarwallpaper.util.NaturalOrderComparator
import org.json.JSONArray
import org.json.JSONObject

data class ParsedDdwTheme(
    val displayName: String,
    val credits: String,
    val orderedEntryPaths: List<String>,
    val ddwPhases: DdwPhaseCounts?
)

/**
 * Parses WinDynamicDesktop (.ddw) theme.json manifests as well as plain image .zip archives.
 */
object DdwThemeParser {

    val supportedImageExtensions = setOf("jpg", "jpeg", "png", "webp", "bmp", "heic", "heif")

    fun isSupportedImageFilename(path: String): Boolean {
        val base = path.substringAfterLast('/')
        if (base.isBlank() || base.startsWith(".") || path.contains("__MACOSX/")) return false
        val ext = base.substringAfterLast('.', "").lowercase()
        return ext in supportedImageExtensions
    }

    fun parseArchiveEntries(
        entryPaths: List<String>,
        themeJsonText: String?,
        fallbackName: String
    ): ParsedDdwTheme? {
        val cleanImagePaths = entryPaths
            .filter { !it.endsWith("/") && isSupportedImageFilename(it) }

        if (cleanImagePaths.isEmpty()) return null

        if (!themeJsonText.isNullOrBlank()) {
            val parsed = parseThemeJson(themeJsonText, cleanImagePaths, fallbackName)
            if (parsed != null && parsed.orderedEntryPaths.isNotEmpty()) {
                return parsed
            }
        }

        // Plain ZIP archive fallback: naturally sorted images
        val sorted = cleanImagePaths.sortedWith { a, b ->
            NaturalOrderComparator.compare(a.substringAfterLast('/'), b.substringAfterLast('/'))
        }
        return ParsedDdwTheme(
            displayName = fallbackName.ifBlank { "Imported Theme" },
            credits = "",
            orderedEntryPaths = sorted,
            ddwPhases = null
        )
    }

    private fun parseThemeJson(
        jsonText: String,
        availableImages: List<String>,
        fallbackName: String
    ): ParsedDdwTheme? {
        return try {
            val json = JSONObject(jsonText)
            val displayName = json.optString("displayName", "").trim()
                .ifBlank { fallbackName.ifBlank { "DDW Theme" } }
            val credits = json.optString("imageCredits", "").trim()
            val filenamePattern = json.optString("imageFilename", "").trim()

            val sunriseIds = readIntList(json.optJSONArray("sunriseImageList"))
            val dayIds = readIntList(json.optJSONArray("dayImageList"))
            val sunsetIds = readIntList(json.optJSONArray("sunsetImageList"))
            val nightIds = readIntList(json.optJSONArray("nightImageList"))

            val lookupByBasenameLower = availableImages.associateBy {
                it.substringAfterLast('/').lowercase()
            }

            fun resolveId(id: Int): String? {
                if (filenamePattern.contains("*")) {
                    val directName = filenamePattern.replace("*", id.toString()).lowercase()
                    lookupByBasenameLower[directName]?.let { return it }

                    val padded2 = filenamePattern.replace("*", "%02d".format(id)).lowercase()
                    lookupByBasenameLower[padded2]?.let { return it }

                    val padded3 = filenamePattern.replace("*", "%03d".format(id)).lowercase()
                    lookupByBasenameLower[padded3]?.let { return it }
                }

                // Fallback: match by numeric suffix before extension
                val numberRegex = Regex("(^|[^0-9])0*$id\\.[^.]+$")
                return availableImages.firstOrNull { path ->
                    numberRegex.containsMatchIn(path.substringAfterLast('/').lowercase())
                }
            }

            val sunrisePaths = sunriseIds.mapNotNull(::resolveId)
            val dayPaths = dayIds.mapNotNull(::resolveId)
            val sunsetPaths = sunsetIds.mapNotNull(::resolveId)
            val nightPaths = nightIds.mapNotNull(::resolveId)

            val combined = sunrisePaths + dayPaths + sunsetPaths + nightPaths
            if (combined.isEmpty()) return null

            val phases = DdwPhaseCounts(
                sunrise = sunrisePaths.size,
                day = dayPaths.size,
                sunset = sunsetPaths.size,
                night = nightPaths.size
            ).takeIf { it.isValid && it.total == combined.size }

            ParsedDdwTheme(
                displayName = displayName,
                credits = credits,
                orderedEntryPaths = combined,
                ddwPhases = phases
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun readIntList(arr: JSONArray?): List<Int> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val v = arr.optInt(i, Int.MIN_VALUE)
                if (v != Int.MIN_VALUE) add(v)
            }
        }
    }
}
