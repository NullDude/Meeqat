package com.meeqat.prayer.notify

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.SettingsRepository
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
 * The permanent status notification must come back the moment it is dismissed. On Android 13 and 14 an ongoing
 * notification can be swiped away and «Clear all» takes it too; until now it only returned at the next prayer, hours
 * later, because nothing but the countdown loop ever posted it again.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class StatusRepostTest {

    private lateinit var app: Application
    private lateinit var nm: NotificationManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        nm = app.getSystemService(NotificationManager::class.java)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { SettingsRepository(app).reset() }
        DiagLog.clear(app)
    }

    private fun setStatus(on: Boolean) = runBlocking {
        SettingsRepository(app).update { it.copy(showStatusNotification = on) }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /**
     * The work is queued on the main dispatcher and reads the settings on another thread, so the main looper has to be
     * given a few turns before what it posted can be read back.
     */
    private fun settle() {
        repeat(4) {
            idle()
            Thread.sleep(60)
        }
        idle()
    }

    private fun startNormal(service: PrayerStatusService) {
        service.onStartCommand(Intent(app, PrayerStatusService::class.java), 0, 0)
        settle()
    }

    private fun repostIntent() =
        Intent(app, PrayerStatusService::class.java).setAction(PrayerStatusService.ACTION_REPOST)

    private fun repost(service: PrayerStatusService) {
        service.onStartCommand(repostIntent(), 0, 1)
        settle()
    }

    /** What a delete intent would run: the service, with the re-post action. */
    private fun assertRepostIntent(pi: PendingIntent?) {
        assertNotNull("a delete intent must be set", pi)
        val saved: Intent = shadowOf(pi).savedIntent
        assertEquals(PrayerStatusService::class.java.name, saved.component?.className)
        assertEquals(PrayerStatusService.ACTION_REPOST, saved.action)
    }

    @Test
    fun bothThePlaceholderAndTheRealNotificationCarryTheRepostIntent() {
        setStatus(true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()

        // The placeholder: what startForeground got before any refresh ran.
        val m = PrayerStatusService::class.java.getDeclaredMethod("startForegroundCompat").apply { isAccessible = true }
        m.invoke(service)
        assertRepostIntent(shadowOf(service).lastForegroundNotification.deleteIntent)

        // The real one, built from the model and posted on the status channel.
        startNormal(service)
        assertRepostIntent(shadowOf(nm).getNotification(PrayerStatusService.STATUS_ID).deleteIntent)
    }

    @Test
    fun dismissingItBringsItBackWhenTheSettingIsOn() {
        setStatus(true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        startNormal(service)
        assertNotNull(shadowOf(nm).getNotification(PrayerStatusService.STATUS_ID))

        // The user swipes it away.
        nm.cancel(PrayerStatusService.STATUS_ID)
        assertNull(shadowOf(nm).getNotification(PrayerStatusService.STATUS_ID))

        repost(service)
        assertNotNull("it must be back", shadowOf(nm).getNotification(PrayerStatusService.STATUS_ID))
        assertTrue(
            "and the log says so: " + DiagLog.lines(app),
            DiagLog.lines(app).any { it.contains("status_notification_dismissed_reposted") }
        )
    }

    @Test
    fun itStaysGoneWhenTheSettingIsOff() {
        setStatus(true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        startNormal(service)

        setStatus(false)
        nm.cancel(PrayerStatusService.STATUS_ID)
        repost(service)

        assertNull("the setting keeps it away", shadowOf(nm).getNotification(PrayerStatusService.STATUS_ID))
        assertTrue(
            "and the service says why it stopped: " + DiagLog.lines(app),
            DiagLog.lines(app).any { it.contains("status_service_stopped") && it.contains("setting off") }
        )
        assertTrue("the service is stopped", shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun aSystemThatKeepsDismissingItIsThrottled() {
        setStatus(true)
        val service = Robolectric.buildService(PrayerStatusService::class.java).create().get()
        startNormal(service)

        // Six re-posts inside one ten second window: the sixth is refused, and the line is written once. The commands
        // are handed over back to back, without letting the clock move between them, which is what the window measures.
        repeat(6) { service.onStartCommand(repostIntent(), 0, 1) }
        settle()

        val throttles = DiagLog.lines(app).count { it.contains("status_repost_throttled") }
        assertEquals("one line, not one per attempt", 1, throttles)
        assertEquals("five re-posts went through", 5, DiagLog.lines(app).count { it.contains("status_notification_dismissed_reposted") })
    }
}
