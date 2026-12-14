package com.meeqat.prayer.notify

import android.app.Application
import android.media.AudioManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The adhan level against a real (shadowed) AudioManager: it goes up for the adhan, comes back when the adhan ends,
 * comes back on the next start after a run that died mid-adhan, and stays where the user put it if he changed it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class AdhanVolumeControllerTest {

    private lateinit var app: Application
    private lateinit var am: AudioManager

    private val stream = AudioManager.STREAM_ALARM

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        am = app.getSystemService(AudioManager::class.java)
        am.setStreamVolume(stream, 2, 0)
    }

    @Test
    fun theLevelGoesUpForTheAdhanAndComesBackWhenItEnds() {
        val before = am.getStreamVolume(stream)
        val controller = AdhanAlarmVolumeController(app)
        val fraction = controller.raise(90)
        assertNotNull(fraction)
        val raised = am.getStreamVolume(stream)
        assertTrue("the alarm stream must be higher during the adhan ($before -> $raised)", raised > before)
        controller.stop("test")
        assertEquals(before, am.getStreamVolume(stream))
    }

    @Test
    fun aRunThatDiedMidAdhanIsPutBackOnTheNextStart() {
        val before = am.getStreamVolume(stream)
        val controller = AdhanAlarmVolumeController(app)
        controller.raise(90)
        assertTrue(am.getStreamVolume(stream) > before)
        // No stop: the process is gone. The next start recovers from what was written before the raise.
        AdhanAlarmVolumeController(app).recoverIfSafe()
        assertEquals(before, am.getStreamVolume(stream))
        // Recovering twice must not move the level a second time.
        AdhanAlarmVolumeController(app).recoverIfSafe()
        assertEquals(before, am.getStreamVolume(stream))
    }

    @Test
    fun aLevelTheUserChangedIsLeftAlone() {
        val controller = AdhanAlarmVolumeController(app)
        controller.raise(90)
        val raised = am.getStreamVolume(stream)
        // The user turns it down during the adhan: the change is his, so the restore must not undo it.
        am.setStreamVolume(stream, 1, 0)
        // The level is watched by a 200 ms poll and by the system-settings observer; advance the clock so the poll runs.
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        controller.stop("test")
        assertEquals(1, am.getStreamVolume(stream))
        assertTrue(raised > 1)
    }

    @Test
    fun theSwitchOffChangesNothing() {
        val before = am.getStreamVolume(stream)
        val controller = AdhanAlarmVolumeController(app)
        val fraction = controller.raise(0)
        assertEquals(null, fraction)
        assertEquals(before, am.getStreamVolume(stream))
    }
}
