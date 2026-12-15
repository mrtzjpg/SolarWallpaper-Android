package dev.solarwallpaper.solar

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

enum class SolarMappingMode(val id: String) {
    BALANCED("balanced"),
    DAYLIGHT_FOCUSED("daylight_focused");

    companion object {
        fun fromId(id: String?): SolarMappingMode =
            entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

enum class SolarPhaseKind {
    DEEP_NIGHT,
    ASTRONOMICAL_DAWN,
    ASTRONOMICAL_DUSK,
    BLUE_HOUR_MORNING,
    BLUE_HOUR_EVENING,
    DAWN,
    DUSK,
    SUNRISE_GOLDEN,
    SUNSET_GOLDEN,
    MORNING,
    NOON,
    AFTERNOON,
    LATE_AFTERNOON
}

data class DdwPhaseCounts(
    val sunrise: Int,
    val day: Int,
    val sunset: Int,
    val night: Int
) {
    val total: Int get() = sunrise + day + sunset + night
    val isValid: Boolean get() = total > 0 && sunrise >= 0 && day >= 0 && sunset >= 0 && night >= 0
}

data class SolarDaySummary(
    val date: LocalDate,
    val civilDawnMinutes: Double?,
    val sunriseMinutes: Double?,
    val solarNoonMinutes: Double,
    val sunsetMinutes: Double?,
    val civilDuskMinutes: Double?,
    val solarMidnightMinutes: Double,
    val dayLengthMinutes: Double?
)

data class SolarSnapshot(
    val minuteOfDay: Double,
    val elevationDeg: Double,
    val azimuthDeg: Double,
    val normalizedPhase: Double,
    val phaseKind: SolarPhaseKind,
    val daySummary: SolarDaySummary
)

data class FrameBlendState(
    val primaryIndex: Int,
    val secondaryIndex: Int,
    val blendAlpha: Float
)

/**
 * 100% offline NOAA solar calculation engine with seasonal daylight mapping
 * and exact WinDynamicDesktop (.ddw) 4-phase mapping support.
 */
object SolarCalculator {

    private const val MINUTES_PER_DAY = 1440.0

    fun calculateDaySummary(
        latitude: Double,
        longitude: Double,
        date: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): SolarDaySummary {
        val tzOffsetHours = getTimezoneOffsetHours(date, 720.0, zoneId)
        val noonParams = computeSolarEphemeris(date, 720.0, tzOffsetHours)

        val solarNoon = wrapMinutes(720.0 - 4.0 * longitude - noonParams.eqTimeMinutes + tzOffsetHours * 60.0)
        val solarMidnight = wrapMinutes(solarNoon + 720.0)

        val sunriseOffset = computeHourAngleOffsetMinutes(latitude, noonParams.declinationRad, 90.833)
        val civilOffset = computeHourAngleOffsetMinutes(latitude, noonParams.declinationRad, 96.0)

        val sunrise = sunriseOffset?.let { wrapMinutes(solarNoon - it) }
        val sunset = sunriseOffset?.let { wrapMinutes(solarNoon + it) }
        val civilDawn = civilOffset?.let { wrapMinutes(solarNoon - it) }
        val civilDusk = civilOffset?.let { wrapMinutes(solarNoon + it) }
        val dayLength = sunriseOffset?.let { it * 2.0 }

        return SolarDaySummary(
            date = date,
            civilDawnMinutes = civilDawn,
            sunriseMinutes = sunrise,
            solarNoonMinutes = solarNoon,
            sunsetMinutes = sunset,
            civilDuskMinutes = civilDusk,
            solarMidnightMinutes = solarMidnight,
            dayLengthMinutes = dayLength
        )
    }

    fun calculateSnapshot(
        latitude: Double,
        longitude: Double,
        date: LocalDate,
        minuteOfDay: Double,
        zoneId: ZoneId = ZoneId.systemDefault(),
        mappingMode: SolarMappingMode = SolarMappingMode.BALANCED,
        phaseOffset: Float = 0f,
        ddwPhases: DdwPhaseCounts? = null
    ): SolarSnapshot {
        val clampedMinute = wrapMinutes(minuteOfDay)
        val tzOffsetHours = getTimezoneOffsetHours(date, clampedMinute, zoneId)
        val ephemeris = computeSolarEphemeris(date, clampedMinute, tzOffsetHours)
        val daySummary = calculateDaySummary(latitude, longitude, date, zoneId)

        val trueSolarTime = wrapMinutes(
            clampedMinute + ephemeris.eqTimeMinutes + 4.0 * longitude - 60.0 * tzOffsetHours
        )
        var hourAngleDeg = (trueSolarTime / 4.0) - 180.0
        if (hourAngleDeg < -180.0) hourAngleDeg += 360.0

        val latRad = toRadians(latitude)
        val haRad = toRadians(hourAngleDeg)
        val declRad = ephemeris.declinationRad

        val cosZenith = (sin(latRad) * sin(declRad) + cos(latRad) * cos(declRad) * cos(haRad))
            .coerceIn(-1.0, 1.0)
        val zenithRad = acos(cosZenith)
        val zenithDeg = toDegrees(zenithRad)
        val rawElevationDeg = 90.0 - zenithDeg

        val refractionDeg = computeAtmosphericRefractionDeg(rawElevationDeg)
        val elevationDeg = rawElevationDeg + refractionDeg

        val azimuthDeg = computeAzimuthDeg(latRad, declRad, zenithRad, hourAngleDeg)

        val basePhase = if (ddwPhases != null && ddwPhases.isValid) {
            computeDdwNormalizedPhase(clampedMinute, daySummary, ddwPhases)
        } else {
            computeNormalizedPhase(clampedMinute, daySummary, mappingMode)
        }
        val shiftedPhase = wrapUnit(basePhase + phaseOffset.toDouble())

        val phaseKind = classifyPhase(
            elevationDeg = elevationDeg,
            minuteOfDay = clampedMinute,
            solarNoonMinutes = daySummary.solarNoonMinutes
        )

        return SolarSnapshot(
            minuteOfDay = clampedMinute,
            elevationDeg = elevationDeg,
            azimuthDeg = azimuthDeg,
            normalizedPhase = shiftedPhase,
            phaseKind = phaseKind,
            daySummary = daySummary
        )
    }

    fun calculateNow(
        latitude: Double,
        longitude: Double,
        mappingMode: SolarMappingMode,
        phaseOffset: Float,
        ddwPhases: DdwPhaseCounts? = null,
        now: ZonedDateTime = ZonedDateTime.now()
    ): SolarSnapshot {
        val minuteOfDay = now.hour * 60.0 + now.minute + (now.second / 60.0)
        return calculateSnapshot(
            latitude = latitude,
            longitude = longitude,
            date = now.toLocalDate(),
            minuteOfDay = minuteOfDay,
            zoneId = now.zone,
            mappingMode = mappingMode,
            phaseOffset = phaseOffset,
            ddwPhases = ddwPhases
        )
    }

    fun computeFrameBlend(
        normalizedPhase: Double,
        frameCount: Int,
        crossfadeWidth: Float
    ): FrameBlendState {
        if (frameCount <= 0) return FrameBlendState(0, 0, 0f)
        if (frameCount == 1) return FrameBlendState(0, 0, 0f)

        val wrapped = wrapUnit(normalizedPhase)
        val continuousPos = wrapped * frameCount
        val primary = floor(continuousPos).toInt() % frameCount
        val secondary = (primary + 1) % frameCount
        val fraction = (continuousPos - floor(continuousPos)).toFloat()

        val width = crossfadeWidth.coerceIn(0f, 1f)
        val alpha = when {
            width <= 0.001f -> 0f
            width >= 0.999f -> smoothstep(fraction)
            else -> {
                val holdPortion = 1f - width
                if (fraction <= holdPortion) {
                    0f
                } else {
                    val t = ((fraction - holdPortion) / width).coerceIn(0f, 1f)
                    smoothstep(t)
                }
            }
        }

        return FrameBlendState(
            primaryIndex = primary,
            secondaryIndex = secondary,
            blendAlpha = alpha
        )
    }

    fun formatMinutes(minutes: Double?): String {
        if (minutes == null || minutes.isNaN()) return "--:--"
        val wrapped = wrapMinutes(minutes)
        var totalMin = Math.round(wrapped).toInt() % 1440
        if (totalMin < 0) totalMin += 1440
        val h = totalMin / 60
        val m = totalMin % 60
        return "%02d:%02d".format(h, m)
    }

    fun formatDuration(minutes: Double?): String {
        if (minutes == null || minutes.isNaN()) return "--"
        val total = Math.round(minutes).toInt().coerceAtLeast(0)
        val h = total / 60
        val m = total % 60
        return "${h}h ${m}m"
    }

    /**
     * Maps real solar twilight/day/night segments directly onto the WinDynamicDesktop
     * (sunriseImageList, dayImageList, sunsetImageList, nightImageList) frame counts.
     */
    private fun computeDdwNormalizedPhase(
        minuteOfDay: Double,
        day: SolarDaySummary,
        phases: DdwPhaseCounts
    ): Double {
        val total = phases.total.toDouble().coerceAtLeast(1.0)
        val sunriseSpanPhase = phases.sunrise / total
        val daySpanPhase = phases.day / total
        val sunsetSpanPhase = phases.sunset / total

        val sr = day.sunriseMinutes ?: wrapMinutes(day.solarNoonMinutes - 360.0)
        val ss = day.sunsetMinutes ?: wrapMinutes(day.solarNoonMinutes + 360.0)
        val dawn = day.civilDawnMinutes ?: wrapMinutes(sr - 35.0)
        val dusk = day.civilDuskMinutes ?: wrapMinutes(ss + 35.0)

        val dayLen = cyclicDelta(sr, ss).coerceAtLeast(60.0)
        val goldenSpan = minOf(45.0, dayLen * 0.22)

        val sunriseStart = if (phases.sunrise > 0) dawn else sr
        val dayStart = if (phases.sunrise > 0) wrapMinutes(sr + goldenSpan) else sr
        val sunsetStart = if (phases.sunset > 0) wrapMinutes(ss - goldenSpan) else ss
        val nightStart = if (phases.sunset > 0) dusk else ss

        val anchors = mutableListOf<Pair<Double, Double>>()
        anchors.add(sunriseStart to 0.0)
        if (phases.sunrise > 0) {
            anchors.add(dayStart to sunriseSpanPhase)
        }
        if (phases.day > 0) {
            anchors.add(sunsetStart to (sunriseSpanPhase + daySpanPhase))
        }
        if (phases.sunset > 0) {
            anchors.add(nightStart to (sunriseSpanPhase + daySpanPhase + sunsetSpanPhase))
        }

        return interpolateCyclicAnchors(minuteOfDay, anchors)
    }

    private fun computeNormalizedPhase(
        minuteOfDay: Double,
        day: SolarDaySummary,
        mode: SolarMappingMode
    ): Double {
        val anchors: List<Pair<Double, Double>> = when (mode) {
            SolarMappingMode.BALANCED -> {
                if (day.sunriseMinutes != null && day.sunsetMinutes != null) {
                    listOf(
                        day.sunriseMinutes to 0.00,
                        day.solarNoonMinutes to 0.25,
                        day.sunsetMinutes to 0.50,
                        day.solarMidnightMinutes to 0.75
                    )
                } else {
                    listOf(
                        wrapMinutes(day.solarNoonMinutes - 360.0) to 0.00,
                        day.solarNoonMinutes to 0.25,
                        wrapMinutes(day.solarNoonMinutes + 360.0) to 0.50,
                        day.solarMidnightMinutes to 0.75
                    )
                }
            }

            SolarMappingMode.DAYLIGHT_FOCUSED -> {
                if (day.sunriseMinutes != null && day.sunsetMinutes != null) {
                    val dawn = day.civilDawnMinutes ?: wrapMinutes(day.sunriseMinutes - 35.0)
                    val dusk = day.civilDuskMinutes ?: wrapMinutes(day.sunsetMinutes + 35.0)
                    listOf(
                        dawn to 0.00,
                        day.sunriseMinutes to 0.08,
                        day.solarNoonMinutes to 0.38,
                        day.sunsetMinutes to 0.68,
                        dusk to 0.76,
                        day.solarMidnightMinutes to 0.88
                    )
                } else {
                    listOf(
                        wrapMinutes(day.solarNoonMinutes - 360.0) to 0.00,
                        day.solarNoonMinutes to 0.38,
                        wrapMinutes(day.solarNoonMinutes + 360.0) to 0.72,
                        day.solarMidnightMinutes to 0.88
                    )
                }
            }
        }
        return interpolateCyclicAnchors(minuteOfDay, anchors)
    }

    private fun interpolateCyclicAnchors(
        minuteOfDay: Double,
        anchors: List<Pair<Double, Double>>
    ): Double {
        if (anchors.isEmpty()) return 0.0
        val originTime = anchors.first().first
        val relAnchors = anchors.mapIndexed { index, (t, phase) ->
            val relT = if (index == 0) 0.0 else cyclicDelta(originTime, t)
            relT to phase
        }.sortedBy { it.first } + listOf(MINUTES_PER_DAY to 1.0)

        val relNow = cyclicDelta(originTime, minuteOfDay)

        for (i in 0 until relAnchors.lastIndex) {
            val (t0, p0) = relAnchors[i]
            val (t1, p1) = relAnchors[i + 1]
            if (relNow >= t0 && relNow <= t1) {
                val span = (t1 - t0).coerceAtLeast(0.0001)
                val ratio = ((relNow - t0) / span).coerceIn(0.0, 1.0)
                return wrapUnit(p0 + ratio * (p1 - p0))
            }
        }
        return 0.0
    }

    private data class SolarEphemeris(
        val declinationRad: Double,
        val eqTimeMinutes: Double
    )

    private fun computeSolarEphemeris(
        date: LocalDate,
        minuteOfDay: Double,
        tzOffsetHours: Double
    ): SolarEphemeris {
        val a = (14 - date.monthValue) / 12
        val y = date.year + 4800 - a
        val m = date.monthValue + 12 * a - 3
        val jdn = date.dayOfMonth + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045

        val utcHours = (minuteOfDay / 60.0) - tzOffsetHours
        val jd = (jdn - 0.5) + (utcHours / 24.0)
        val jc = (jd - 2451545.0) / 36525.0

        val geomMeanLongDeg = wrapDegrees(280.46646 + jc * (36000.76983 + jc * 0.0003032))
        val geomMeanAnomDeg = 357.52911 + jc * (35999.05029 - 0.0001537 * jc)
        val eccentEarthOrbit = 0.016708634 - jc * (0.000042037 + 0.0000001267 * jc)

        val sinM = sin(toRadians(geomMeanAnomDeg))
        val sin2M = sin(toRadians(2.0 * geomMeanAnomDeg))
        val sin3M = sin(toRadians(3.0 * geomMeanAnomDeg))
        val sunEqOfCtr = sinM * (1.914602 - jc * (0.004817 + 0.000014 * jc)) +
            sin2M * (0.019993 - 0.000101 * jc) +
            sin3M * 0.000289

        val sunTrueLongDeg = geomMeanLongDeg + sunEqOfCtr
        val omegaDeg = 125.04 - 1934.136 * jc
        val sunAppLongDeg = sunTrueLongDeg - 0.00569 - 0.00478 * sin(toRadians(omegaDeg))

        val meanObliqEclipticDeg =
            23.0 + (26.0 + (21.448 - jc * (46.815 + jc * (0.00059 - jc * 0.001813))) / 60.0) / 60.0
        val obliqCorrDeg = meanObliqEclipticDeg + 0.00256 * cos(toRadians(omegaDeg))

        val declinRad = asin(sin(toRadians(obliqCorrDeg)) * sin(toRadians(sunAppLongDeg)))

        val tanHalfObliq = tan(toRadians(obliqCorrDeg / 2.0))
        val varY = tanHalfObliq * tanHalfObliq
        val l0Rad = toRadians(geomMeanLongDeg)
        val mRad = toRadians(geomMeanAnomDeg)

        val eqTimeMin = 4.0 * toDegrees(
            varY * sin(2.0 * l0Rad) -
                2.0 * eccentEarthOrbit * sin(mRad) +
                4.0 * eccentEarthOrbit * varY * sin(mRad) * cos(2.0 * l0Rad) -
                0.5 * varY * varY * sin(4.0 * l0Rad) -
                1.25 * eccentEarthOrbit * eccentEarthOrbit * sin(2.0 * mRad)
        )

        return SolarEphemeris(declinationRad = declinRad, eqTimeMinutes = eqTimeMin)
    }

    private fun computeHourAngleOffsetMinutes(
        latitudeDeg: Double,
        declinationRad: Double,
        zenithTargetDeg: Double
    ): Double? {
        val latRad = toRadians(latitudeDeg)
        val denom = cos(latRad) * cos(declinationRad)
        if (kotlin.math.abs(denom) < 1e-9) return null
        val cosHa = (cos(toRadians(zenithTargetDeg)) / denom) - tan(latRad) * tan(declinationRad)
        if (cosHa > 1.0 || cosHa < -1.0) return null
        return toDegrees(acos(cosHa)) * 4.0
    }

    private fun computeAtmosphericRefractionDeg(rawElevationDeg: Double): Double {
        return when {
            rawElevationDeg > 85.0 -> 0.0
            rawElevationDeg > 5.0 -> {
                val te = tan(toRadians(rawElevationDeg))
                (58.1 / te - 0.07 / (te * te * te) + 0.000086 / (te * te * te * te * te)) / 3600.0
            }
            rawElevationDeg > -0.575 -> {
                (1735.0 + rawElevationDeg * (-518.2 + rawElevationDeg * (103.4 + rawElevationDeg * (-12.79 + rawElevationDeg * 0.711)))) / 3600.0
            }
            else -> {
                val te = tan(toRadians(rawElevationDeg))
                if (kotlin.math.abs(te) < 1e-6) 0.0 else (-20.772 / te) / 3600.0
            }
        }
    }

    private fun computeAzimuthDeg(
        latRad: Double,
        declRad: Double,
        zenithRad: Double,
        hourAngleDeg: Double
    ): Double {
        val sinZenith = sin(zenithRad)
        val cosLat = cos(latRad)
        if (kotlin.math.abs(sinZenith * cosLat) < 1e-7) return 180.0
        val cosAz = ((sin(latRad) * cos(zenithRad) - sin(declRad)) / (cosLat * sinZenith))
            .coerceIn(-1.0, 1.0)
        val az = toDegrees(acos(cosAz))
        return if (hourAngleDeg > 0.0) {
            wrapDegrees(az + 180.0)
        } else {
            wrapDegrees(540.0 - az)
        }
    }

    private fun classifyPhase(
        elevationDeg: Double,
        minuteOfDay: Double,
        solarNoonMinutes: Double
    ): SolarPhaseKind {
        val isMorning = cyclicDelta(wrapMinutes(solarNoonMinutes - 720.0), minuteOfDay) < 720.0
        return when {
            elevationDeg < -18.0 -> SolarPhaseKind.DEEP_NIGHT
            elevationDeg < -12.0 -> if (isMorning) SolarPhaseKind.ASTRONOMICAL_DAWN else SolarPhaseKind.ASTRONOMICAL_DUSK
            elevationDeg < -6.0 -> if (isMorning) SolarPhaseKind.BLUE_HOUR_MORNING else SolarPhaseKind.BLUE_HOUR_EVENING
            elevationDeg < -0.833 -> if (isMorning) SolarPhaseKind.DAWN else SolarPhaseKind.DUSK
            elevationDeg < 6.0 -> if (isMorning) SolarPhaseKind.SUNRISE_GOLDEN else SolarPhaseKind.SUNSET_GOLDEN
            elevationDeg < 20.0 -> if (isMorning) SolarPhaseKind.MORNING else SolarPhaseKind.LATE_AFTERNOON
            else -> when {
                kotlin.math.abs(minuteOfDay - solarNoonMinutes) < 75.0 -> SolarPhaseKind.NOON
                isMorning -> SolarPhaseKind.MORNING
                else -> SolarPhaseKind.AFTERNOON
            }
        }
    }

    private fun getTimezoneOffsetHours(date: LocalDate, minuteOfDay: Double, zoneId: ZoneId): Double {
        val h = (minuteOfDay.toInt() / 60).coerceIn(0, 23)
        val m = (minuteOfDay.toInt() % 60).coerceIn(0, 59)
        val zdt = ZonedDateTime.of(date.year, date.monthValue, date.dayOfMonth, h, m, 0, 0, zoneId)
        return zdt.offset.totalSeconds / 3600.0
    }

    private fun smoothstep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun cyclicDelta(fromMin: Double, toMin: Double): Double {
        val d = (toMin - fromMin) % MINUTES_PER_DAY
        return if (d < 0.0) d + MINUTES_PER_DAY else d
    }

    private fun wrapMinutes(minutes: Double): Double {
        val m = minutes % MINUTES_PER_DAY
        return if (m < 0.0) m + MINUTES_PER_DAY else m
    }

    private fun wrapDegrees(deg: Double): Double {
        val d = deg % 360.0
        return if (d < 0.0) d + 360.0 else d
    }

    private fun wrapUnit(v: Double): Double {
        val r = v % 1.0
        return if (r < 0.0) r + 1.0 else r
    }

    private fun toRadians(deg: Double): Double = deg * PI / 180.0
    private fun toDegrees(rad: Double): Double = rad * 180.0 / PI
}
