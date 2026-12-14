package com.meeqat.prayer.notify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.ThemeMode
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
 * The quiet «فاتك تنبيه» notice: when it may speak, and when it must stay quiet.
 *
 * Two things went wrong on his phone on 13 December, and both are decided here:
 *  1. The general reminder and the general iqama were switched on after 14:20, and at 14:26 the app announced that
 *     Dhuhr's 11:29 reminder and 12:02 iqama had been missed. They had never been in the plan while they were due:
 *     an alert is missed only if the plan in force at its time already contained it, so the notice may not speak
 *     about anything that fell due before the last plan change.
 *  2. The same Dhuhr notice came back at 16:45. The reported identity used to be the exact key, which carries the
 *     minutes, so any change of the reminder lead or the iqama wait minted a "new" alert for a prayer already
 *     reported. The mark is now the prayer, the kind and the day, so one prayer is reported once.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class MissedReportTest {

    private lateinit var app: Application
    private val zone = PrayerCalculator.CAIRO
    private val day: LocalDate = LocalDate.of(2026, 12, 13)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("meeqat_delivery", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("meeqat_alarm", Context.MODE_PRIVATE).edit().clear().commit()
        DiagLog.clear(app)
    }

    private fun plan(s: AppSettings): List<AlertEvent> = AlertPlanner.plan(s, zone, day, 1)

    private fun prayer(s: AppSettings, p: Prayer): AlertEvent =
        plan(s).first { it.prayer == p && !it.isReminder && !it.isIqama }

    private fun fire(s: AppSettings, at: Instant): List<AlertEvent> = AlertReceiver.deliverDue(app, s, at)

    private fun missedLines() = DiagLog.lines(app).filter { it.contains("alert_missed") }

    private fun armedSince(at: Instant) {
        app.getSharedPreferences("meeqat_alarm", Context.MODE_PRIVATE).edit()
            .putLong("armed_at", at.toEpochMilli()).commit()
    }

    private fun planSince(at: Instant) {
        app.getSharedPreferences("meeqat_alarm", Context.MODE_PRIVATE).edit()
            .putLong("plan_since", at.toEpochMilli()).commit()
    }

    private fun missedNotification(): Notification? =
        shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(NotificationHelper.ID_MISSED)

    @Test
    fun aSettingSwitchedOnAfterItsTimeIsNotAnAlertTheAppMissed() {
        val s = AppSettings(generalReminderMinutes = 10, generalIqamaEnabled = true, generalIqamaWaitMinutes = 10)
        val asr = prayer(s, Prayer.ASR)
        armedSince(day.atStartOfDay(zone).toInstant())
        // The general reminder and the iqama were switched on ten minutes before Asr, hours after Dhuhr's own.
        planSince(asr.triggerAt.minusSeconds(10 * 60))

        fire(s, asr.triggerAt.plusSeconds(60))

        assertTrue(
            "nothing about Dhuhr: it was never in the plan while it was due. " + DiagLog.lines(app),
            missedLines().none { it.contains("DHUHR") }
        )
        assertTrue(
            "but Asr's own reminder, which was in the plan and did not arrive, is still named: " + DiagLog.lines(app),
            missedLines().any { it.contains("ASR") }
        )
        val text = missedNotification()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        assertTrue("the notice does not name Dhuhr: $text", !text.contains(Prayer.DHUHR.arabicName))
    }

    @Test
    fun aPrayerIsReportedOnceEvenWhenItsMinutesChange() {
        val first = AppSettings(generalIqamaEnabled = true, generalIqamaWaitMinutes = 10)
        val dhuhr = prayer(first, Prayer.DHUHR)
        // Forty minutes after the adhan: the adhan and the ten minute iqama are both past and neither was delivered.
        val at = dhuhr.triggerAt.plusSeconds(40 * 60)
        armedSince(day.atStartOfDay(zone).toInstant())
        planSince(day.atStartOfDay(zone).toInstant())

        fire(first, at)
        assertTrue("Dhuhr is reported the first time: " + DiagLog.lines(app), missedLines().any { it.contains("DHUHR") })

        DiagLog.clear(app)
        // He changes the iqama wait: the exact key changes, the prayer, kind and day do not.
        val second = first.copy(generalIqamaWaitMinutes = 15)
        fire(second, at.plusSeconds(60))
        assertEquals(
            "the same prayer, kind and day are never reported twice: " + DiagLog.lines(app),
            0, missedLines().count { it.contains("DHUHR") }
        )
    }

    @Test
    fun aGenuineMissIsStillReported() {
        val s = AppSettings(generalReminderMinutes = 10)
        val dhuhr = prayer(s, Prayer.DHUHR)
        armedSince(day.atStartOfDay(zone).toInstant())
        planSince(day.atStartOfDay(zone).toInstant())

        // Eleven minutes after the adhan: past the ten minute limit, and never delivered.
        fire(s, dhuhr.triggerAt.plusSeconds(11 * 60))

        assertTrue("the adhan really was missed: " + DiagLog.lines(app), missedLines().any { it.contains("DHUHR") })
    }

    @Test
    fun thePlanStampMovesOnlyWhenThePlanChanges() {
        val s = AppSettings()
        AlarmScheduler(app).scheduleNext(s, Instant.now())
        val first = AlarmScheduler.planSince(app)
        assertTrue("the first schedule writes the stamp", first > 0)

        Thread.sleep(5)
        AlarmScheduler(app).scheduleNext(s, Instant.now())
        assertEquals("the same settings do not move it", first, AlarmScheduler.planSince(app))

        Thread.sleep(5)
        AlarmScheduler(app).scheduleNext(s.copy(generalReminderMinutes = 0), Instant.now())
        val afterPlanChange = AlarmScheduler.planSince(app)
        assertTrue("a plan change moves it", afterPlanChange > first)

        Thread.sleep(5)
        AlarmScheduler(app).scheduleNext(s.copy(generalReminderMinutes = 0, theme = ThemeMode.DARK), Instant.now())
        assertEquals("a theme change is not a plan change", afterPlanChange, AlarmScheduler.planSince(app))
    }
}
