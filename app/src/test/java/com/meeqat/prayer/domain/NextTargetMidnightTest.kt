package com.meeqat.prayer.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The countdown after العشاء, at the hour the fault was photographed: 23:19 local.
 *
 * The card pointed at tomorrow's الفجر and read «0:40:07 متبقي». Forty minutes and seven seconds is exactly the time
 * left to midnight, so the target instant had been built as tomorrow's date with no time on it: the date rolled over
 * and the prayer's own time was lost. The card must point at tomorrow's الفجر itself.
 *
 * This test exists because the same fault can come back through a build that is not the tree it was written in: it
 * pins the instant, not just the wording, so a rollover that drops the time fails here instead of on his phone.
 */
class NextTargetMidnightTest {

    private val zone = ZoneId.of("Africa/Cairo")
    private val lat = 30.0444 // القاهرة
    private val lon = 31.2357
    private val asr = AsrMethod.SHAFII

    /** The moment in the screenshot. */
    private val now = ZonedDateTime.of(2026, 12, 4, 23, 19, 53, 0, zone)

    @Test
    fun the_target_after_isha_carries_the_prayers_own_time_and_not_midnight() {
        val r = NextTarget.compute(lat, lon, now, asr)
        val tomorrow = PrayerCalculator.calculate(lat, lon, now.toLocalDate().plusDays(1), zone, asr)

        assertTrue(r.isTomorrow)
        assertEquals(0, r.nextIndex)
        assertEquals(now.toLocalDate().plusDays(1), r.at.toLocalDate())
        assertEquals(tomorrow[Prayer.FAJR_STANDARD].toLocalTime(), r.at.toLocalTime())
        assertNotEquals(LocalTime.MIDNIGHT, r.at.toLocalTime())
    }

    @Test
    fun the_countdown_at_2319_runs_to_fajr_and_not_to_midnight() {
        val r = NextTarget.compute(lat, lon, now, asr)
        val midnight = now.toLocalDate().plusDays(1).atStartOfDay(zone)

        assertEquals(Duration.between(now, r.at), r.remaining)
        // The wrong target was midnight, so anything at or under the time to midnight is the fault itself.
        assertTrue(r.remaining > Duration.between(now, midnight))
        assertEquals(20647L, r.remaining.seconds) // 05:44:07
        assertEquals("05:44:07", Formatting.countdown(r.remaining, false))
    }

    @Test
    fun the_widget_card_says_the_same_number_as_the_screen() {
        val settings = com.meeqat.prayer.data.AppSettings(
            locationMode = com.meeqat.prayer.data.LocationMode.MANUAL,
            manualLocation = com.meeqat.prayer.data.SavedLocation(
                "القاهرة", "", lat, lon, com.meeqat.prayer.data.LocationSource.CUSTOM
            )
        )
        val data = com.meeqat.prayer.widget.WidgetDataFactory.compute(settings, now)
        assertEquals("5:44:07", data.targetCountdown)
        assertEquals(20647_000L, data.targetRemainingMillis)
        assertEquals("فجر الغد", data.targetName)
    }
}
