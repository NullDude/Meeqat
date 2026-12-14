package com.meeqat.prayer.notify

import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.domain.Formatting
import com.meeqat.prayer.domain.NextTarget
import com.meeqat.prayer.domain.Prayer
import java.time.ZonedDateTime

/**
 * What the persistent notification shows: the coming time, how long is left, and when the next change is due.
 *
 * The next change is the coming time itself, so the service sleeps until then instead of ticking every second.
 */
data class StatusModel(
    val next: Prayer,
    val isTomorrow: Boolean,
    val remainingText: String,
    /** «المغرب · ٤:٥٣ م»: the coming prayer's name and its clock, the line v31 shows under the wordmark. */
    val title: String,
    /** «٢٨ جمادى الآخرة ١٤٤٨ هـ»: v31's second line, in the digits the app is set to. */
    val hijri: String,
    /** Wall-clock milliseconds at which [next] becomes the current time and the notification must be rebuilt. */
    val nextChangeMs: Long,
) {
    companion object {
        fun build(s: AppSettings, now: ZonedDateTime): StatusModel {
            val place = when (s.locationMode) {
                LocationMode.GPS -> s.gpsLocation ?: s.manualLocation
                else -> s.manualLocation ?: s.gpsLocation
            }
            val lat = place?.latitude ?: 30.0444
            val lon = place?.longitude ?: 31.2357
            val target = NextTarget.compute(lat, lon, now, s.asr)
            return StatusModel(
                next = target.next,
                isTomorrow = target.isTomorrow,
                remainingText = Formatting.countdown(target.remaining, s.arabicDigits),
                title = target.next.displayName(target.at) + " · " + Formatting.time(target.at, s.use24Hour, s.arabicDigits),
                hijri = Formatting.hijri(now.toLocalDate(), s.arabicDigits, s.hijriOffsetDays)
                    ?: "التاريخ الهجري غير متاح",
                nextChangeMs = target.at.toInstant().toEpochMilli(),
            )
        }
    }
}
