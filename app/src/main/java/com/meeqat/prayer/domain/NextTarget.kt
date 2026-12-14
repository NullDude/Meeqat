package com.meeqat.prayer.domain

import java.time.Duration
import java.time.ZonedDateTime

/**
 * The next time a countdown should point at, from the seven times on the card.
 *
 * Unlike [NextPrayer], which walks the adhans only, this list includes الشروق: the card shows a countdown to the next
 * *time*, and sunrise is one of them. Adhan alerts stay on adhans and never fire at sunrise, which is a different
 * question answered by [Prayer.alertable].
 *
 * After العشاء the target is tomorrow's الفجر. Before الفجر the target is today's الفجر and the star still sits on
 * yesterday's العشاء.
 */
object NextTarget {

    /** The seven times of the card, in the card's order: الفجر، الفجر الصادق، الشروق، الظهر، العصر، المغرب، العشاء. */
    val ORDER = listOf(
        Prayer.FAJR_STANDARD, Prayer.FAJR, Prayer.SUNRISE, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA
    )

    data class Target(
        /** Index in [ORDER] of the coming time. */
        val nextIndex: Int,
        val at: ZonedDateTime,
        val remaining: Duration,
        /** True when the coming time is tomorrow's الفجر. */
        val isTomorrow: Boolean,
        /** Index in [ORDER] of the last time that has passed, i.e. where the star sits. */
        val currentIndex: Int,
        val today: DayTimes
    ) {
        val next: Prayer get() = ORDER[nextIndex]

        /** The same as [next], named so this reads like [NextPrayer.NextInfo] where a countdown is shown. */
        val prayer: Prayer get() = next
    }

    fun compute(lat: Double, lon: Double, now: ZonedDateTime, asr: AsrMethod): Target {
        val today = PrayerCalculator.calculate(lat, lon, now.toLocalDate(), now.zone, asr)
        var current = -1
        for (i in ORDER.indices) {
            if (!today[ORDER[i]].isAfter(now)) current = i
        }
        for (i in ORDER.indices) {
            val t = today[ORDER[i]]
            if (t.isAfter(now)) {
                return Target(i, t, Duration.between(now, t), false, if (current < 0) ORDER.lastIndex else current, today)
            }
        }
        val tomorrow = PrayerCalculator.calculate(lat, lon, now.toLocalDate().plusDays(1), now.zone, asr)
        // The target is rebuilt from tomorrow's date and the prayer's own time, never taken as a date that has been
        // rolled forward on its own: a rollover that keeps a date and loses the time would point the countdown at
        // midnight, which reads as «0:40:07 متبقي» at 23:19 instead of «5:44:07».
        val tomorrowFajr = tomorrow[ORDER[0]]
        val fajr = ZonedDateTime.of(tomorrowFajr.toLocalDate(), tomorrowFajr.toLocalTime(), now.zone)
        return Target(
            nextIndex = 0,
            at = fajr,
            remaining = Duration.between(now, fajr).let { if (it.isNegative) Duration.ZERO else it },
            isTomorrow = true,
            currentIndex = if (current < 0) ORDER.lastIndex else current,
            today = today
        )
    }
}
