package com.meeqat.prayer

import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.EgyptLocations
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.AsrMethod
import com.meeqat.prayer.domain.FajrMode
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class DualFajrTest {
    private val zone = PrayerCalculator.CAIRO
    private val lat = 30.0444
    private val lon = 31.2357
    private fun s(mode: FajrMode) = AppSettings(
        alerts = Prayer.alertables.associateWith { PrayerAlert(sound = AlertSound.NOTIFICATION) }, fajrMode = mode,
        generalIqamaEnabled = false
    )
    private fun minutesOf(z: ZonedDateTime) = z.hour * 60 + z.minute

    @Test fun sevenRowsAreAlwaysComputedInOrderRegardlessOfMode() {
        val t = PrayerCalculator.calculate(lat, lon, LocalDate.of(2026, 12, 21), zone)
        val order = Prayer.entries
        assertEquals(listOf(Prayer.FAJR_STANDARD, Prayer.FAJR, Prayer.SUNRISE, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA), order)
        assertEquals("الفجر", Prayer.FAJR_STANDARD.arabicName)
        assertEquals("الفجر الصادق", Prayer.FAJR.arabicName)
        val times = order.map { t[it] }
        assertEquals(times.sorted(), times)
        assertTrue(order.none { it.arabicName.contains("العوام") })
    }

    @Test fun standardFajrMatchesAlAdhanReference() {
        // AlAdhan, method 5 (Egyptian), Cairo: 21 Dec 2026 = 05:14, 15 Jun 2026 = 04:08, 2 Dec 2026 = 05:02
        for ((d, ref) in listOf(LocalDate.of(2026, 12, 21) to 5 * 60 + 14, LocalDate.of(2026, 6, 15) to 4 * 60 + 8, LocalDate.of(2026, 12, 2) to 5 * 60 + 2)) {
            val t = PrayerCalculator.calculate(lat, lon, d, zone)
            assertTrue("$d got ${t.fajrStandard}", Math.abs(minutesOf(t.fajrStandard) - ref) <= 2)
        }
    }

    @Test fun modeNeverChangesAnyCalculatedTime() {
        // Times come from the calculator only, which does not know the mode. Plans differ only in which events exist.
        val d = LocalDate.of(2026, 3, 10)
        val a = PrayerCalculator.calculate(lat, lon, d, zone)
        val b = PrayerCalculator.calculate(lat, lon, d, zone)
        assertEquals(a, b)
        for (m in FajrMode.entries) {
            val plan = AlertPlanner.plan(s(m), zone, d, 1).filter { !it.isReminder }
            for (e in plan) assertEquals(a[e.prayer].toInstant(), e.prayerAt)
        }
    }

    @Test fun threeModesSelectTheRightFajrEvents() {
        val d = LocalDate.of(2026, 3, 10)
        fun fajrs(m: FajrMode) = AlertPlanner.plan(s(m), zone, d, 1).map { it.prayer }.filter { it == Prayer.FAJR || it == Prayer.FAJR_STANDARD }.toSet()
        assertEquals(setOf(Prayer.FAJR_STANDARD), fajrs(FajrMode.STANDARD_ONLY))
        assertEquals(setOf(Prayer.FAJR_STANDARD, Prayer.FAJR), fajrs(FajrMode.BOTH))
        assertEquals(setOf(Prayer.FAJR), fajrs(FajrMode.SADIQ_ONLY))
    }

    @Test fun otherPrayersAreIdenticalInAllModes() {
        val d = LocalDate.of(2026, 3, 10)
        fun others(m: FajrMode) = AlertPlanner.plan(s(m), zone, d, 5).filter { it.prayer != Prayer.FAJR && it.prayer != Prayer.FAJR_STANDARD }
        assertEquals(others(FajrMode.STANDARD_ONLY), others(FajrMode.BOTH))
        assertEquals(others(FajrMode.BOTH), others(FajrMode.SADIQ_ONLY))
    }

    @Test fun eachFajrIsIndependentlyEnabledAndHasItsOwnSound() {
        val st = s(FajrMode.BOTH).copy(alerts = s(FajrMode.BOTH).alerts +
            (Prayer.FAJR_STANDARD to PrayerAlert(enabled = false)) +
            (Prayer.FAJR to PrayerAlert(sound = AlertSound.ADHAN, audioUri = "content://a/sadiq.mp3")))
        val plan = AlertPlanner.plan(st, zone, LocalDate.of(2026, 3, 10), 1)
        assertTrue(plan.none { it.prayer == Prayer.FAJR_STANDARD })
        assertEquals(AlertSound.ADHAN, plan.single { it.prayer == Prayer.FAJR && !it.isReminder }.sound)
        val st2 = st.copy(adhanUri = "content://g/global.mp3")
        assertEquals("content://a/sadiq.mp3", st2.audioUriFor(Prayer.FAJR))
        assertEquals("content://g/global.mp3", st2.audioUriFor(Prayer.FAJR_STANDARD))
        // with no file of its own, the standard Fajr falls back to the muezzin the app ships with (v31: محمد رفعت)
        assertEquals(com.meeqat.prayer.data.SoundRef.lib(com.meeqat.prayer.data.AdhanLibrary.DEFAULT_ID), st.audioUriFor(Prayer.FAJR_STANDARD))
    }

    @Test fun nextAlertSkipsFajrExcludedByMode() {
        val before = ZonedDateTime.of(2026, 3, 10, 0, 5, 0, 0, zone).toInstant()
        assertEquals(Prayer.FAJR_STANDARD, AlertPlanner.next(s(FajrMode.STANDARD_ONLY), zone, before)!!.prayer)
        assertEquals(Prayer.FAJR_STANDARD, AlertPlanner.next(s(FajrMode.BOTH), zone, before)!!.prayer)
        assertEquals(Prayer.FAJR, AlertPlanner.next(s(FajrMode.SADIQ_ONLY), zone, before)!!.prayer)
    }

    @Test fun changingModeDropsStaleEventsFromThePlan() {
        val now = ZonedDateTime.of(2026, 3, 10, 0, 5, 0, 0, zone).toInstant()
        val keysBoth = AlertPlanner.plan(s(FajrMode.BOTH), zone, LocalDate.of(2026, 3, 10), 3).map { it.key }.toSet()
        val keysSadiq = AlertPlanner.plan(s(FajrMode.SADIQ_ONLY), zone, LocalDate.of(2026, 3, 10), 3).map { it.key }.toSet()
        val stale = keysBoth - keysSadiq
        assertTrue(stale.isNotEmpty() && stale.all { it.startsWith("FAJR_STANDARD|") })
        // Delivery decisions use the fresh plan, so none of the stale keys can be due under the new mode.
        val due = AlertPlanner.due(s(FajrMode.SADIQ_ONLY), zone, now.plusSeconds(6 * 3600), Duration.ofDays(2), emptySet())
        assertTrue(due.none { it.key in stale })
    }

    @Test fun dueReturnsEveryEventAtTheSameInstantAndNeverRepeats() {
        val st = s(FajrMode.BOTH)
        val plan = AlertPlanner.plan(st, zone, LocalDate.of(2026, 3, 10), 1)
        val sadiq = plan.single { it.prayer == Prayer.FAJR && !it.isReminder }
        val now = sadiq.triggerAt.plusSeconds(5)
        val due = AlertPlanner.due(st, zone, now, Duration.ofMinutes(10), emptySet())
        assertEquals(setOf(Prayer.FAJR), due.map { it.prayer }.toSet().intersect(setOf(Prayer.FAJR)))
        val again = AlertPlanner.due(st, zone, now, Duration.ofMinutes(10), due.map { it.key }.toSet())
        assertTrue(again.isEmpty())
        // Both Fajrs due together (device was busy for the whole gap): both are returned.
        val std = plan.single { it.prayer == Prayer.FAJR_STANDARD && !it.isReminder }
        val both = AlertPlanner.due(st, zone, sadiq.triggerAt.plusSeconds(5), Duration.ofMinutes(10 + Duration.between(std.triggerAt, sadiq.triggerAt).toMinutes()), emptySet())
        assertEquals(setOf(Prayer.FAJR_STANDARD, Prayer.FAJR), both.map { it.prayer }.toSet())
    }

    @Test fun veryOldEventsAreNotDue() {
        val st = s(FajrMode.BOTH)
        val now = ZonedDateTime.of(2026, 3, 10, 12, 0, 0, 0, zone).toInstant()
        val due = AlertPlanner.due(st, zone, now, Duration.ofMinutes(10), emptySet())
        assertTrue(due.none { it.prayer == Prayer.FAJR || it.prayer == Prayer.FAJR_STANDARD })
    }

    @Test fun standardAndSadiqAreDifferentAndNeverCrossInTheWholeYear() {
        var minGap = Long.MAX_VALUE; var minDay: LocalDate? = null; var maxGap = 0L
        var d = LocalDate.of(2026, 1, 1)
        while (d.year == 2026) {
            val t = PrayerCalculator.calculate(lat, lon, d, zone)
            val gap = Duration.between(t.fajrStandard, t.fajr).toMinutes()
            if (gap < minGap) { minGap = gap; minDay = d }
            if (gap > maxGap) maxGap = gap
            assertTrue("$d standard must not be after sunrise", t.fajrStandard.isBefore(t.sunrise))
            // Sadiq now comes from the 16.3-degree angle (owner's decision, 7 Dec 2026), not from the deduction table.
            assertTrue("$d Sadiq must be after the 19.5 row", t.fajr.isAfter(t.fajrStandard))
            assertTrue("$d Sadiq must be before sunrise", t.fajr.isBefore(t.sunrise))
            d = d.plusDays(1)
        }
        println("DUALFAJR gap across 2026 (Cairo): min=$minGap min on $minDay, max=$maxGap min")
    }

    @Test fun sameMinuteCollisionKeepsTwoDistinctKeys() {
        // Force identical trigger instants by comparing keys of two events with equal time but different prayers.
        val at = Instant.parse("2026-03-10T03:00:00Z")
        val a = com.meeqat.prayer.domain.AlertEvent(Prayer.FAJR_STANDARD, false, 0, at, at, AlertSound.ADHAN)
        val b = com.meeqat.prayer.domain.AlertEvent(Prayer.FAJR, false, 0, at, at, AlertSound.ADHAN)
        assertNotEquals(a.key, b.key)
    }

    @Test fun planAcrossYearEndAndDstHasNoDuplicatesAndStaysSorted() {
        for (start in listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2026, 4, 22), LocalDate.of(2026, 10, 28), LocalDate.of(2028, 4, 26))) {
            val plan = AlertPlanner.plan(s(FajrMode.BOTH), zone, start, 10)
            assertEquals(plan.size, plan.map { it.key }.distinct().size)
            assertEquals(plan, plan.sortedBy { it.triggerAt })
            assertEquals(10, plan.count { it.prayer == Prayer.FAJR && !it.isReminder })
            assertEquals(10, plan.count { it.prayer == Prayer.FAJR_STANDARD && !it.isReminder })
        }
    }

    @Test fun manyLocationsAndDatesProduceOrderedTimes() {
        var n = 0
        for (loc in EgyptLocations.all) {
            for (d in listOf(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 21), LocalDate.of(2026, 6, 21), LocalDate.of(2026, 9, 23), LocalDate.of(2026, 12, 21))) {
                val t = PrayerCalculator.calculate(loc.latitude, loc.longitude, d, zone)
                val l = Prayer.entries.map { t[it] }
                assertEquals("${loc.name} $d", l.sorted(), l); n++
            }
        }
        println("DUALFAJR ordered-times checks: $n")
    }
}
