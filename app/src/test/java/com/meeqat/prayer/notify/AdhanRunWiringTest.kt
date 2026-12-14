package com.meeqat.prayer.notify

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.data.SoundRef
import com.meeqat.prayer.domain.AdhanRunState
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.Prayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.io.File
import java.time.Instant

/**
 * vc52, Change 1 and its neighbours: the adhan service must be the one that writes the run record and the play state.
 *
 * Before vc52 nothing in the app ever called [AdhanRun.begin] or [AdhanPlayState.set], so the home stop button could
 * never appear and the iqama wait never counted from the real end of the adhan. These tests drive the REAL service
 * (Robolectric's service controller) with a playable file registered in Robolectric's media player, so the assertions
 * are about what the service really does, not about a mock of it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class AdhanRunWiringTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DiagLog.clear(app)
        AdhanPlayState.set(false)
        // The reminder test posts a real notification, which needs the runtime permission on 33.
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { SettingsRepository(app).reset() }
    }

    private fun lines() = DiagLog.lines(app)

    private fun runLines() = lines().filter { it.contains("adhan_run") }

    /** A real file the Robolectric player will accept, registered as playable. */
    private fun playableFile(name: String = "adhan.mp3"): Uri {
        val f = File(app.filesDir, name).apply { writeBytes(ByteArray(64)) }
        val uri = Uri.fromFile(f)
        ShadowMediaPlayer.addMediaInfo(
            DataSource.toDataSource(app, uri, emptyMap<String, String>()),
            ShadowMediaPlayer.MediaInfo(3_000, 0)
        )
        return uri
    }

    private fun settingsFor(uri: Uri?, volumeOn: Boolean = true): AppSettings = AppSettings(
        adhanUri = uri?.toString(),
        adhanEnabled = true,
        generalAlertSound = AlertSound.ADHAN,
        adhanVolumeOn = volumeOn,
        adhanVolumePercent = 100,
        // The iqama plays its own sound; the same file stands in for it so the player can start.
        iqamaGeneralSound = uri?.toString() ?: SoundRef.lib(com.meeqat.prayer.data.IqamaLibrary.DEFAULT_ID)
    )

    private fun intentFor(e: AlertEvent, test: Boolean = false): Intent =
        Intent(app, AdhanService::class.java)
            .putExtra(AdhanTest.EXTRA_TEST, test)
            .putExtra(AlertReceiver.EXTRA_PRAYER, e.prayer.name)
            .putExtra(AlertReceiver.EXTRA_REMINDER, e.isReminder)
            .putExtra(AlertReceiver.EXTRA_REMINDER_MIN, e.reminderMinutes)
            .putExtra(AlertReceiver.EXTRA_TRIGGER, e.triggerAt.toEpochMilli())
            .putExtra(AlertReceiver.EXTRA_PRAYER_AT, e.prayerAt.toEpochMilli())
            .putExtra(AlertReceiver.EXTRA_SOUND, e.sound.name)
            .putExtra(AlertReceiver.EXTRA_IQAMA, e.isIqama)

    /** Lets the service's own coroutine run to the point where the player exists. */
    private fun pump(times: Int = 30) {
        repeat(times) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }
    }

    private fun start(e: AlertEvent, test: Boolean = false): ServiceController<AdhanService> {
        val c = Robolectric.buildService(AdhanService::class.java).create()
        c.get().onStartCommand(intentFor(e, test), 0, 0)
        pump()
        return c
    }

    private fun stopWith(service: AdhanService, reason: String) {
        val m = AdhanService::class.java.getDeclaredMethod(
            "stopPlayback", String::class.java, Boolean::class.javaPrimitiveType
        )
        m.isAccessible = true
        m.invoke(service, reason, false)
    }

    private fun adhanEvent(p: Prayer = Prayer.FAJR, at: Instant = Instant.now()): AlertEvent =
        AlertEvent(p, false, 0, at, at, AlertSound.ADHAN)

    // ---- Change 1: the run is recorded and closed ----

    @Test
    fun aRealAdhanOpensTheRunAndThePlayingState() {
        val uri = playableFile()
        runBlocking { SettingsRepository(app).update { settingsFor(uri) } }
        val at = Instant.now()
        val service = start(adhanEvent(Prayer.FAJR, at)).get()
        assertTrue("the player must own the truth: " + lines(), AdhanPlayState.playing.value)
        assertTrue("the run must be open: " + lines(), AdhanRun.state(app, Prayer.FAJR, at, System.currentTimeMillis()) is AdhanRunState.Playing)
        assertEquals("one begin line, no end line: " + runLines(), 1, runLines().count { it.contains("begin") })
        assertEquals(0, runLines().count { it.contains("end") })
        stopWith(service, "notification")
        assertFalse("stopping must clear the playing state", AdhanPlayState.playing.value)
        assertTrue("the run must be closed: " + runLines(), AdhanRun.state(app, Prayer.FAJR, at, System.currentTimeMillis()) is AdhanRunState.Ended)
        assertTrue("the end line names the reason: " + runLines(), runLines().any { it.contains("end") && it.contains("reason=notification") })
    }

    @Test
    fun aManualTestAdhanPlaysButWritesNoRun() {
        val uri = playableFile()
        runBlocking { SettingsRepository(app).update { settingsFor(uri) } }
        val at = Instant.now()
        val service = start(adhanEvent(Prayer.FAJR, at), test = true).get()
        assertTrue("the home stop button must work for a test too: " + lines(), AdhanPlayState.playing.value)
        assertTrue("no run may be written for a test: " + runLines(), AdhanRun.state(app, Prayer.FAJR, at, System.currentTimeMillis()) is AdhanRunState.None)
        assertEquals(0, runLines().size)
        stopWith(service, "notification")
        assertFalse(AdhanPlayState.playing.value)
        assertEquals("still no run record: " + runLines(), 0, runLines().size)
    }

    @Test
    fun anIqamaPlaysButWritesNoRun() {
        val uri = playableFile()
        runBlocking { SettingsRepository(app).update { settingsFor(uri) } }
        val at = Instant.now()
        val e = AlertEvent(Prayer.DHUHR, false, 10, at, at, AlertSound.ADHAN, isIqama = true)
        val service = start(e).get()
        assertTrue("the stop button covers the iqama too: " + lines(), AdhanPlayState.playing.value)
        assertTrue("no run may be written for an iqama: " + runLines(), AdhanRun.state(app, Prayer.DHUHR, at, System.currentTimeMillis()) is AdhanRunState.None)
        assertEquals(0, runLines().size)
        stopWith(service, "notification")
        assertFalse(AdhanPlayState.playing.value)
    }

    @Test
    fun theNextAlarmIsRePlannedWhenTheAdhanEnds() {
        val uri = playableFile()
        runBlocking { SettingsRepository(app).update { settingsFor(uri) } }
        val service = start(adhanEvent()).get()
        stopWith(service, "completed")
        repeat(40) {
            if (lines().any { it.contains("schedule_after_adhan") }) return@repeat
            Thread.sleep(50)
        }
        assertTrue("the iqama must be planned from the real end: " + lines(), lines().any { it.contains("schedule_after_adhan") })
    }

    @Test
    fun aReplacedAdhanIsClosedBeforeTheNextOneStarts() {
        val uri = playableFile()
        runBlocking { SettingsRepository(app).update { settingsFor(uri) } }
        val first = Instant.now().minusSeconds(60)
        val second = Instant.now()
        val service = start(adhanEvent(Prayer.FAJR, first)).get()
        service.onStartCommand(intentFor(adhanEvent(Prayer.DHUHR, second)), 0, 0)
        pump()
        assertTrue("the first run must be closed: " + runLines(), AdhanRun.state(app, Prayer.FAJR, first, System.currentTimeMillis()) is AdhanRunState.Ended)
        assertTrue("and closed as replaced: " + lines(), lines().any { it.contains("reason=replaced") })
        assertTrue("the second run must be open: " + runLines(), AdhanRun.state(app, Prayer.DHUHR, second, System.currentTimeMillis()) is AdhanRunState.Playing)
        assertTrue("the first level must be put back: " + lines(), lines().any { it.contains("volume_restore") })
    }

    // ---- Change 2: a failed player is released and the alert still arrives ----

    @Test
    fun aFailedPlayerFallsBackToTheNotification() {
        // No media info registered for this file: the player cannot prepare, which is the failure path.
        val f = File(app.filesDir, "broken.mp3").apply { writeBytes(ByteArray(8)) }
        runBlocking { SettingsRepository(app).update { settingsFor(Uri.fromFile(f)) } }
        start(adhanEvent())
        assertTrue("the failure must be logged: " + lines(), lines().any { it.contains("audio_play_failed") })
        assertFalse("nothing is playing", AdhanPlayState.playing.value)
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        assertTrue("the alert must still arrive as a notification: " + lines(), nm.allNotifications.isNotEmpty())
        assertTrue("and the service must say why it stopped: " + lines(), lines().any { it.contains("reason=fallback") })
    }

    // ---- Change 3: the iqama gets the level handling ----

    @Test
    fun anIqamaRaisesAndRestoresTheAlarmLevelWhenTheSwitchIsOn() {
        val uri = playableFile()
        runBlocking { SettingsRepository(app).update { settingsFor(uri, volumeOn = true) } }
        val am = app.getSystemService(AudioManager::class.java)
        am.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        val at = Instant.now()
        val e = AlertEvent(Prayer.DHUHR, false, 10, at, at, AlertSound.ADHAN, isIqama = true)
        val service = start(e).get()
        assertTrue("the iqama must raise the level: " + lines(), lines().any { it.contains("volume_set") })
        assertTrue("the alarm stream must really be up: " + lines(), am.getStreamVolume(AudioManager.STREAM_ALARM) > 0)
        stopWith(service, "completed")
        assertEquals("and put back afterwards", 0, am.getStreamVolume(AudioManager.STREAM_ALARM))
    }

    @Test
    fun anIqamaLeavesTheLevelAloneWhenTheSwitchIsOff() {
        val uri = playableFile()
        runBlocking { SettingsRepository(app).update { settingsFor(uri, volumeOn = false) } }
        val am = app.getSystemService(AudioManager::class.java)
        am.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        val at = Instant.now()
        val e = AlertEvent(Prayer.DHUHR, false, 10, at, at, AlertSound.ADHAN, isIqama = true)
        start(e)
        assertEquals("no raise with the switch off: " + lines(), 0, lines().count { it.contains("volume_set") })
        assertEquals(0, am.getStreamVolume(AudioManager.STREAM_ALARM))
    }

    // ---- Change 4: the defaults, and a saved value that must survive them ----

    @Test
    fun aFreshInstallProtectsTheAdhan() {
        val d = AppSettings()
        assertTrue("the adhan level is on by default", d.adhanVolumeOn)
        assertTrue("the volume-key stop is on by default", d.stopOnVolumeKey)
        assertFalse("the flip stop stays off", d.stopOnFlip)
        assertEquals("the level itself is unchanged", 80, d.adhanVolumePercent)
    }

    @Test
    fun aSavedOffStaysOff() {
        runBlocking {
            SettingsRepository(app).update { it.copy(adhanVolumeOn = false, stopOnVolumeKey = false) }
        }
        val stored = runBlocking { SettingsRepository(app).current() }
        assertFalse("a saved off must not be replaced by the new default", stored.adhanVolumeOn)
        assertFalse(stored.stopOnVolumeKey)
    }

    @Test
    fun theAppsOwnRaiseAndRestoreDoNotStopTheAdhan() {
        val uri = playableFile()
        runBlocking { SettingsRepository(app).update { settingsFor(uri, volumeOn = true) } }
        app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        start(adhanEvent())
        // The service's own raise is a volume change like any other; it must not be taken for the user's press.
        assertTrue("the adhan is still playing after its own raise: " + lines(), AdhanPlayState.playing.value)
        assertEquals("and nothing stopped it by the volume key: " + lines(), 0, lines().count { it.contains("reason=volume_key") })
    }

    // ---- Change 6: the two test buttons ----

    @Test
    fun theIqamaTestButtonStartsTheRealServiceWithAnIqamaEvent() {
        val s = settingsFor(playableFile())
        val e = AdhanTest.iqamaEvent(s)
        assertTrue("the event must be an iqama", e.isIqama)
        assertFalse("and never a reminder", e.isReminder)
        assertTrue("for a prayer that can alert", e.prayer.alertable)
        assertTrue(AdhanTest.startIqama(app, s))
        val started = shadowOf(app).getNextStartedService()
        assertNotNull(started)
        assertTrue("the service must know it is a test", started!!.getBooleanExtra(AdhanTest.EXTRA_TEST, false))
        assertTrue("and that it is an iqama", started.getBooleanExtra(AlertReceiver.EXTRA_IQAMA, false))
        assertTrue("the line the log screen shows: " + lines(), lines().any { it.contains("test_iqama_started") })
    }

    @Test
    fun theReminderTestButtonPostsTheRealReminderAndMarksNothingDelivered() {
        val s = settingsFor(playableFile()).copy(reminderSoundEnabled = true, generalReminderMinutes = 10)
        runBlocking { SettingsRepository(app).update { s } }
        assertTrue(AdhanTest.postTestReminder(app, s))
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        assertTrue(
            "the reminder must use its own channel: " + nm.allNotifications.map { it.channelId },
            nm.allNotifications.any { it.channelId.startsWith("reminder_") }
        )
        assertTrue("and write its line: " + lines(), lines().any { it.contains("test_reminder_started") })
        val p = AdhanTest.nextAlertablePrayer(s)
        assertNull("a test reminder is never marked delivered", AlertState.get(app, p.name))
    }

    @Test
    fun theReminderTestIsSilentWhenTheSoundSwitchIsOff() {
        val s = settingsFor(playableFile()).copy(reminderSoundEnabled = false)
        runBlocking { SettingsRepository(app).update { s } }
        assertTrue(AdhanTest.postTestReminder(app, s))
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        assertTrue("a silent reminder goes to the silent channel", nm.allNotifications.any { it.channelId == NotificationHelper.CH_SILENT })
    }
}
