package com.meeqat.prayer.notify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/**
 * A reminder the system held back, and the notice that tells him an alert never arrived.
 *
 * A reminder is only useful before its prayer, so a late one is now delivered as long as the prayer has not come; the
 * ten minute limit stays for the adhan and the iqama, because a late adhan is not the prayer. And an alert that is
 * dropped for good is no longer silent: one quiet notification says which prayer it was.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class ReminderLateTest {

    private lateinit var app: Application
    private val zone = PrayerCalculator.CAIRO
    private val day: LocalDate = LocalDate.of(2026, 12, 11)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("meeqat_delivery", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("meeqat_alarm", Context.MODE_PRIVATE).edit().clear().commit()
        DiagLog.clear(app)
    }

    /** Every prayer on its own reminder, [minutes] before it. */
    private fun settings(minutes: Int): AppSettings =
        AppSettings(alerts = Prayer.alertables.associateWith { PrayerAlert(reminderMinutes = minutes, reminderIsCustom = true) })

    private fun plan(s: AppSettings) = AlertPlanner.plan(s, zone, day, 1)

    private fun reminder(s: AppSettings, p: Prayer = Prayer.ISHA): AlertEvent =
        plan(s).first { it.isReminder && it.prayer == p }

    private fun adhan(s: AppSettings, p: Prayer = Prayer.ISHA): AlertEvent =
        plan(s).first { it.prayer == p && !it.isReminder && !it.isIqama }

    private fun fire(s: AppSettings, at: Instant): List<AlertEvent> = AlertReceiver.deliverDue(app, s, at)

    private fun remindersOf(list: List<AlertEvent>) = list.filter { it.isReminder }

    /** The app has armed an alarm before [at], so the missed notice is allowed to speak about that moment. */
    private fun armedSince(at: Instant) {
        app.getSharedPreferences("meeqat_alarm", Context.MODE_PRIVATE).edit()
            .putLong("armed_at", at.toEpochMilli()).commit()
    }

    @Test
    fun aReminderTwentyFiveMinutesLateButBeforeItsPrayerIsDelivered() {
        val s = settings(50)
        val r = reminder(s)
        val at = r.triggerAt.plusSeconds(25 * 60)
        assertTrue("the prayer has not come yet", at.isBefore(r.prayerAt))

        assertEquals(1, remindersOf(fire(s, at)).count { it.prayer == Prayer.ISHA })
        assertTrue(
            "the delay is written down: " + DiagLog.lines(app),
            DiagLog.lines(app).any { it.contains("reminder_late") && it.contains("delay=1500s") }
        )
    }

    @Test
    fun aReminderAfterItsPrayerIsStillNotDelivered() {
        val s = settings(50)
        val r = reminder(s)
        val at = r.prayerAt.plusSeconds(60)
        assertEquals(0, remindersOf(fire(s, at)).count { it.prayer == Prayer.ISHA })
    }

    @Test
    fun anAdhanElevenMinutesLateIsStillDropped() {
        val s = settings(0)
        val a = adhan(s)
        val at = a.triggerAt.plusSeconds(11 * 60)
        assertEquals(0, fire(s, at).count { it.prayer == Prayer.ISHA && !it.isReminder && !it.isIqama })
    }

    @Test
    fun severalMissedAlertsMakeOneNotification() {
        // A reminder an hour before each prayer: by the time Asr is due, Dhuhr's and Asr's reminders have both passed
        // their prayers and both fall inside the six hour window, so two prayers are lost at once.
        val s = settings(60)
        val asr = adhan(s, Prayer.ASR)
        val at = asr.triggerAt.plusSeconds(60)
        armedSince(day.atStartOfDay(zone).toInstant())

        fire(s, at)

        val nm = app.getSystemService(NotificationManager::class.java)
        // The id is fixed, so one notification under it is the proof that several missed alerts did not stack.
        val missed = shadowOf(nm).getNotification(NotificationHelper.ID_MISSED)
        assertTrue("one notification for the several missed alerts", missed != null)
        val text = missed.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        // Dhuhr's name on the day the alert belongs to: on a Friday it reads «الجمعة», which is the same rule the
        // notification follows.
        assertTrue(
            "Dhuhr's reminder was missed too: $text",
            text.contains(Prayer.DHUHR.displayName(asr.prayerAt.atZone(zone)))
        )
        assertTrue("and Asr's: $text", text.contains(Prayer.ASR.arabicName))
        assertTrue(
            "the log names each one: " + DiagLog.lines(app),
            DiagLog.lines(app).count { it.contains("alert_missed") } >= 2
        )
        assertTrue(
            "and the notice itself: " + DiagLog.lines(app),
            DiagLog.lines(app).any { it.contains("missed_notified") }
        )
    }

    @Test
    fun theSameMissedAlertIsReportedOnlyOnce() {
        val s = settings(60)
        val asr = adhan(s, Prayer.ASR)
        val at = asr.triggerAt.plusSeconds(60)
        armedSince(day.atStartOfDay(zone).toInstant())

        fire(s, at)
        val firstCount = DiagLog.lines(app).count { it.contains("alert_missed") }
        DiagLog.clear(app)
        fire(s, at.plusSeconds(30))
        assertEquals("nothing is reported a second time", 0, DiagLog.lines(app).count { it.contains("alert_missed") })
        assertTrue(firstCount >= 2)
    }

    @Test
    fun aFreshInstallIsNotToldItMissedThisMorningsPrayers() {
        val s = settings(60)
        val asr = adhan(s, Prayer.ASR)
        val at = asr.triggerAt.plusSeconds(60)
        // Nothing has ever been armed: no armed_at stamp, so the notice stays quiet.
        fire(s, at)
        val nm = app.getSystemService(NotificationManager::class.java)
        assertTrue(
            "a fresh install says nothing about prayers it never had a chance to deliver",
            shadowOf(nm).getNotification(NotificationHelper.ID_MISSED) == null
        )
    }
}
