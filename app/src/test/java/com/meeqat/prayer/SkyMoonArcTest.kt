package com.meeqat.prayer

import com.meeqat.prayer.domain.AsrMethod
import com.meeqat.prayer.domain.Astro
import com.meeqat.prayer.domain.PrayerCalculator
import com.meeqat.prayer.domain.SkyScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The Moon on the card's arc, at night, in the hours it is still behind the horizon.
 *
 * The rule he asked for: the Moon keeps its place on its own path even when it has not risen, the part that is under
 * the horizon is never drawn, and what is visible grows a little at a time as it really climbs out. Before this test
 * existed the Moon had no position at all while it was down, so it appeared from nowhere at its rise instead of
 * climbing out of the line the way the sun does.
 */
class SkyMoonArcTest {

    private val zone = ZoneId.of("Africa/Cairo")
    private val lat = 30.5965 // أنشاص الرمل
    private val lon = 31.5021
    private val asr = AsrMethod.SHAFII

    private fun day(d: LocalDate) = PrayerCalculator.calculate(lat, lon, d, zone, asr)

    private fun scene(at: ZonedDateTime): SkyScene {
        val d = at.toLocalDate()
        return SkyScene.at(at, lat, lon, day(d.minusDays(1)), day(d), day(d.plusDays(1)))
    }

    private fun altitude(at: ZonedDateTime) = Astro.moon(at.toInstant(), lat, lon).horizontal.altitudeDeg

    private fun samples(): List<ZonedDateTime> {
        val out = ArrayList<ZonedDateTime>()
        var t = ZonedDateTime.of(2026, 12, 4, 16, 0, 0, 0, zone)
        val end = ZonedDateTime.of(2026, 12, 9, 0, 0, 0, 0, zone)
        while (t.isBefore(end)) {
            out.add(t)
            t = t.plusMinutes(10)
        }
        return out
    }

    @Test
    fun the_moon_has_a_place_on_its_arc_even_while_it_is_below_the_horizon() {
        var below = 0
        samples().forEach { t ->
            val s = scene(t)
            val alt = altitude(t)
            if (!s.bgIsDay && alt < -1.0) {
                below++
                val m = s.moon
                assertNotNull("the moon has no place at $t although it is only $alt below the horizon", m)
                // And that place keeps only the minimum sliver of it above the line.
                assertEquals(SkyScene.MIN_SLIVER, m!!.clearance, 0.0001f)
            }
        }
        assertTrue("no night moment with the moon below the horizon was sampled", below > 0)
    }

    @Test
    fun the_visible_part_is_always_the_real_altitude() {
        samples().forEach { t ->
            val m = scene(t).moon ?: return@forEach
            assertEquals(
                "clearance at $t does not match the real altitude",
                SkyScene.visible(SkyScene.clearanceFor(altitude(t))), m.clearance, 0.0001f
            )
        }
    }

    @Test
    fun the_moon_climbs_out_of_the_line_a_little_at_a_time() {
        // A night crossing of the horizon: hidden ten minutes before it, part of it out after it, and the visible part
        // only ever grows across it. Nothing appears from nowhere.
        val list = samples()
        var found = false
        list.forEachIndexed { i, t ->
            if (found || i + 2 >= list.size) return@forEachIndexed
            val a = scene(t)
            val b = scene(list[i + 2])
            if (a.bgIsDay || b.bgIsDay) return@forEachIndexed
            if (altitude(t) > -1.0 || altitude(list[i + 2]) < 2.0) return@forEachIndexed
            val before = a.moon
            val after = b.moon
            assertNotNull("the moon has no place before its rise at $t", before)
            assertNotNull("the moon has no place after its rise at ${list[i + 2]}", after)
            assertEquals(SkyScene.MIN_SLIVER, before!!.clearance, 0.0001f)
            assertTrue("the moon did not grow out of the line at its rise", after!!.clearance > 0.5f)
            found = true
        }
        assertTrue("no night rise of the moon was sampled in this window", found)
    }
}
