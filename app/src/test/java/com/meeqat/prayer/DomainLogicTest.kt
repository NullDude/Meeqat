package com.meeqat.prayer

import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.EgyptLocations
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.Formatting
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

class DomainLogicTest {
    private val zone = PrayerCalculator.CAIRO

    // ---- Locations ----
    @Test fun manualLocationIsNeverReplacedByGps() {
        val manual = EgyptLocations.all.first { it.name == "أسوان" }
        val gps = SavedLocation("قرب القاهرة", "القاهرة", 30.0, 31.2, LocationSource.GPS)
        val s = AppSettings(locationMode = LocationMode.MANUAL, manualLocation = manual, gpsLocation = gps)
        assertEquals(manual, s.activeLocation)
    }

    @Test fun gpsModeUsesFixAndFallsBackToManualWhenNoFix() {
        val manual = EgyptLocations.all.first { it.name == "أسوان" }
        val gps = SavedLocation("قرب القاهرة", "القاهرة", 30.0, 31.2, LocationSource.GPS)
        assertEquals(gps, AppSettings(locationMode = LocationMode.GPS, manualLocation = manual, gpsLocation = gps).activeLocation)
        assertEquals(manual, AppSettings(locationMode = LocationMode.GPS, manualLocation = manual).activeLocation)
    }

    @Test fun withoutPermissionOrChoiceTheAppStillHasLocation() {
        assertEquals(EgyptLocations.DEFAULT, AppSettings().activeLocation)
    }

    @Test fun searchFindsDiyarbNegmWithArabicVariants() {
        assertTrue(EgyptLocations.search("ديرب نجم").any { it.governorate == "الشرقية" })
        assertTrue(EgyptLocations.search("اسوان").any { it.name == "أسوان" })
        assertTrue(EgyptLocations.search("الاسكندريه").any { it.name == "الإسكندرية" })
        assertTrue(EgyptLocations.search("zzzz").isEmpty())
    }

    @Test fun catalogueIsInsideEgyptAndCoversAllGovernorates() {
        assertEquals(27, EgyptLocations.governorates.size)
        assertTrue(EgyptLocations.all.all { EgyptLocations.isInEgypt(it.latitude, it.longitude) })
    }

    @Test fun hijriCorrectionShiftsTheShownDateByWholeDays() {
        val d = java.time.LocalDate.of(2026, 12, 7)
        // the correction is applied to the Gregorian date before conversion, so +1 shows exactly tomorrow's Hijri date
        assertEquals(com.meeqat.prayer.domain.Formatting.hijri(d.plusDays(1), false, 0),
            com.meeqat.prayer.domain.Formatting.hijri(d, false, 1))
        assertEquals(com.meeqat.prayer.domain.Formatting.hijri(d.minusDays(2), false, 0),
            com.meeqat.prayer.domain.Formatting.hijri(d, false, -2))
        assertEquals(com.meeqat.prayer.domain.Formatting.hijri(d, false, 0),
            com.meeqat.prayer.domain.Formatting.hijri(d, false))
        for (x in listOf(java.time.LocalDate.of(2026, 12, 31), java.time.LocalDate.of(2027, 1, 1), java.time.LocalDate.of(2027, 5, 20))) {
            assertTrue(com.meeqat.prayer.domain.Formatting.hijri(x, false, 2) != null)
            assertTrue(com.meeqat.prayer.domain.Formatting.hijri(x, false, -2) != null)
        }
    }

    @Test fun gpsFixIsDescribedByNearestPlace() {
        val (name, gov) = EgyptLocations.describeFix(30.7550, 31.4410)   // a fix near the true Diyarb Najm coordinates
        assertTrue(name.contains("ديرب نجم")); assertEquals("الشرقية", gov)
        assertTrue(!EgyptLocations.isInEgypt(51.5, -0.1))
    }

    // ---- Alerts ----
    // The iqama is on by default in the shipped app; these tests are about adhan and reminder events only, so they
    // pin it off rather than counting iqama events they never meant to assert.
    private fun settings(vararg changes: Pair<Prayer, PrayerAlert>) =
        AppSettings(alerts = Prayer.alertables.associateWith { PrayerAlert() } + changes, generalIqamaEnabled = false)

    @Test fun planHasOneEventPerEnabledPrayerPerDay() {
        val plan = AlertPlanner.plan(settings(), zone, LocalDate.of(2026, 3, 10), 3)
        // A fresh install also reminds ten minutes before every prayer, so the adhan events are what this counts.
        assertEquals(18, plan.count { !it.isReminder })
        assertEquals(plan.size, plan.map { it.key }.distinct().size)
        assertEquals(plan, plan.sortedBy { it.triggerAt })
    }

    @Test fun disabledPrayerHasNoAlert() {
        val plan = AlertPlanner.plan(settings(Prayer.ASR to PrayerAlert(enabled = false)), zone, LocalDate.of(2026, 3, 10), 2)
        assertTrue(plan.none { it.prayer == Prayer.ASR }); assertEquals(10, plan.count { !it.isReminder })
    }

    @Test fun reminderIsScheduledExactlyBeforeThePrayer() {
        for (minutes in listOf(5, 10, 15, 30)) {
            val plan = AlertPlanner.plan(settings(Prayer.MAGHRIB to PrayerAlert(reminderIsCustom = true, reminderMinutes = minutes)), zone, LocalDate.of(2026, 3, 10), 1)
            val r = plan.filter { it.isReminder }.single { it.prayer == Prayer.MAGHRIB }
            val p = plan.single { it.prayer == Prayer.MAGHRIB && !it.isReminder }
            assertEquals(Duration.ofMinutes(minutes.toLong()), Duration.between(r.triggerAt, p.triggerAt))
            assertEquals(Prayer.MAGHRIB, r.prayer)
        }
    }

    @Test fun reminderOfSilentPrayerIsSilentAndAdhanReminderIsNormalNotification() {
        val silent = AlertPlanner.plan(settings(Prayer.FAJR to PrayerAlert(reminderIsCustom = true, reminderMinutes = 10, sound = AlertSound.SILENT, soundIsCustom = true)), zone, LocalDate.of(2026, 3, 10), 1)
        assertEquals(AlertSound.SILENT, silent.filter { it.isReminder }.single { it.prayer == Prayer.FAJR }.sound)
        val adhan = AlertPlanner.plan(settings(Prayer.FAJR to PrayerAlert(reminderIsCustom = true, reminderMinutes = 10, sound = AlertSound.ADHAN, soundIsCustom = true)), zone, LocalDate.of(2026, 3, 10), 1)
        assertEquals(AlertSound.NOTIFICATION, adhan.filter { it.isReminder }.single { it.prayer == Prayer.FAJR }.sound)
    }

    @Test fun fajrAlertTimeComesFromTheCustomSchedule() {
        val s = settings()
        val plan = AlertPlanner.plan(s, zone, LocalDate.of(2026, 9, 5), 1)
        val fajr = plan.single { it.prayer == Prayer.FAJR && !it.isReminder }.triggerAt
        val loc = s.activeLocation
        val t = PrayerCalculator.calculate(loc.latitude, loc.longitude, LocalDate.of(2026, 9, 5), zone)
        assertEquals(t.fajr.toInstant(), fajr)
    }

    @Test fun nextIsStrictlyAfterNowAndRollsToTomorrow() {
        val s = settings()
        val late = ZonedDateTime.of(2026, 3, 10, 23, 30, 0, 0, zone).toInstant()
        val n = AlertPlanner.next(s, zone, late)!!
        // Both Fajr moments alert now, so the first one of tomorrow is الفجر, then الفجر الصادق.
        assertTrue(n.triggerAt.isAfter(late)); assertEquals(Prayer.FAJR_STANDARD, n.prayer)
        assertEquals(11, n.triggerAt.atZone(zone).dayOfMonth)
    }

    @Test fun locationChangeProducesADifferentPlan() {
        val cairo = settings()
        val siwa = EgyptLocations.all.first { it.name == "سيوة" }
        val moved = cairo.copy(locationMode = LocationMode.MANUAL, manualLocation = siwa)
        val now = ZonedDateTime.of(2026, 3, 10, 0, 5, 0, 0, zone).toInstant()
        assertNotEquals(AlertPlanner.next(cairo, zone, now)!!.triggerAt, AlertPlanner.next(moved, zone, now)!!.triggerAt)
    }

    @Test fun allDisabledMeansNoNextAlert() {
        val off = AppSettings(alerts = Prayer.alertables.associateWith { PrayerAlert(enabled = false) }, generalIqamaEnabled = false)
        assertEquals(null, AlertPlanner.next(off, zone, Instant.now()))
    }

    @Test fun planAcrossDstChangeKeepsMonotonicInstantsAndShiftsWallClock() {
        val plan = AlertPlanner.plan(settings(), zone, LocalDate.of(2026, 4, 22), 6).filter { it.prayer == Prayer.DHUHR && !it.isReminder }
        assertEquals(6, plan.size)
        assertEquals(plan, plan.sortedBy { it.triggerAt })
        val offsets = plan.map { it.triggerAt.atZone(zone).offset.totalSeconds }.distinct()
        assertEquals(listOf(7200, 10800), offsets)
    }

    // ---- Formatting ----
    @Test fun formatting() {
        val t = ZonedDateTime.of(2026, 1, 15, 17, 5, 0, 0, zone)
        assertEquals("٥:٠٥ م", Formatting.time(t, false, true))
        assertEquals("17:05", Formatting.time(t, true, false))
        assertEquals("12:00 ص", Formatting.time(t.withHour(0).withMinute(0), false, false))
        assertEquals("01:02:03", Formatting.countdown(Duration.ofSeconds(3723), false))
        assertEquals("00:00:00", Formatting.countdown(Duration.ofSeconds(-5), false))
        assertNotNull(Formatting.hijri(LocalDate.of(2026, 12, 2), true))
        assertTrue(Formatting.gregorian(LocalDate.of(2026, 12, 2), true).contains("ديسمبر"))
    }
}
