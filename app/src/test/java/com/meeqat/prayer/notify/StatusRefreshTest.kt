package com.meeqat.prayer.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The status notification must always be telling the truth about the coming prayer.
 *
 * The countdown loop sleeps on uptime, which stops while the phone is in deep sleep, so the rebuild could come hours
 * late and the Chronometer, having passed zero, showed a negative countdown («-1:32:41» in his screenshot). A dedicated
 * alarm wakes the service a second after the coming time passes, and the screen coming on checks the same thing.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class StatusRefreshTest {

    private lateinit var app: Application
    private lateinit var nm: NotificationManager
    private lateinit var am: AlarmManager
    private val zone: ZoneId = PrayerCalculator.CAIRO
    private val day: LocalDate = LocalDate.of(2026, 12, 11)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        nm = app.getSystemService(NotificationManager::class.java)
        am = app.getSystemService(AlarmManager::class.java)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(am).scheduledAlarms.clear()
        runBlocking { SettingsRepository(app).reset() }
        DiagLog.clear(app)
    }

    private fun setStatus(on: Boolean) = runBlocking {
        SettingsRepository(app).update { it.copy(showStatusNotification = on) }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun settle() {
        repeat(4) {
            idle()
            Thread.sleep(60)
        }
        idle()
    }

    private fun start(service: PrayerStatusService) {
        service.onStartCommand(Intent(app, PrayerStatusService::class.java), 0, 0)
        settle()
    }

    private fun send(service: PrayerStatusService, action: String) {
        service.onStartCommand(Intent(app, PrayerStatusService::class.java).setAction(action), 0, 1)
        settle()
    }

    /** The refresh alarms only: the prayer chain's own alarms are not part of this. */
    private fun refreshAlarms() = shadowOf(am).scheduledAlarms.filter {
        val i = runCatching { shadowOf(it.operation).savedIntent }.getOrNull()
        i?.action == PrayerStatusService.ACTION_REFRESH
    }

    // ---- the model itself, with a fixed clock ------------------------------------------------

    private fun times() = PrayerCalculator.calculate(30.0444, 31.2357, day, zone, AppSettings().asr)

    @Test
    fun theModelSwitchesToTheNextPrayerTheMomentTheTimePasses() {
        val s = AppSettings()
        val t = times()
        val dhuhr = t[Prayer.DHUHR].toInstant()
        val asr = t[Prayer.ASR].toInstant()
        val maghrib = t[Prayer.MAGHRIB].toInstant()
        val isha = t[Prayer.ISHA].toInstant()

        assertEquals(Prayer.DHUHR, StatusModel.build(s, ZonedDateTime.ofInstant(dhuhr.minusSeconds(60), zone)).next)
        assertEquals(Prayer.ASR, StatusModel.build(s, ZonedDateTime.ofInstant(dhuhr.plusSeconds(1), zone)).next)
        assertEquals(Prayer.MAGHRIB, StatusModel.build(s, ZonedDateTime.ofInstant(asr.plusSeconds(1), zone)).next)
        val afterIsha = StatusModel.build(s, ZonedDateTime.ofInstant(isha.plusSeconds(1), zone))
        assertTrue("after Isha the next prayer is tomorrow's Fajr", afterIsha.isTomorrow)
        assertEquals(Prayer.FAJR_STANDARD, afterIsha.next)
        assertTrue("and its time is still ahead", afterIsha.nextChangeMs > isha.plusSeconds(1).toEpochMilli())
    }

    @Test
    fun aFreshModelAlwaysCountsDownToSomethingInTheFuture() {
        val s = AppSettings()
        val t = times()
        for (p in Prayer.alertables) {
            val at = t[p].toInstant()
            val m = StatusModel.build(s, ZonedDateTime.ofInstant(at.plusSeconds(1), zone))
            assertTrue("after ${p.name} the coming time must be in the future", m.nextChangeMs > at.plusSeconds(1).toEpochMilli())
        }
    }

    // ---- the alarm that wakes the service ------------------------------------------------------

    @Test
    fun postingTheNotificationArmsTheRefreshAlarmForTheComingTime() {
        setStatus(true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        start(service)

        val armed = refreshAlarms()
        assertEquals("exactly one refresh alarm", 1, armed.size)
        val model = StatusModel.build(AppSettings(), ZonedDateTime.now(zone))
        assertTrue(
            "it is armed a second after the coming time, was ${armed.first().triggerAtMs}",
            kotlin.math.abs(armed.first().triggerAtMs - (model.nextChangeMs + 1_000L)) < 120_000L
        )
    }

    @Test
    fun stoppingTheServiceCancelsTheRefreshAlarm() {
        setStatus(true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        start(service)
        assertEquals(1, refreshAlarms().size)

        send(service, PrayerStatusService.ACTION_STOP)
        assertEquals("nothing is left armed", 0, refreshAlarms().size)
    }

    @Test
    fun theRefreshAlarmSwitchesTheNotificationToTheNextPrayer() {
        setStatus(true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        start(service)
        val before = shadowOf(nm).getNotification(PrayerStatusService.STATUS_ID)
        assertNotNull(before)

        send(service, PrayerStatusService.ACTION_REFRESH)

        assertNotNull("it is posted again", shadowOf(nm).getNotification(PrayerStatusService.STATUS_ID))
        assertTrue(
            "and the log names the coming prayer: " + DiagLog.lines(app),
            DiagLog.lines(app).any { it.contains("status_refresh_alarm") && it.contains("next=") }
        )
        assertEquals("still one refresh alarm", 1, refreshAlarms().size)
    }

    @Test
    fun aRefreshWithTheSettingOffPostsNothingAndStopsTheService() {
        setStatus(true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        start(service)

        setStatus(false)
        nm.cancel(PrayerStatusService.STATUS_ID)
        send(service, PrayerStatusService.ACTION_REFRESH)

        assertNull("the setting keeps it away", shadowOf(nm).getNotification(PrayerStatusService.STATUS_ID))
        assertTrue("the service is stopped", shadowOf(service).isStoppedBySelf)
        assertEquals(0, refreshAlarms().size)
    }

    @Test
    fun theScreenComingOnRefreshesOnlyWhenWhatIsShownIsStale() {
        setStatus(true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        start(service)
        val fresh = DiagLog.lines(app).count { it.contains("status_refresh_stale") }

        // A fresh model: the screen coming on changes nothing.
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        settle()
        assertEquals(fresh, DiagLog.lines(app).count { it.contains("status_refresh_stale") })

        // Now pretend the shown model is hours old, which is what deep sleep produces.
        val f = PrayerStatusService::class.java.getDeclaredField("shown").apply { isAccessible = true }
        val shown = f.get(service) as StatusModel
        f.set(service, shown.copy(nextChangeMs = System.currentTimeMillis() - 3_600_000L))
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        settle()

        assertTrue(
            "a stale notification is rebuilt at once: " + DiagLog.lines(app),
            DiagLog.lines(app).count { it.contains("status_refresh_stale") } > fresh
        )
    }
}
