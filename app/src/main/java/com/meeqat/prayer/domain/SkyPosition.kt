package com.meeqat.prayer.domain

import java.time.ZonedDateTime

/**
 * Which body owns the sky right now, and the night window it belongs to.
 *
 * The night that is running now began at the maghrib of the day before, and it ends at this morning's fajr;
 * after today's maghrib the next night starts. The caller passes yesterday, today and tomorrow so that a
 * moment after midnight is placed in the night that began yesterday rather than in today's.
 */
object SkyPosition {

    enum class Body { SUN, MOON }

    data class SkyBody(
        val body: Body,
        /** Maghrib that opened the night in progress, or today's maghrib while the sun is up. */
        val nightStart: ZonedDateTime,
        /** Fajr that closes the night in progress, or tomorrow's fajr while the sun is up. */
        val nightEnd: ZonedDateTime,
        /** How far the night in progress has run: 0 at its maghrib, 1 at its fajr, 0 while the sun is up. */
        val fraction: Float,
    ) {
        val isNight: Boolean get() = body == Body.MOON
    }

    private fun night(now: ZonedDateTime, start: ZonedDateTime, end: ZonedDateTime): SkyBody {
        val total = (end.toEpochSecond() - start.toEpochSecond()).toFloat()
        val f = if (total <= 0f) 0f else ((now.toEpochSecond() - start.toEpochSecond()).toFloat() / total).coerceIn(0f, 1f)
        return SkyBody(Body.MOON, start, end, f)
    }

    fun at(now: ZonedDateTime, yesterday: DayTimes, today: DayTimes, tomorrow: DayTimes): SkyBody {
        val beforeFajr = now.isBefore(today.fajr)
        val afterMaghrib = !now.isBefore(today.maghrib)
        return when {
            beforeFajr -> night(now, yesterday.maghrib, today.fajr)
            afterMaghrib -> night(now, today.maghrib, tomorrow.fajr)
            else -> SkyBody(Body.SUN, today.maghrib, tomorrow.fajr, 0f)
        }
    }
}
