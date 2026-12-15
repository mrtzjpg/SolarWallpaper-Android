package dev.solarwallpaper.data

import dev.solarwallpaper.solar.DdwPhaseCounts
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeSourceType(val id: String) {
    FOLDER("folder"),
    DDW_ARCHIVE("ddw_archive");

    companion object {
        fun fromId(id: String?): ThemeSourceType =
            entries.firstOrNull { it.id == id } ?: FOLDER
    }
}

enum class LocationSource(val id: String) {
    DEFAULT("default"),
    MANUAL("manual"),
    GPS("gps"),
    AUTO_BACKGROUND("auto_background");

    companion object {
        fun fromId(id: String?): LocationSource =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

data class SavedTheme(
    val id: String,
    val name: String,
    val credits: String = "",
    val sourceType: ThemeSourceType,
    val frameNames: List<String>,
    val cacheSizeBytes: Long = 0L,
    val ddwPhases: DdwPhaseCounts? = null,
    val createdAtMs: Long = 0L
) {
    val frameCount: Int get() = frameNames.size
}

object SavedThemeSerializer {

    const val MAX_SAVED_THEMES = 5

    fun toJson(themes: List<SavedTheme>): String {
        val arr = JSONArray()
        for (t in themes.take(MAX_SAVED_THEMES)) {
            val obj = JSONObject().apply {
                put("id", t.id)
                put("name", t.name)
                put("credits", t.credits)
                put("sourceType", t.sourceType.id)
                put("cacheSizeBytes", t.cacheSizeBytes)
                put("createdAtMs", t.createdAtMs)
                val framesArr = JSONArray()
                t.frameNames.forEach { framesArr.put(it) }
                put("frameNames", framesArr)
                t.ddwPhases?.let { p ->
                    put(
                        "ddwPhases",
                        JSONObject().apply {
                            put("sunrise", p.sunrise)
                            put("day", p.day)
                            put("sunset", p.sunset)
                            put("night", p.night)
                        }
                    )
                }
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun fromJson(raw: String?): List<SavedTheme> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name").ifBlank { "Theme" }
                    val credits = obj.optString("credits", "")
                    val sourceType = ThemeSourceType.fromId(obj.optString("sourceType"))
                    val cacheSizeBytes = obj.optLong("cacheSizeBytes", 0L)
                    val createdAtMs = obj.optLong("createdAtMs", 0L)

                    val framesArr = obj.optJSONArray("frameNames")
                    val frameNames = buildList {
                        if (framesArr != null) {
                            for (j in 0 until framesArr.length()) {
                                add(framesArr.optString(j, "Frame ${j + 1}"))
                            }
                        }
                    }

                    val phasesObj = obj.optJSONObject("ddwPhases")
                    val ddwPhases = if (phasesObj != null) {
                        DdwPhaseCounts(
                            sunrise = phasesObj.optInt("sunrise", 0),
                            day = phasesObj.optInt("day", 0),
                            sunset = phasesObj.optInt("sunset", 0),
                            night = phasesObj.optInt("night", 0)
                        ).takeIf { it.isValid && it.total == frameNames.size }
                    } else null

                    if (frameNames.isNotEmpty()) {
                        add(
                            SavedTheme(
                                id = id,
                                name = name,
                                credits = credits,
                                sourceType = sourceType,
                                frameNames = frameNames,
                                cacheSizeBytes = cacheSizeBytes,
                                ddwPhases = ddwPhases,
                                createdAtMs = createdAtMs
                            )
                        )
                    }
                }
            }.take(MAX_SAVED_THEMES)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
