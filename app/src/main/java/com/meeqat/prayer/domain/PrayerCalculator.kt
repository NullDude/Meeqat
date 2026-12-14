package com.meeqat.prayer.domain

import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Offline astronomical engine, independent of any UI or Android class.
 *
 * Parameters follow the Egyptian General Authority of Survey convention as documented in docs/CALCULATION.md:
 *  - Sunrise / Sunset (Maghrib): centre of the sun 0.833 degrees below the horizon.
 *  - Isha: sun 17.5 degrees below the horizon.
 *  - Dhuhr: solar noon + 1 minute of precaution (ihtiyat).
 *  - Asr: shadow factor 1 (default) or 2 (Hanafi option).
 *  - Fajr ("الفجر"): sun 19.5 degrees below the horizon (same convention).
 *  - Fajr Sadiq ("الفجر الصادق"): the 16.3-degree twilight angle below the horizon (owner, 7 Dec 2026).
 *
 * The solar position uses the low-precision algorithm of the Astronomical Almanac (accuracy well under a minute
 * for the dates of interest). Every time is rounded to the nearest minute, and Fajr is computed from the displayed
 * (rounded) sunrise minute so that the on-screen arithmetic is exact.
 */
object PrayerCalculator {
    const val HORIZON_ANGLE = 0.833
    const val ISHA_ANGLE = 17.5
    /** Egyptian General Authority of Survey Fajr angle. Used ONLY for the conventional "الفجر" row, never for Fajr Sadiq. */
    const val STANDARD_FAJR_ANGLE = 19.5
    const val DHUHR_PRECAUTION_MIN = 1

    val CAIRO: ZoneId = ZoneId.of("Africa/Cairo")

    private fun rad(d: Double) = d * PI / 180.0
    private fun deg(r: Double) = r * 180.0 / PI
    private fun fixAngle(a: Double): Double = a - 360.0 * floor(a / 360.0)

    private class Sun(val declination: Double, val equationOfTimeHours: Double)

    private fun julianDay(date: LocalDate): Double {
        var y = date.year
        var m = date.monthValue
        val d = date.dayOfMonth
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + d + b - 1524.5
    }

    /** Sun declination and equation of time at 12:00 UT of the given date. */
    private fun sunAt(date: LocalDate, hourUt: Double = 12.0): Sun {
        val d = julianDay(date) + hourUt / 24.0 - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * sin(rad(g)) + 0.020 * sin(rad(2 * g)))
        val e = 23.439 - 0.00000036 * d
        var ra = deg(atan2(cos(rad(e)) * sin(rad(l)), cos(rad(l)))) / 15.0
        ra = (ra + 24.0) % 24.0
        val decl = deg(asin(sin(rad(e)) * sin(rad(l))))
        var eqt = q / 15.0 - ra
        while (eqt > 12) eqt -= 24.0
        while (eqt < -12) eqt += 24.0
        return Sun(decl, eqt)
    }

    /** Hour angle (hours) at which the sun is [angleBelowHorizon] degrees below the horizon. Null if it never happens. */
    private fun hourAngleHours(latitude: Double, decl: Double, angleBelowHorizon: Double): Double? {
        val cosH = (-sin(rad(angleBelowHorizon)) - sin(rad(latitude)) * sin(rad(decl))) /
            (cos(rad(latitude)) * cos(rad(decl)))
        if (cosH > 1.0 || cosH < -1.0) return null
        return deg(acos(cosH)) / 15.0
    }

    private fun asrHourAngleHours(latitude: Double, decl: Double, factor: Int): Double {
        val shadowAngle = atan(1.0 / (factor + tan(abs(rad(latitude - decl)))))
        val cosH = (sin(shadowAngle) - sin(rad(latitude)) * sin(rad(decl))) /
            (cos(rad(latitude)) * cos(rad(decl)))
        return deg(acos(cosH.coerceIn(-1.0, 1.0))) / 15.0
    }

    private fun toZoned(date: LocalDate, hoursUt: Double, zone: ZoneId): ZonedDateTime {
        val seconds = Math.round(hoursUt * 3600.0)
        val utc = date.atStartOfDay(ZoneOffset.UTC).plusSeconds(seconds)
        return utc.withZoneSameInstant(zone)
    }

    private fun roundToMinute(t: ZonedDateTime): ZonedDateTime {
        val rounded = t.plusSeconds(30).withSecond(0).withNano(0)
        return rounded
    }

    /** Calculates all times for [date] (civil date in [zone]) at the given coordinates. */
    fun calculate(
        latitude: Double,
        longitude: Double,
        date: LocalDate,
        zone: ZoneId = CAIRO,
        asr: AsrMethod = AsrMethod.SHAFII
    ): DayTimes {
        require(latitude in -66.0..66.0) { "Latitude out of supported range" }
        // Sun position is evaluated at local solar noon (12:00 UT minus longitude offset) for accuracy.
        val noonUtApprox = 12.0 - longitude / 15.0
        val sun = sunAt(date, noonUtApprox)
        val noonUt = 12.0 - longitude / 15.0 - sun.equationOfTimeHours

        val ha0 = hourAngleHours(latitude, sun.declination, HORIZON_ANGLE)
            ?: throw IllegalStateException("No sunrise/sunset at this latitude")
        val haIsha = hourAngleHours(latitude, sun.declination, ISHA_ANGLE)
            ?: throw IllegalStateException("No Isha twilight at this latitude")
        val haFajr = hourAngleHours(latitude, sun.declination, STANDARD_FAJR_ANGLE)
            ?: throw IllegalStateException("No Fajr twilight at this latitude")
        val haAsr = asrHourAngleHours(latitude, sun.declination, asr.shadowFactor)

        val sunrise = roundToMinute(toZoned(date, noonUt - ha0, zone))
        val dhuhr = roundToMinute(toZoned(date, noonUt, zone)).plusMinutes(DHUHR_PRECAUTION_MIN.toLong())
        val assr = roundToMinute(toZoned(date, noonUt + haAsr, zone))
        val maghrib = roundToMinute(toZoned(date, noonUt + ha0, zone))
        val isha = roundToMinute(toZoned(date, noonUt + haIsha, zone))

        val fajrStandard = roundToMinute(toZoned(date, noonUt - haFajr, zone))
        // الفجر الصادق is the 16.3-degree twilight angle, the way v31 computes it. The deduction table is gone.
        val sadiqAngle = SadiqMode.angleBelowHorizon ?: SadiqMode.DEFAULT_ANGLE_BELOW_HORIZON
        // the stored angle is negative (16.3 degrees below the horizon); the hour-angle helper wants it positive
        val haSadiq = hourAngleHours(latitude, sun.declination, kotlin.math.abs(sadiqAngle))
            ?: throw IllegalStateException("No Sadiq twilight at this latitude")
        val fajr = roundToMinute(toZoned(date, noonUt - haSadiq, zone))

        return DayTimes(date, sunrise, fajrStandard, fajr, dhuhr, assr, maghrib, isha)
    }
}
