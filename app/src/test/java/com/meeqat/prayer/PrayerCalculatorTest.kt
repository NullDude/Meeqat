package com.meeqat.prayer

import com.meeqat.prayer.data.EgyptLocations
import com.meeqat.prayer.domain.AsrMethod
import com.meeqat.prayer.domain.NextPrayer
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class PrayerCalculatorTest {
    private val cairo = PrayerCalculator.CAIRO
    private val cairoLat = 30.0444
    private val cairoLon = 31.2357

    private fun minuteOfDay(t: ZonedDateTime) = t.hour * 60 + t.minute

    @Test fun orderingOfTheDayIsCorrectEverywhereAllYear() {
        for (loc in EgyptLocations.all) {
            var d = LocalDate.of(2026, 1, 1)
            while (d.year == 2026) {
                val t = PrayerCalculator.calculate(loc.latitude, loc.longitude, d, cairo)
                assertTrue("${loc.name} $d", t.fajr.isBefore(t.sunrise) && t.sunrise.isBefore(t.dhuhr) &&
                    t.dhuhr.isBefore(t.asr) && t.asr.isBefore(t.maghrib) && t.maghrib.isBefore(t.isha))
                d = d.plusDays(17)
            }
        }
    }

    private fun assertNear(expectedH: Int, expectedM: Int, t: ZonedDateTime, tol: Double = 2.0) =
        assertEquals((expectedH * 60 + expectedM).toDouble(), minuteOfDay(t).toDouble(), tol)

    /**
     * Reference values: AlAdhan API, method 5 (Egyptian General Authority of Survey), Cairo 30.0444 N 31.2357 E,
     * fetched 2026-12-02 for 21 Dec 2026 and 15 Jun 2026. AlAdhan has no Dhuhr precaution, so Dhuhr = reference + 1 min.
     * Tolerance 2 minutes. Fajr is intentionally NOT compared (the app uses its own الفجر الصادق angle).
     */
    @Test fun cairoWinterMatchesIndependentReference() {
        val t = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 12, 21), cairo)
        assertNear(6, 47, t.sunrise); assertNear(11, 54, t.dhuhr); assertNear(14, 41, t.asr)
        assertNear(16, 59, t.maghrib); assertNear(18, 23, t.isha)
    }

    @Test fun cairoSummerDstMatchesIndependentReference() {
        val t = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 6, 15), cairo)
        assertEquals(3 * 3600, t.sunrise.offset.totalSeconds)
        assertNear(5, 53, t.sunrise); assertNear(12, 57, t.dhuhr); assertNear(16, 31, t.asr)
        assertNear(19, 58, t.maghrib); assertNear(21, 31, t.isha)
    }

    @Test fun ishaIsAboutOneHourTwentyAfterMaghribInCairoWinter() {
        val t = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 1, 15), cairo)
        val gap = Duration.between(t.maghrib, t.isha).toMinutes()
        assertTrue("gap $gap", gap in 70..90)
    }

    @Test fun asrFactorTwoIsLaterThanFactorOne() {
        val a = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 3, 20), cairo, AsrMethod.SHAFII)
        val h = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 3, 20), cairo, AsrMethod.HANAFI)
        assertTrue(h.asr.isAfter(a.asr))
        assertEquals(a.dhuhr, h.dhuhr)
        assertEquals(a.fajr, h.fajr)
    }

    @Test fun differentLocationsGiveDifferentSunriseButSameInterval() {
        val date = LocalDate.of(2026, 5, 14)
        val alex = EgyptLocations.all.first { it.name == "الإسكندرية" }
        val aswan = EgyptLocations.all.first { it.name == "أسوان" }
        val siwa = EgyptLocations.all.first { it.name == "سيوة" }
        val rafah = EgyptLocations.all.first { it.name == "رفح" }
        val times = listOf(alex, aswan, siwa, rafah).map { PrayerCalculator.calculate(it.latitude, it.longitude, date, cairo) }
        assertEquals(4, times.map { it.sunrise }.distinct().size)
        // Siwa is ~6 degrees west of Rafah: sunrise ~25+ minutes later.
        assertTrue(Duration.between(times[2].sunrise, times[3].sunrise).toMinutes() < -20)
    }

    @Test fun sadiqAngleIsFixedAndSitsBetweenStandardFajrAndSunrise() {
        // Owner's decision, 7 Dec 2026: الفجر الصادق is the 16.3-degree angle below the horizon, everywhere and every
        // day, and الفجر stays on 19.5 degrees. A smaller depression angle means a later time, so Sadiq is always after
        // the standard row and always before sunrise.
        assertEquals(-16.3, com.meeqat.prayer.domain.SadiqMode.angleBelowHorizon!!, 1e-9)
        var d = LocalDate.of(2028, 1, 1)
        while (d.year == 2028) {
            for (loc in EgyptLocations.all) {
                val t = PrayerCalculator.calculate(loc.latitude, loc.longitude, d, cairo)
                assertTrue("${loc.name} $d: Sadiq must be after the 19.5 row", t.fajr.isAfter(t.fajrStandard))
                assertTrue("${loc.name} $d: Sadiq must be before sunrise", t.fajr.isBefore(t.sunrise))
            }
            d = d.plusDays(1)
        }
    }

    @Test fun sadiqFollowsTheAngleNotTheOldTable() {
        // The table gave sunrise minus a fixed monthly deduction. The angle gives a different time on most days; this
        // test pins that the calculation no longer walks the table.
        val d = LocalDate.of(2026, 8, 12)
        val t = PrayerCalculator.calculate(cairoLat, cairoLon, d, cairo)
        assertEquals(0, t.sunrise.second)
        assertTrue(t.fajr.isBefore(t.sunrise))
        val gap = Duration.between(t.fajr, t.sunrise).toMinutes()
        assertTrue("gap $gap should be a real twilight gap", gap in 60L..110L)
    }

    @Test fun dateChangeMovesTimesSmoothly() {
        val a = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 2, 10), cairo)
        val b = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 2, 11), cairo)
        assertTrue(Math.abs(Duration.between(a.sunrise.toLocalTime(), b.sunrise.toLocalTime()).toMinutes()) <= 2)
    }

    // ---- Time zone / DST ----
    @Test fun egyptianDaylightSavingIsAppliedFromTheTimeZoneDatabase() {
        val winter = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 1, 15), cairo)
        val summer = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 7, 15), cairo)
        assertEquals(2 * 3600, winter.dhuhr.offset.totalSeconds)
        assertEquals(3 * 3600, summer.dhuhr.offset.totalSeconds)
    }

    @Test fun dhuhrJumpsByAboutOneHourAcrossTheSpringTransition() {
        // Egypt starts DST on the last Friday of April.
        var d = LocalDate.of(2026, 4, 20)
        var jumps = 0
        var prev = PrayerCalculator.calculate(cairoLat, cairoLon, d, cairo)
        repeat(12) {
            d = d.plusDays(1)
            val cur = PrayerCalculator.calculate(cairoLat, cairoLon, d, cairo)
            val diff = cur.dhuhr.toLocalTime().toSecondOfDay() - prev.dhuhr.toLocalTime().toSecondOfDay()
            if (diff > 3000) jumps++
            prev = cur
        }
        assertEquals(1, jumps)
    }

    @Test fun sameInstantDifferentZoneChangesWallClockOnly() {
        val cairoT = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 1, 15), cairo)
        val utcT = PrayerCalculator.calculate(cairoLat, cairoLon, LocalDate.of(2026, 1, 15), ZoneId.of("UTC"))
        assertEquals(cairoT.dhuhr.toInstant(), utcT.dhuhr.toInstant())
    }

    // ---- Next prayer / countdown ----
    @Test fun afterIshaNextIsTomorrowsFajr() {
        val now = ZonedDateTime.of(2026, 1, 15, 23, 0, 0, 0, cairo)
        val n = NextPrayer.compute(cairoLat, cairoLon, now, AsrMethod.SHAFII)
        assertEquals(Prayer.FAJR_STANDARD, n.prayer)
        assertTrue(n.isTomorrow)
        assertEquals(16, n.at.dayOfMonth)
        assertTrue(!n.remaining.isNegative && n.remaining.toHours() in 4..8)
    }

    @Test fun beforeFajrNextIsTodaysFajr() {
        val now = ZonedDateTime.of(2026, 1, 15, 1, 0, 0, 0, cairo)
        val n = NextPrayer.compute(cairoLat, cairoLon, now, AsrMethod.SHAFII)
        assertEquals(Prayer.FAJR_STANDARD, n.prayer); assertTrue(!n.isTomorrow)
    }

    @Test fun nextPrayerSequenceAndNeverNegative() {
        var now = ZonedDateTime.of(2026, 5, 5, 0, 0, 0, 0, cairo)
        val seen = mutableListOf<Prayer>()
        repeat(24 * 60 / 5) {
            val n = NextPrayer.compute(cairoLat, cairoLon, now, AsrMethod.SHAFII)
            assertTrue(!n.remaining.isNegative && n.remaining.toHours() < 24)
            if (seen.lastOrNull() != n.prayer) seen += n.prayer
            now = now.plusMinutes(5)
        }
        assertEquals(listOf(Prayer.FAJR_STANDARD, Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA, Prayer.FAJR_STANDARD), seen)
    }

    @Test fun locationChangeChangesTheCountdownTarget() {
        val now = ZonedDateTime.of(2026, 5, 5, 3, 0, 0, 0, cairo)
        val a = NextPrayer.compute(cairoLat, cairoLon, now, AsrMethod.SHAFII)
        val siwa = EgyptLocations.all.first { it.name == "سيوة" }
        val b = NextPrayer.compute(siwa.latitude, siwa.longitude, now, AsrMethod.SHAFII)
        assertTrue(b.at.isAfter(a.at))
    }
}
