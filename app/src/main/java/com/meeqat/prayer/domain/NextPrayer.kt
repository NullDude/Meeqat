package com.meeqat.prayer.domain

import java.time.Duration
import java.time.ZonedDateTime

data class NextInfo(
    val prayer: Prayer,
    val at: ZonedDateTime,
    val remaining: Duration,
    val today: DayTimes,
    val isTomorrow: Boolean
)

object NextPrayer {
    private val FIVE = listOf(Prayer.FAJR_STANDARD, Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)

    /** Next of the five prayers after [now]; after Isha it is tomorrow's Fajr. Remaining is never negative. */
    fun compute(lat: Double, lon: Double, now: ZonedDateTime, asr: AsrMethod): NextInfo {
        val zone = now.zone
        val today = PrayerCalculator.calculate(lat, lon, now.toLocalDate(), zone, asr)
        for (p in FIVE) {
            val t = today[p]
            if (t.isAfter(now)) return NextInfo(p, t, Duration.between(now, t), today, false)
        }
        val tomorrow = PrayerCalculator.calculate(lat, lon, now.toLocalDate().plusDays(1), zone, asr)
        return NextInfo(Prayer.FAJR_STANDARD, tomorrow.fajrStandard, Duration.between(now, tomorrow.fajrStandard).coerceAtLeast(Duration.ZERO), today, true)
    }

    private fun Duration.coerceAtLeast(min: Duration) = if (this < min) min else this
}
