package com.meeqat.prayer.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Dhuhr is called «الجمعة» on a Friday and «الظهر» on every other day, and the label follows the real date of the moment
 * being shown — not a stored one — so the home list, the widget and the notifications all agree on the day.
 */
class FridayNameTest {

    private val zone = ZoneId.of("Africa/Cairo")
    private val friday = LocalDate.of(2026, 12, 18)   // a Friday
    private val monday = LocalDate.of(2026, 12, 14)   // a Monday

    @Test
    fun dhuhrIsFridayOnFridayAndDhuhrOnAnyOtherDay() {
        assertEquals("الجمعة", Prayer.DHUHR.displayName(friday))
        assertEquals("الظهر", Prayer.DHUHR.displayName(monday))
    }

    @Test
    fun everyOtherPrayerKeepsItsOwnName() {
        for (p in Prayer.entries.filter { it != Prayer.DHUHR }) {
            assertEquals("${p.arabicName} must not change on a Friday", p.arabicName, p.displayName(friday))
        }
    }

    @Test
    fun theMomentDecidesTheNameNotAStoredDay() {
        // Two moments, one week apart, through the same call: the name follows the date it is given.
        assertEquals("الجمعة", Prayer.DHUHR.displayName(ZonedDateTime.of(2026, 12, 18, 12, 30, 0, 0, zone)))
        assertEquals("الظهر", Prayer.DHUHR.displayName(ZonedDateTime.of(2026, 12, 19, 12, 30, 0, 0, zone)))
    }

    @Test
    fun theWidgetsRowsAndItsNextLineFollowTheDay() {
        val settings = com.meeqat.prayer.data.AppSettings(
            locationMode = com.meeqat.prayer.data.LocationMode.MANUAL,
            manualLocation = com.meeqat.prayer.data.SavedLocation(
                "ديرب نجم، الشرقية", "", 30.7530, 31.4570, com.meeqat.prayer.data.LocationSource.CUSTOM
            )
        )
        fun data(date: java.time.LocalDate) = com.meeqat.prayer.widget.WidgetDataFactory.compute(
            settings, ZonedDateTime.of(date, java.time.LocalTime.of(11, 40), zone)
        )
        val fridayRows = data(friday).seven.map { it.name }
        val mondayRows = data(monday).seven.map { it.name }
        org.junit.Assert.assertTrue("the Friday widget row must read «الجمعة»: $fridayRows", fridayRows.contains("الجمعة"))
        org.junit.Assert.assertFalse("and not «الظهر»: $fridayRows", fridayRows.contains("الظهر"))
        org.junit.Assert.assertTrue("the Monday widget row must read «الظهر»: $mondayRows", mondayRows.contains("الظهر"))
        org.junit.Assert.assertFalse("and not «الجمعة»: $mondayRows", mondayRows.contains("الجمعة"))
        // The next-prayer line follows the same rule.
        org.junit.Assert.assertEquals("الجمعة", data(friday).targetName)
        org.junit.Assert.assertEquals("الظهر", data(monday).targetName)
    }
}

/** The Friday rule where he reads it in words: the reminder's own line, its title, and the phrase that plays. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class FridayReminderTextTest {

    private val zone = ZoneId.of("Africa/Cairo")
    private val friday = ZonedDateTime.of(2026, 12, 18, 12, 30, 0, 0, zone)
    private val monday = ZonedDateTime.of(2026, 12, 14, 12, 30, 0, 0, zone)

    private fun reminder(at: ZonedDateTime) = com.meeqat.prayer.domain.AlertEvent(
        com.meeqat.prayer.domain.Prayer.DHUHR, true, 10, at.toInstant().minusSeconds(600), at.toInstant(),
        com.meeqat.prayer.data.AlertSound.NOTIFICATION
    )

    @Test
    fun theReminderLineSaysFridayOnFriday() {
        val line = com.meeqat.prayer.notify.NotificationHelper.body(reminder(friday), zone, false, true)
        org.junit.Assert.assertTrue("the Friday reminder line must name «الجمعة»: $line", line.contains("الجمعة"))
        org.junit.Assert.assertFalse("and must not name «الظهر»: $line", line.contains("الظهر"))
        val title = com.meeqat.prayer.notify.NotificationHelper.title(reminder(friday))
        org.junit.Assert.assertTrue("the title must name «الجمعة»: $title", title.contains("الجمعة"))
    }

    @Test
    fun theReminderLineSaysDhuhrOnEveryOtherDay() {
        val line = com.meeqat.prayer.notify.NotificationHelper.body(reminder(monday), zone, false, true)
        org.junit.Assert.assertTrue("the Monday line must name «الظهر»: $line", line.contains("الظهر"))
        org.junit.Assert.assertFalse("and not «الجمعة»: $line", line.contains("الجمعة"))
    }

    @Test
    fun thePhraseThatPlaysOnFridayIsTheBundledFridayClip() {
        // The bundle carries «صلاة الجمعة بعد قليل» (pre_07); on a Friday that is the Dhuhr reminder's default phrase.
        org.junit.Assert.assertEquals(
            com.meeqat.prayer.data.ReminderLibrary.FRIDAY_DHUHR,
            com.meeqat.prayer.data.ReminderLibrary.defaultFor(com.meeqat.prayer.domain.Prayer.DHUHR, friday.toLocalDate())
        )
        org.junit.Assert.assertEquals(
            "pre_03",
            com.meeqat.prayer.data.ReminderLibrary.defaultFor(com.meeqat.prayer.domain.Prayer.DHUHR, monday.toLocalDate())
        )
        // A phrase he chose himself still wins.
        val chosen = com.meeqat.prayer.data.AppSettings(
            alerts = mapOf(
                com.meeqat.prayer.domain.Prayer.DHUHR to com.meeqat.prayer.data.PrayerAlert(reminderSoundId = "pre_06")
            )
        )
        org.junit.Assert.assertEquals("pre_06", chosen.reminderSoundFor(com.meeqat.prayer.domain.Prayer.DHUHR, friday))
    }
}
