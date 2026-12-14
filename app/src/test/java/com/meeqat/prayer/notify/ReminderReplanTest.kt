package com.meeqat.prayer.notify

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/**
 * A reminder he changes after one has already fired that day.
 *
 * The evening of 11 December, as his log shows it: the Isha reminder was set to 50 minutes and fired at 17:27. He then
 * set it to 47 and to 44 minutes, so it was due again at 17:30 and 17:33, and both were dropped without a single log
 * line. due() allowed them (his rule: a reminder set for a later moment is a new instruction), and then canDeliver()
 * refused them because it fell back to the day mark the 17:27 delivery had written. The reminder is judged by its own
 * key alone now, and a refusal is written down.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class ReminderReplanTest {

    private lateinit var app: Application
    private val day = LocalDate.of(2026, 12, 11)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("meeqat_delivery", Context.MODE_PRIVATE).edit().clear().commit()
        DiagLog.clear(app)
    }

    /** The settings as they are after he sets the Isha reminder to [minutes] minutes before the prayer. */
    private fun settings(minutes: Int): AppSettings {
        val s = AppSettings(generalReminderMinutes = 0)
        return s.copy(
            alerts = s.alerts + (Prayer.ISHA to s.alertFor(Prayer.ISHA)
                .copy(reminderMinutes = minutes, reminderIsCustom = true))
        )
    }

    private fun reminder(minutes: Int): AlertEvent =
        AlertPlanner.plan(settings(minutes), PrayerCalculator.CAIRO, day, 1)
            .first { it.isReminder && it.prayer == Prayer.ISHA }

    /** The alarm firing at [at] with the reminder set to [minutes]. */
    private fun fire(minutes: Int, at: Instant): List<AlertEvent> =
        AlertReceiver.deliverDue(app, settings(minutes), at)

    private fun justAfter(t: Instant) = t.plusSeconds(1)

    private fun ishaReminders(delivered: List<AlertEvent>) =
        delivered.filter { it.isReminder && it.prayer == Prayer.ISHA }

    @Test
    fun aReminderChangedToALaterMomentStillFires() {
        val t50 = reminder(50).triggerAt
        val t47 = reminder(47).triggerAt
        val t44 = reminder(44).triggerAt
        assertTrue("the 47 minute reminder is later than the 50 minute one", t47.isAfter(t50))
        assertTrue("the 44 minute reminder is later than the 47 minute one", t44.isAfter(t47))

        assertEquals("the 50 minute reminder fires at 17:27", 1, ishaReminders(fire(50, justAfter(t50))).size)
        assertEquals("the 47 minute reminder must fire at 17:30", 1, ishaReminders(fire(47, justAfter(t47))).size)
        assertEquals("the 44 minute reminder must fire at 17:33", 1, ishaReminders(fire(44, justAfter(t44))).size)
    }

    @Test
    fun theSameReminderIsNeverDeliveredTwice() {
        val t50 = reminder(50).triggerAt
        assertEquals(1, ishaReminders(fire(50, justAfter(t50))).size)
        assertEquals("the same reminder again is not a second alert", 0, ishaReminders(fire(50, justAfter(t50))).size)
    }

    @Test
    fun aReminderChangedToAnEarlierMomentIsDropped() {
        val t47 = reminder(47).triggerAt
        val t50 = reminder(50).triggerAt
        assertEquals(1, ishaReminders(fire(47, justAfter(t47))).size)
        // Back to 50 minutes: that moment has already gone by and the day's reminder has fired, so it is the same
        // reminder arriving twice, and his rule drops it.
        assertEquals(0, ishaReminders(fire(50, justAfter(t50))).size)
        assertTrue(
            "the drop is written down, with the moment the day's reminder fired: " + DiagLog.lines(app),
            DiagLog.lines(app).any {
                it.contains("reminder_suppressed") && it.contains("R50") && it.contains("fired=") &&
                    !it.contains("fired=unknown")
            }
        )
    }

    @Test
    fun aDeliveryThatDiedHalfWayIsNotDeliveredTwice() {
        // A delivery that stops between the pending mark and the completed one (a crash, a killed process) leaves the
        // reminder pending: the same moment is not delivered again.
        val r47 = reminder(47)
        val now = justAfter(r47.triggerAt)
        assertTrue(AlertState.tryBegin(app, r47, now.toEpochMilli()))
        assertEquals(0, ishaReminders(fire(47, now)).size)
    }

    @Test
    fun fourChangesInOneEveningAllFire() {
        // The attempt count lives on the mark that decides the reminder, so changing the minutes must not spend it: with
        // the day mark it would reach the limit on the fourth change and the reminder would be given up for the day.
        for (minutes in listOf(50, 47, 44, 41)) {
            val at = justAfter(reminder(minutes).triggerAt)
            assertEquals("$minutes minutes must fire", 1, ishaReminders(fire(minutes, at)).size)
        }
        assertTrue(
            "no reminder is given up: " + DiagLog.lines(app),
            DiagLog.lines(app).none { it.contains("GAVE_UP") }
        )
    }

    @Test
    fun thePrayerAndTheIqamaKeepTheDayMark() {
        // A prayer alert that was already delivered is not delivered again when its time is re-planned: that rule is
        // untouched, and it is what the day mark is for.
        val isha = AlertPlanner.plan(settings(0), PrayerCalculator.CAIRO, day, 1)
            .first { it.prayer == Prayer.ISHA && !it.isReminder && !it.isIqama }
        val settings = settings(0)
        assertEquals("the prayer alert fires once", 1,
            AlertReceiver.deliverDue(app, settings, justAfter(isha.triggerAt)).count { it.prayer == Prayer.ISHA && !it.isReminder && !it.isIqama })
        assertEquals("and not again", 0,
            AlertReceiver.deliverDue(app, settings, justAfter(isha.triggerAt)).count { it.prayer == Prayer.ISHA && !it.isReminder && !it.isIqama })
    }
}
