package com.meeqat.prayer.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.Prayer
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

/**
 * The permanent notification switches to the next prayer from the prayer alarm itself.
 *
 * The countdown loop sleeps on uptime, which stops in deep sleep, the screen-on check needs the phone in a hand, and
 * the 4004 refresh alarm is an exact-and-allow-while-idle alarm that his own log showed arriving two to three minutes
 * late at night. The prayer alarm is a setAlarmClock alarm and arrived within 0.04 to 1.7 seconds of its time even at
 * night, so every prayer alarm now asks the status service to rebuild the notification, whatever kind of alert it is.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class StatusFromAlertTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("meeqat_delivery", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("meeqat_alarm", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("meeqat_clock", Context.MODE_PRIVATE).edit().clear().commit()
        DiagLog.clear(app)
        shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.clear()
    }

    /**
     * The status setting, with every prayer alert switched to a silent notification so that a prayer which happens to
     * fall due while the test runs cannot start the adhan service and be mistaken for the status refresh.
     */
    private fun settings(ctx: Context = app, statusOn: Boolean, alertsOn: Boolean = true) = runBlocking {
        SettingsRepository(ctx).update {
            it.copy(
                showStatusNotification = statusOn,
                generalAlertSound = AlertSound.NOTIFICATION,
                alerts = Prayer.alertables.associateWith {
                    PrayerAlert(enabled = alertsOn, sound = AlertSound.NOTIFICATION)
                },
                // The iqama is on by default in the shipped app; these tests are about adhan delivery and the status
                // refresh, so it is pinned off here.
                generalIqamaEnabled = false
            )
        }
    }

    /** The intent a prayer alarm carries when it fires: an adhan by default, else a reminder or an iqama. */
    private fun alertIntent(iqama: Boolean = false, reminder: Boolean = false): Intent =
        Intent(app, AlertReceiver::class.java)
            .setAction(AlertReceiver.ACTION_ALERT)
            .putExtra(AlertReceiver.EXTRA_PRAYER, Prayer.ASR.name)
            .putExtra(AlertReceiver.EXTRA_IQAMA, iqama)
            .putExtra(AlertReceiver.EXTRA_REMINDER, reminder)
            .putExtra(AlertReceiver.EXTRA_REMINDER_MIN, if (reminder) 10 else 0)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /**
     * The receiver does its work on a background coroutine, so the request it makes is waited for rather than assumed.
     * Returns the status-refresh start when it happens, or null by [ms] after the alarm.
     */
    // 30s, not 5s: on a loaded one-core build machine the async path sometimes lands after five seconds, and the
    // assertions below are about what eventually happens, not about how fast. The negative case still waits 2s only.
    private fun awaitStatusRefresh(ms: Long = 30_000L): Intent? {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            idle()
            val i = shadowOf(app).nextStartedService
            if (i != null && i.component?.className == PrayerStatusService::class.java.name &&
                i.action == PrayerStatusService.ACTION_REFRESH
            ) return i
            Thread.sleep(25)
        }
        return null
    }

    /** Every refresh alarm the app has armed: the prayer chain's own alarm is not one of them. */
    private fun refreshAlarms() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.filter {
        val i = runCatching { shadowOf(it.operation).savedIntent }.getOrNull()
        i?.action == PrayerStatusService.ACTION_REFRESH
    }

    private fun prayerAlarms() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.filter {
        val i = runCatching { shadowOf(it.operation).savedIntent }.getOrNull()
        i?.action == AlertReceiver.ACTION_ALERT
    }

    // ---- the request itself ---------------------------------------------------------------------

    @Test
    fun anAdhanAlarmAsksTheStatusServiceToRefresh() {
        settings(statusOn = true)
        AlertReceiver().onReceive(app, alertIntent())
        assertNotNull("the prayer alarm asks the status service for the refresh", awaitStatusRefresh())
    }

    @Test
    fun aReminderAlarmAsksForTheRefreshToo() {
        settings(statusOn = true)
        AlertReceiver().onReceive(app, alertIntent(reminder = true))
        assertNotNull("no condition on the event kind", awaitStatusRefresh())
    }

    @Test
    fun anIqamaAlarmAsksForTheRefreshToo() {
        settings(statusOn = true)
        AlertReceiver().onReceive(app, alertIntent(iqama = true))
        assertNotNull("no condition on the event kind", awaitStatusRefresh())
    }

    @Test
    fun withTheStatusSettingOffNoServiceIsStarted() {
        settings(statusOn = false, alertsOn = false)
        AlertReceiver().onReceive(app, alertIntent())
        assertNull("the setting keeps the service away", awaitStatusRefresh(2_000L))
    }

    @Test
    fun theAlarmChainIsStillScheduledWhenTheRefreshIsAskedFor() {
        settings(statusOn = true)
        AlertReceiver().onReceive(app, alertIntent())
        assertNotNull(awaitStatusRefresh())
        assertEquals("exactly one next prayer alarm", 1, prayerAlarms().size)
    }

    // ---- the refresh that follows -----------------------------------------------------------------

    @Test
    fun theRequestedRefreshSwitchesTheNotificationAndLogsOneLine() {
        settings(statusOn = true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        service.onStartCommand(Intent(app, PrayerStatusService::class.java), 0, 0)
        repeat(4) { idle(); Thread.sleep(60) }
        idle()
        DiagLog.clear(app)

        AlertReceiver().onReceive(app, alertIntent())
        val start = awaitStatusRefresh()
        assertNotNull(start)

        // The service does exactly what the 4004 alarm makes it do: rebuild, re-post, re-arm one alarm, keep the loop.
        service.onStartCommand(start, 0, 1)
        repeat(4) { idle(); Thread.sleep(60) }
        idle()

        val lines = DiagLog.lines(app).filter { it.contains("status_refresh") }
        assertEquals("one refresh line for one prayer alarm, was $lines", 1, lines.size)
        assertTrue(
            "and it names the trigger and the coming prayer: $lines",
            lines.single().contains("status_refresh_from_alert") && lines.single().contains("next=")
        )
        assertEquals("still one refresh alarm, re-armed not duplicated", 1, refreshAlarms().size)
    }

    @Test
    fun theRefreshedNotificationStillCountsDownToSomethingAhead() {
        settings(statusOn = true, alertsOn = false)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        service.onStartCommand(Intent(app, PrayerStatusService::class.java), 0, 0)
        repeat(4) { idle(); Thread.sleep(60) }
        idle()

        AlertReceiver().onReceive(app, alertIntent())
        val start = awaitStatusRefresh()
        assertNotNull(start)
        service.onStartCommand(start, 0, 1)
        repeat(4) { idle(); Thread.sleep(60) }
        idle()

        val nm = app.getSystemService(android.app.NotificationManager::class.java)
        val n = shadowOf(nm).getNotification(PrayerStatusService.STATUS_ID)
        assertNotNull("the same notification is on screen again", n)
        assertEquals("still the same id, so it is replaced and not a second notification", 1,
            shadowOf(nm).allNotifications.size)
        assertTrue("and it stays ongoing", n!!.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue("with no sound and no vibration", n.sound == null && n.vibrate == null)
    }

    // ---- failures must not break the chain ---------------------------------------------------------

    /** A context whose alert-state file cannot be read, which is where a broken delivery store would fail. */
    private inner class BrokenDeliveryStore(base: Context) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            if (name == "meeqat_delivery") throw IllegalStateException("delivery store unreadable")
            return super.getSharedPreferences(name, mode)
        }
    }

    @Test
    fun aFailedDeliveryStillSchedulesTheNextAlarmAndStillAsksForTheRefresh() {
        val ctx = BrokenDeliveryStore(app)
        settings(statusOn = true)
        AlertReceiver().onReceive(ctx, alertIntent())

        val end = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < end && DiagLog.lines(app).none { it.contains("deliver_failed") }) {
            idle()
            Thread.sleep(25)
        }
        assertTrue(
            "the delivery failure is logged: " + DiagLog.lines(app),
            DiagLog.lines(app).any { it.contains("deliver_failed") }
        )
        // The alarm is set after the failure is logged, and on a loaded machine the two land in different ticks. The
        // claim is that the chain survives the failure, so wait for it rather than reading it the same instant.
        val alarmBy = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < alarmBy && prayerAlarms().isEmpty()) {
            idle()
            Thread.sleep(25)
        }
        assertTrue("the next alarm is still set", prayerAlarms().isNotEmpty())
        assertNotNull("and the status refresh is still asked for", awaitStatusRefresh())
    }

    /** A context that refuses a foreground service start, as the OS does in the background. */
    private inner class NoForegroundStart(base: Context) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun startForegroundService(service: Intent?): ComponentName? =
            throw IllegalStateException("foreground start refused")
    }

    @Test
    fun aRefusedRefreshIsLoggedAndDoesNotBreakTheAlarmChain() {
        val ctx = NoForegroundStart(app)
        settings(statusOn = true)
        AlertReceiver().onReceive(ctx, alertIntent())

        val end = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < end &&
            DiagLog.lines(app).none { it.contains("status_refresh_from_alert_failed") }
        ) {
            idle()
            Thread.sleep(25)
        }
        val lines = DiagLog.lines(app)
        assertTrue(
            "the failure is logged with the exception class: $lines",
            lines.any { it.contains("status_refresh_from_alert_failed") && it.contains("IllegalStateException") }
        )
        assertTrue("the next alarm was already set", prayerAlarms().isNotEmpty())
    }
}
