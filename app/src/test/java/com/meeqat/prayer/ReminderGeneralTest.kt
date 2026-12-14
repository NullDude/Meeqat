package com.meeqat.prayer

import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.data.ReminderLibrary
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * The general reminder and its per-prayer override, and the two reminder defects behind them.
 *
 * The rule under test, once, in words: a prayer's own reminder wins over the general one for that prayer only; the two
 * are never added together and never both fire; and one never changes the other.
 */
class ReminderGeneralTest {

    private val day = LocalDate.of(2026, 3, 10)

    private fun plan(s: AppSettings, days: Int = 1) =
        AlertPlanner.plan(s, PrayerCalculator.CAIRO, day, days)

    private fun reminders(s: AppSettings) = plan(s).filter { it.isReminder }

    private fun minutesOf(s: AppSettings, p: Prayer) =
        reminders(s).filter { it.prayer == p }.map { it.reminderMinutes }

    /** One prayer with its own minutes, every other prayer on the default (which is off). */
    private fun custom(p: Prayer, minutes: Int, s: AppSettings = AppSettings()): AppSettings =
        s.copy(alerts = s.alerts + (p to s.alertFor(p).copy(reminderMinutes = minutes, reminderIsCustom = true)))

    // ---------- A1: the single decision ----------

    @Test fun thePrayerFollowsTheGeneralValueUntilItIsMadeCustom() {
        val general = AppSettings(generalReminderMinutes = 12)
        assertEquals(12, general.reminderMinutesFor(Prayer.DHUHR))
        assertFalse(general.alertFor(Prayer.DHUHR).reminderIsCustom)

        val own = custom(Prayer.DHUHR, 30, general)
        assertEquals(30, own.reminderMinutesFor(Prayer.DHUHR))
        // Every other prayer still follows the general value.
        assertEquals(12, own.reminderMinutesFor(Prayer.ASR))
    }

    @Test fun customZeroMeansOffForThatPrayerEvenWhileTheGeneralOneIsOn() {
        val s = custom(Prayer.MAGHRIB, 0, AppSettings(generalReminderMinutes = 5))
        assertEquals(0, s.reminderMinutesFor(Prayer.MAGHRIB))
        assertTrue(reminders(s).none { it.prayer == Prayer.MAGHRIB })
        assertTrue(reminders(s).any { it.prayer == Prayer.ISHA })
    }

    // ---------- A5: the example, as one test ----------

    @Test fun theGeneralValueNeverAddsASecondReminderAndOnePrayerCanDiffer() {
        // General 5, Fajr its own 20.
        var s = custom(Prayer.FAJR, 20, AppSettings(generalReminderMinutes = 5))

        // Fajr gets ONE reminder, 20 minutes before, and no 5-minute one beside it.
        assertEquals(listOf(20), minutesOf(s, Prayer.FAJR))
        // The other prayers get ONE reminder each, 5 minutes before. The second Fajr row follows the general value.
        for (p in listOf(Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA, Prayer.FAJR_STANDARD)) {
            assertEquals("$p", listOf(5), minutesOf(s, p))
        }
        // No prayer has two reminders on the same day.
        for (p in Prayer.alertables) assertTrue("$p", minutesOf(s, p).size <= 1)

        // Changing the general value to 10 moves the four prayers and the second Fajr row, and leaves Fajr at 20.
        s = s.copy(generalReminderMinutes = 10)
        assertEquals(listOf(20), minutesOf(s, Prayer.FAJR))
        for (p in listOf(Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA, Prayer.FAJR_STANDARD)) {
            assertEquals("$p", listOf(10), minutesOf(s, p))
        }

        // «استخدم التذكير العام» on Fajr makes it follow again.
        s = s.copy(alerts = s.alerts + (Prayer.FAJR to s.alertFor(Prayer.FAJR).copy(reminderIsCustom = false)))
        assertEquals(listOf(10), minutesOf(s, Prayer.FAJR))

        // «إيقاف» on Fajr is custom with 0: no Fajr reminder at all, the others untouched.
        s = custom(Prayer.FAJR, 0, s)
        assertTrue(reminders(s).none { it.prayer == Prayer.FAJR })
        assertEquals(listOf(10), minutesOf(s, Prayer.DHUHR))
        assertEquals(listOf(10), minutesOf(s, Prayer.ISHA))
    }

    @Test fun settingOneFajrRowLeavesTheOtherAlone() {
        val s = custom(Prayer.FAJR_STANDARD, 25, AppSettings(generalReminderMinutes = 5))
        assertEquals(listOf(25), minutesOf(s, Prayer.FAJR_STANDARD))
        assertEquals(listOf(5), minutesOf(s, Prayer.FAJR))
    }

    @Test fun aPrayerWhoseAlertIsOffMakesNoReminderWhateverTheGeneralValueSays() {
        val off = AppSettings(
            generalReminderMinutes = 10,
            alerts = Prayer.alertables.associateWith { if (it == Prayer.ASR) PrayerAlert(enabled = false) else PrayerAlert() }
        )
        assertTrue(reminders(off).none { it.prayer == Prayer.ASR })
        assertTrue(reminders(off).any { it.prayer == Prayer.DHUHR })
    }

    // ---------- A1: the sound order ----------

    @Test fun theSoundOrderIsOwnThenGeneralThenThePrayersOwnPhrase() {
        // The switch off silences the reminder whatever was chosen.
        assertNull(AppSettings(reminderSoundEnabled = false, generalReminderSoundId = "pre_03").reminderSoundFor(Prayer.ASR))

        // Nothing chosen anywhere: the prayer's own phrase, as before.
        assertEquals(ReminderLibrary.defaultFor(Prayer.ASR), AppSettings().reminderSoundFor(Prayer.ASR))

        // The general phrase beats the prayer's default phrase.
        assertEquals("pre_03", AppSettings(generalReminderSoundId = "pre_03").reminderSoundFor(Prayer.ASR))

        // The prayer's own choice beats the general one.
        val own = AppSettings(
            generalReminderSoundId = "pre_03",
            alerts = mapOf(Prayer.ASR to PrayerAlert(reminderSoundId = "pre_09"))
        )
        assertEquals("pre_09", own.reminderSoundFor(Prayer.ASR))
        // and the general one still applies to every other prayer.
        assertEquals("pre_03", own.reminderSoundFor(Prayer.MAGHRIB))
    }

    // ---------- A3: the migration ----------

    @Test fun aStoredValueWithoutTheNewFlagStaysExactlyAsItWas() {
        // No flag written yet: a value above zero was that prayer's own choice.
        assertTrue(SettingsRepository.migrateReminderIsCustom(null, 20))
        // A stored zero meant off, and following a general zero is off too, so the result is identical.
        assertFalse(SettingsRepository.migrateReminderIsCustom(null, 0))
        // Once the flag exists it is the answer, whatever the minutes are.
        assertFalse(SettingsRepository.migrateReminderIsCustom(false, 20))
        assertTrue(SettingsRepository.migrateReminderIsCustom(true, 0))
    }

    // ---------- B2: a silent reminder when the sound switch is off ----------

    @Test fun theReminderIsSilentWhenTheSoundSwitchIsOff() {
        val quiet = reminders(AppSettings(generalReminderMinutes = 5, reminderSoundEnabled = false))
        assertTrue(quiet.isNotEmpty())
        assertTrue(quiet.all { it.sound == AlertSound.SILENT })
        assertTrue(quiet.all { it.reminderSoundId == null })

        val loud = reminders(AppSettings(generalReminderMinutes = 5))
        assertTrue(loud.all { it.sound == AlertSound.NOTIFICATION })
        assertTrue(loud.all { it.reminderSoundId != null })
    }

    // ---------- A5: one reminder per prayer per day, even when the minutes change ----------

    /**
     * His own sequence from the phone log, which the first version of the day rule got wrong: the reminder is set to
     * 50 minutes, fires, and is then set to 40 and to 37 while both are still ahead of the prayer. Those two are new
     * instructions and must arrive; only a re-plan that would fire at or before the moment already delivered is the
     * same reminder arriving twice.
     */
    @Test fun aReminderSetAgainForALaterMomentStillFires_hisFiftyThenFortyThenThirtySeven() {
        fun maghribReminder(minutes: Int): AlertEvent =
            reminders(custom(Prayer.MAGHRIB, minutes)).single { it.prayer == Prayer.MAGHRIB }

        val fifty = maghribReminder(50)
        val firedAt = fifty.triggerAt.toEpochMilli()          // it went out at 16:04:57 in his log
        val deliveredKeys = setOf(fifty.key)
        val fired = { p: Prayer, _: Instant -> if (p == Prayer.MAGHRIB) firedAt else null }

        // 16:15:27: the 40-minute alarm fires 87 s late and the reminder must be delivered.
        val forty = maghribReminder(40)
        assertTrue(forty.triggerAt.toEpochMilli() > firedAt)
        val due40 = AlertPlanner.due(
            custom(Prayer.MAGHRIB, 40), PrayerCalculator.CAIRO, forty.triggerAt.plusSeconds(87),
            Duration.ofMinutes(10), deliveredKeys, reminderDeliveredAt = fired
        )
        assertTrue(due40.any { it.isReminder && it.prayer == Prayer.MAGHRIB && it.reminderMinutes == 40 })

        // 16:17:11: same for the 37-minute reminder.
        val thirtySeven = maghribReminder(37)
        val due37 = AlertPlanner.due(
            custom(Prayer.MAGHRIB, 37), PrayerCalculator.CAIRO, thirtySeven.triggerAt.plusSeconds(11),
            Duration.ofMinutes(10), deliveredKeys, reminderDeliveredAt = fired
        )
        assertTrue(due37.any { it.isReminder && it.reminderMinutes == 37 })
    }

    @Test fun aReplannedReminderThatWouldFireBeforeTheDeliveredOneIsDropped() {
        // The case the day rule exists for: the 10-minute reminder already went out, and a re-plan to 20 minutes would
        // fire at a moment that has already passed, so it is the same reminder arriving in addition.
        val ten = reminders(custom(Prayer.MAGHRIB, 10)).single { it.prayer == Prayer.MAGHRIB }
        val firedAt = ten.triggerAt.toEpochMilli()
        val twenty = reminders(custom(Prayer.MAGHRIB, 20)).single { it.prayer == Prayer.MAGHRIB }
        assertTrue(twenty.triggerAt.toEpochMilli() < firedAt)
        val due = AlertPlanner.due(
            custom(Prayer.MAGHRIB, 20), PrayerCalculator.CAIRO, twenty.triggerAt.plusSeconds(60),
            Duration.ofMinutes(10), setOf(ten.key),
            reminderDeliveredAt = { p, _ -> if (p == Prayer.MAGHRIB) firedAt else null }
        )
        assertTrue(due.none { it.isReminder })
    }

    @Test fun aChangedValueReplacesTheDaysReminderInsteadOfAddingASecondOne() {
        val at = Instant.parse("2026-03-10T09:00:00Z")
        val five = AlertEvent(Prayer.DHUHR, true, 5, at, at.plusSeconds(300), AlertSound.NOTIFICATION)
        val ten = AlertEvent(Prayer.DHUHR, true, 10, at, at.plusSeconds(600), AlertSound.NOTIFICATION)
        // Same prayer, same day, different minutes: the same reminder as far as delivery is concerned, so the mark of
        // one blocks the other instead of a second reminder arriving.
        assertEquals(five.dayKey, ten.dayKey)
        // A different prayer or a different day is a different reminder.
        assertTrue(five.dayKey != ten.copy(prayer = Prayer.ASR).dayKey)
        assertTrue(five.dayKey != ten.copy(prayerAt = at.plusSeconds(86_400)).dayKey)
    }
}
