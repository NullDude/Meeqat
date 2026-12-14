package com.meeqat.prayer.notify

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.EgyptLocations
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.AsrMethod
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class NotificationTests {
    private lateinit var app: Application
    private lateinit var alarms: AlarmManager

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        alarms = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        shadowOf(alarms).scheduledAlarms.clear()
        runBlocking { SettingsRepository(app).reset() }
    }

    private fun scheduled() = shadowOf(alarms).scheduledAlarms

    @Test fun schedulingCreatesExactlyOneAlarmForTheNextEvent() {
        val s = AppSettings()
        val event = AlarmScheduler(app).scheduleNext(s)!!
        assertEquals(1, scheduled().size)
        assertEquals(event.triggerAt.toEpochMilli(), scheduled().single().triggerAtMs)
        assertTrue(event.triggerAt.isAfter(Instant.now()))
    }

    @Test fun reschedulingNeverDuplicatesAlarms() {
        val sch = AlarmScheduler(app)
        repeat(5) { sch.scheduleNext(AppSettings()) }
        assertEquals(1, scheduled().size)
    }

    @Test fun locationChangeReplacesThePendingAlarm() {
        val sch = AlarmScheduler(app)
        val now = Instant.now()
        val a = sch.scheduleNext(AppSettings(), now)!!
        val siwa = EgyptLocations.all.first { it.name == "سيوة" }
        val b = sch.scheduleNext(AppSettings(locationMode = LocationMode.MANUAL, manualLocation = siwa), now)!!
        assertNotEquals(a.triggerAt, b.triggerAt)
        assertEquals(1, scheduled().size)
        assertEquals(b.triggerAt.toEpochMilli(), scheduled().single().triggerAtMs)
    }

    @Test fun disablingEverythingCancelsTheAlarm() {
        val sch = AlarmScheduler(app)
        sch.scheduleNext(AppSettings())
        assertEquals(1, scheduled().size)
        sch.scheduleNext(AppSettings(alerts = Prayer.alertables.associateWith { PrayerAlert(enabled = false) }, generalIqamaEnabled = false))
        assertEquals(0, scheduled().size)
    }

    @Test fun individualPrayerAlertsAndRemindersPickTheEarliestEvent() {
        val sch = AlarmScheduler(app)
        // Only Isha enabled with a 30 min reminder: the next alarm must be a reminder for Isha or Isha itself.
        val s = AppSettings(
            alerts = Prayer.alertables.associateWith { PrayerAlert(enabled = it == Prayer.ISHA, reminderMinutes = if (it == Prayer.ISHA) 30 else 0, reminderIsCustom = it == Prayer.ISHA) },
            // The iqama is on by default in the shipped app; this test is about which adhan or reminder comes first.
            generalIqamaEnabled = false
        )
        val e = sch.scheduleNext(s)!!
        assertEquals(Prayer.ISHA, e.prayer)
        val plan = AlertPlanner.plan(s, PrayerCalculator.CAIRO, Instant.now().atZone(PrayerCalculator.CAIRO).toLocalDate(), 2)
        assertTrue(plan.any { it.isReminder } && plan.any { !it.isReminder })
    }

    @Test fun rebootRecoveryRestoresTheAlarmFromStoredSettings() {
        runBlocking { SettingsRepository(app).update { it.copy(locationMode = LocationMode.MANUAL, manualLocation = EgyptLocations.all.first { l -> l.name == "أسوان" }) } }
        assertEquals(0, scheduled().size) // alarms are wiped by a reboot
        val settings = runBlocking { SettingsRepository(app).current() }
        // The plan is computed either side of the reschedule: if a prayer time falls between the two calls the next
        // alert legitimately moves to the following one, and both answers are the plan's own next alarm.
        val before = AlertPlanner.next(settings, PrayerCalculator.CAIRO, Instant.now())!!
        runBlocking { AlarmScheduler.reschedule(app) } // exactly what SystemEventsReceiver runs for BOOT_COMPLETED
        assertEquals("DIAG " + scheduled().map { a -> a.operation?.let { p -> shadowOf(p).savedIntent?.component?.className } }, 1, scheduled().size)
        val after = AlertPlanner.next(settings, PrayerCalculator.CAIRO, Instant.now())!!
        val got = scheduled().single().triggerAtMs
        assertTrue(
            "the restored alarm must be the plan's next alarm: got $got, plan $before or $after",
            got == before.triggerAt.toEpochMilli() || got == after.triggerAt.toEpochMilli()
        )
    }

    @Test fun systemEventReceiverIsRegisteredForBootTimeAndZoneChanges() {
        val pm = app.packageManager
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            val receivers = pm.queryBroadcastReceivers(Intent(action).setPackage(app.packageName), 0)
            assertTrue("receiver for $action", receivers.any { it.activityInfo.name == SystemEventsReceiver::class.java.name })
        }
    }

    @Test fun postedNotificationHasPrayerNameAndIsNotDuplicated() {
        val at = Instant.now()
        val e = AlertEvent(Prayer.MAGHRIB, false, 0, at, at, AlertSound.NOTIFICATION)
        NotificationHelper.post(app, e, PrayerCalculator.CAIRO, false, false)
        NotificationHelper.post(app, e, PrayerCalculator.CAIRO, false, false)
        val nm = app.getSystemService(NotificationManager::class.java)
        val list = shadowOf(nm).allNotifications
        assertEquals(1, list.size)
        assertEquals("حان الآن وقت المغرب", list.single().extras.getString("android.title"))
    }

    @Test fun reminderNotificationTextAndSilentChannel() {
        val at = Instant.now().plusSeconds(900)
        val e = AlertEvent(Prayer.ASR, true, 15, at.minusSeconds(900), at, AlertSound.SILENT)
        NotificationHelper.post(app, e, PrayerCalculator.CAIRO, true, false)
        val n = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals("اقترب وقت العصر", n.extras.getString("android.title"))
        assertTrue(n.extras.getString("android.text")!!.contains("15"))
        assertEquals(NotificationHelper.CH_SILENT, n.channelId)
    }

    @Test fun channelsAreCreated() {
        NotificationHelper.ensureChannels(app)
        val nm = app.getSystemService(NotificationManager::class.java)
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CH_SOUND))
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CH_SILENT))
        assertNull(nm.getNotificationChannel(NotificationHelper.CH_SILENT).sound)
    }

    @Test fun staleOrOutdatedAlertIsNotDelivered() {
        // An alarm whose trigger time is hours in the past (device was off) must not show or play anything.
        // Every prayer alert is switched off first: delivery is decided from a fresh plan, so a prayer that really is
        // due at the moment this test runs would otherwise be delivered and fail the test for the wrong reason. That
        // happened whenever the clock was within ten minutes of a prayer time.
        runBlocking {
            SettingsRepository(app).update { st ->
                st.copy(
                    generalReminderMinutes = 0,
                    // Every kind of alert is switched off, the iqama included: with the new per-prayer iqama defaults a
                    // prayer's iqama can fall due while this test runs, and that is a real alert, not the stale one.
                    generalIqamaEnabled = false,
                    alerts = st.alerts.mapValues { (_, a) ->
                        a.copy(enabled = false, reminderMinutes = 0, iqamaEnabled = false, iqamaIsCustom = true)
                    }
                )
            }
        }
        val old = Instant.now().minusSeconds(4 * 3600)
        val i = Intent(app, AlertReceiver::class.java).setAction(AlertReceiver.ACTION_ALERT)
            .putExtra(AlertReceiver.EXTRA_PRAYER, Prayer.DHUHR.name).putExtra(AlertReceiver.EXTRA_REMINDER, false)
            .putExtra(AlertReceiver.EXTRA_REMINDER_MIN, 0).putExtra(AlertReceiver.EXTRA_TRIGGER, old.toEpochMilli())
            .putExtra(AlertReceiver.EXTRA_PRAYER_AT, old.toEpochMilli()).putExtra(AlertReceiver.EXTRA_SOUND, AlertSound.ADHAN.name)
        app.sendBroadcast(i)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        Thread.sleep(500)
        assertEquals(0, shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.size)
        // Since vc51 every prayer alarm also asks the permanent notification to rebuild itself; that request is not a
        // delivery. Drain EVERY started service, not only the first one, so a wrong second start cannot hide behind
        // the refresh.
        val started = mutableListOf<String?>()
        while (true) {
            val svc = shadowOf(app).getNextStartedService() ?: break
            started += svc.component?.className
            if (started.size > 20) break
        }
        assertTrue(
            "no adhan is played for a stale alarm, started services were $started",
            started.none { it == AdhanService::class.java.name }
        )
        assertTrue(
            "a stale alarm may only ask the status refresh to run, started services were $started",
            started.all { it == PrayerStatusService::class.java.name }
        )
    }

    @Test fun settingsPersistAcrossRepositoryInstances() {
        val repo = SettingsRepository(app)
        runBlocking {
            repo.update {
                it.copy(
                    asr = AsrMethod.HANAFI, adhanUri = "content://x/y", adhanName = "adhan.mp3",
                    alerts = it.alerts + (Prayer.FAJR to PrayerAlert(true, 15, AlertSound.ADHAN))
                )
            }
        }
        val again = runBlocking { SettingsRepository(app).current() }
        assertEquals(AsrMethod.HANAFI, again.asr)
        assertEquals("adhan.mp3", again.adhanName)
        assertEquals(PrayerAlert(true, 15, AlertSound.ADHAN), again.alertFor(Prayer.FAJR))
        runBlocking { repo.reset() }
        assertEquals(AppSettings().asr, runBlocking { SettingsRepository(app).current() }.asr)
    }

    // ---- Dual Fajr ----
    private fun bothSettings(sound: AlertSound, vararg extra: Pair<Prayer, PrayerAlert>) = AppSettings(
        // The general type decides unless a prayer's own type is marked custom, so both are set here.
        alerts = Prayer.alertables.associateWith { PrayerAlert(sound = sound, soundIsCustom = true) } + extra,
        generalAlertSound = sound,
        fajrMode = com.meeqat.prayer.domain.FajrMode.BOTH,
        // The iqama is on by default in the shipped app; these tests deliver and count adhan events.
        generalIqamaEnabled = false
    )

    private fun fajrInstants(st: AppSettings): Pair<Instant, Instant> {
        val day = java.time.LocalDate.of(2026, 3, 10)
        val plan = AlertPlanner.plan(st.copy(fajrMode = com.meeqat.prayer.domain.FajrMode.BOTH), PrayerCalculator.CAIRO, day, 1).filter { !it.isReminder && !it.isIqama }
        return plan.single { it.prayer == Prayer.FAJR_STANDARD }.triggerAt to plan.single { it.prayer == Prayer.FAJR }.triggerAt
    }

    private fun notifications() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    @Test fun fajrModePersistsAcrossRestart() {
        val repo = SettingsRepository(app)
        runBlocking { repo.update { it.copy(fajrMode = com.meeqat.prayer.domain.FajrMode.BOTH) } }
        assertEquals(com.meeqat.prayer.domain.FajrMode.BOTH, runBlocking { SettingsRepository(app).current().fajrMode })
        runBlocking { repo.update { it.copy(fajrMode = com.meeqat.prayer.domain.FajrMode.STANDARD_ONLY) } }
        assertEquals(com.meeqat.prayer.domain.FajrMode.STANDARD_ONLY, runBlocking { SettingsRepository(app).current().fajrMode })
    }

    @Test fun perFajrAudioFilePersists() {
        val repo = SettingsRepository(app)
        runBlocking { repo.update { it.copy(alerts = it.alerts + (Prayer.FAJR to PrayerAlert(true, 0, AlertSound.ADHAN, "content://x/sadiq.mp3", "sadiq.mp3"))) } }
        val back = runBlocking { SettingsRepository(app).current() }.alertFor(Prayer.FAJR)
        assertEquals("content://x/sadiq.mp3", back.audioUri); assertEquals("sadiq.mp3", back.audioName)
        runBlocking { repo.update { it.copy(alerts = it.alerts + (Prayer.FAJR to it.alertFor(Prayer.FAJR).copy(audioUri = null, audioName = null))) } }
        assertNull(runBlocking { SettingsRepository(app).current() }.alertFor(Prayer.FAJR).audioUri)
    }

    @Test fun bothFajrsAreDeliveredOnceEachAtTheirOwnTime() {
        val st = bothSettings(AlertSound.NOTIFICATION)
        val (std, sadiq) = fajrInstants(st)
        val first = AlertReceiver.deliverDue(app, st, std.plusSeconds(3))
        assertEquals(listOf(Prayer.FAJR_STANDARD), first.map { it.prayer })
        // duplicate broadcast at the same moment: nothing new
        assertTrue(AlertReceiver.deliverDue(app, st, std.plusSeconds(4)).isEmpty())
        val second = AlertReceiver.deliverDue(app, st, sadiq.plusSeconds(3))
        assertEquals(listOf(Prayer.FAJR), second.map { it.prayer })
        assertTrue(AlertReceiver.deliverDue(app, st, sadiq.plusSeconds(9)).isEmpty())
        assertEquals(2, notifications().size)
    }

    @Test fun twoAdhansDueAtOnceStartOnlyOneAudioServiceAndNotifyTheOther() {
        val st = bothSettings(AlertSound.ADHAN).copy(adhanUri = "content://x/global.mp3", adhanEnabled = true)
        val (std, sadiq) = fajrInstants(st)
        val late = sadiq.plusSeconds(2)
        val maxLateOk = java.time.Duration.between(std, late) < AlertReceiver.MAX_LATE
        val delivered = AlertReceiver.deliverDue(app, st, late)
        if (maxLateOk) {
            assertEquals(setOf(Prayer.FAJR_STANDARD, Prayer.FAJR), delivered.map { it.prayer }.toSet())
            assertEquals(1, notifications().size) // the earlier one became a normal notification
            assertNotNull(shadowOf(app).peekNextStartedService())
        } else {
            assertEquals(listOf(Prayer.FAJR), delivered.map { it.prayer })
        }
    }

    @Test fun excludedFajrIsNeverDelivered() {
        val st = bothSettings(AlertSound.NOTIFICATION).copy(fajrMode = com.meeqat.prayer.domain.FajrMode.SADIQ_ONLY)
        val (std, _) = fajrInstants(st)
        assertTrue(AlertReceiver.deliverDue(app, st, std.plusSeconds(3)).none { it.prayer == Prayer.FAJR_STANDARD })
        assertEquals(0, notifications().size)
    }

    @Test fun adhanWithoutAnyFileFallsBackToNormalNotification() {
        val st = bothSettings(AlertSound.ADHAN).copy(adhanUri = null)
        val (std, _) = fajrInstants(st)
        AlertReceiver.deliverDue(app, st, std.plusSeconds(3))
        assertEquals(1, notifications().size)
        assertNull(shadowOf(app).peekNextStartedService())
    }

    @Test fun modeChangeReschedulesSingleAlarmForTheRightFajr() {
        val sched = AlarmScheduler(app)
        val before = Instant.parse("2026-03-09T22:30:00Z") // 00:30 Cairo, 10 Mar 2026
        sched.scheduleNext(bothSettings(AlertSound.NOTIFICATION).copy(fajrMode = com.meeqat.prayer.domain.FajrMode.SADIQ_ONLY), before)
        assertEquals(1, scheduled().size)
        val sadiqAt = scheduled().single().triggerAtTime
        sched.scheduleNext(bothSettings(AlertSound.NOTIFICATION).copy(fajrMode = com.meeqat.prayer.domain.FajrMode.STANDARD_ONLY), before)
        assertEquals(1, scheduled().size)
        assertTrue(scheduled().single().triggerAtTime < sadiqAt) // standard Fajr is earlier than Sadiq
    }
}
