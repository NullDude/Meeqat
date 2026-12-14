package com.meeqat.prayer.domain

import java.time.ZonedDateTime
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sky card must never be empty.
 *
 * He reported an empty card on the evening of 27 Jumada al-Akhira 1448: after العشاء the sky showed stars and
 * nothing else. The Moon was a 4% waning crescent about 60 degrees below the horizon at that hour, which is
 * astronomically right, so the fault is not the calculation: the card drew nothing at all instead of keeping the
 * Moon (or at least its arc) on the line. This test pins the rule down for every hour of every day of a lunar
 * month, in both sky styles, so no later change can bring the empty card back.
 */
class SkyNeverEmptyTest {

    private val lat = 30.0444
    private val lon = 31.2357

    private fun dayTimes(date: java.time.LocalDate): DayTimes =
        PrayerCalculator.calculate(lat, lon, date, PrayerCalculator.CAIRO, AsrMethod.SHAFII)

    private fun sceneAt(now: ZonedDateTime, style: SkyStyle): SkyScene {
        val yesterday = dayTimes(now.toLocalDate().minusDays(1))
        val today = dayTimes(now.toLocalDate())
        val tomorrow = dayTimes(now.toLocalDate().plusDays(1))
        return SkyScene.at(now, lat, lon, yesterday, today, tomorrow, style)
    }

    /** Every hour of a full lunar month, both styles: there is always something to draw. */
    @Test
    fun everyHourOfALunarMonthDrawsSomething() {
        val start = java.time.LocalDate.of(2026, 11, 10)
        var day = 0
        while (day < 30) {
            val date = start.plusDays(day.toLong())
            for (hour in 0..23) {
                val now = date.atTime(hour, 0).atZone(PrayerCalculator.CAIRO)
                for (style in SkyStyle.entries) {
                    val s = sceneAt(now, style)
                    assertTrue(
                        "empty sky at $now style=$style (sun=${s.sun} moon=${s.moon})",
                        s.sun != null || s.moon != null
                    )
                }
            }
            day++
        }
    }

    /** The exact evening he reported: after العشاء on the night of 6-7 December 2026, when the Moon is far below. */
    @Test
    fun theEveningHeReportedIsNotEmpty() {
        for (hour in 19..23) {
            val now = java.time.LocalDate.of(2026, 12, 6).atTime(hour, 0).atZone(PrayerCalculator.CAIRO)
            for (style in SkyStyle.entries) {
                val s = sceneAt(now, style)
                assertTrue("empty sky at $now style=$style", s.sun != null || s.moon != null)
            }
        }
        for (hour in 0..5) {
            val now = java.time.LocalDate.of(2026, 12, 7).atTime(hour, 0).atZone(PrayerCalculator.CAIRO)
            for (style in SkyStyle.entries) {
                val s = sceneAt(now, style)
                assertTrue("empty sky at $now style=$style", s.sun != null || s.moon != null)
            }
        }
    }

    /** A body that is drawn is never drawn as nothing: the visible part is at least the sliver. */
    @Test
    fun everyDrawnBodyCarriesAVisiblePart() {
        val date = java.time.LocalDate.of(2026, 12, 6)
        for (hour in 0..23) {
            val now = date.atTime(hour, 0).atZone(PrayerCalculator.CAIRO)
            for (style in SkyStyle.entries) {
                val s = sceneAt(now, style)
                s.sun?.let { assertTrue("sun sliver at $now", it.clearance >= SkyScene.MIN_SLIVER) }
                s.moon?.let { assertTrue("moon sliver at $now", it.clearance >= SkyScene.MIN_SLIVER) }
            }
        }
    }
    /**
     * The regression itself. On the night of 27 Jumada al-Akhira 1448 the Moon was about 38 degrees below the horizon
     * at Isha and stayed under the line all night. The old card refused to draw any body whose clearance was below
     * 0.999, so the sky carried stars and nothing else. This pins the rule the card now asks the scene for.
     */
    @Test
    fun aMoonFarBelowTheHorizonIsStillDrawn() {
        assertTrue("a Moon 38 degrees under the line must still be drawn",
            SkyScene.bodyVisible(SkyScene.clearanceFor(-38.0)))
        assertTrue("a Moon just under the line must still be drawn",
            SkyScene.bodyVisible(SkyScene.clearanceFor(-0.5)))
        assertTrue("a Moon on the line must still be drawn",
            SkyScene.bodyVisible(SkyScene.clearanceFor(0.0)))
    }

    /** Whatever the scene carries at night is drawable: no hour may leave the card with nothing on it. */
    @Test
    fun everyNightHourCarriesADrawableMoon() {
        var d = java.time.LocalDate.of(2026, 11, 20)
        val end = d.plusDays(40)
        while (d.isBefore(end)) {
            for (h in 0 until 24) {
                for (style in SkyStyle.values()) {
                    val now = d.atTime(h, 0).atZone(PrayerCalculator.CAIRO)
                    val scene = sceneAt(now, style)
                    if (scene.sun == null) {
                        val moon = scene.moon
                        assertTrue("no moon at $now $style", moon != null)
                        assertTrue("moon not drawable at $now $style", SkyScene.bodyVisible(moon!!.clearance))
                    }
                }
            }
            d = d.plusDays(1)
        }
    }

}
