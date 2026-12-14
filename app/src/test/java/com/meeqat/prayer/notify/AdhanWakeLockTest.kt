package com.meeqat.prayer.notify

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/**
 * The adhan must not depend on the screen: the CPU is held from the moment the alarm's service accepts the adhan, before
 * anything is read or prepared, and released on every way out — the notification's stop, the end of the recording, a
 * failure, a lost focus, the flip, the volume key, and the service being destroyed.
 *
 * The lock reports its own state in the line it writes, so the log is the evidence: `acquired held=true`, then
 * `released`. The JVM test environment has no audio decoder, so the sound itself cannot play here; what is tested is the
 * lock around it, which is the part the screen-off case needs.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class AdhanWakeLockTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DiagLog.clear(app)
        runBlocking { SettingsRepository(app).reset() }
    }

    private fun lines() = DiagLog.lines(app)

    private fun lockLines() = lines().filter { it.contains("playback_wakelock") }

    private fun acquired() = lockLines().count { it.contains("acquired") }

    private fun released() = lockLines().count { it.contains("released") }

    /**
     * The service as the alarm starts it. The command is given to the service directly, so the work it queues afterwards
     * has not run: what the assertions see is the state the alarm itself leaves behind.
     */
    private fun started(controller: org.robolectric.android.controller.ServiceController<AdhanService> =
                            Robolectric.buildService(AdhanService::class.java).create()): AdhanService =
        controller.get().also { it.onStartCommand(AdhanTest.startIntent(app), 0, 0) }

    /** The service's own stop routine, called with the reason a real stop would use. */
    private fun stopWith(service: AdhanService, reason: String) {
        val m = AdhanService::class.java.getDeclaredMethod("stopPlayback", String::class.java, Boolean::class.javaPrimitiveType)
        m.isAccessible = true
        m.invoke(service, reason, false)
    }

    @Test
    fun theCpuIsHeldBeforeAnythingElseRuns() {
        started()
        // Nothing the service queued has run yet: no settings read, no player, no audio. The lock is already held.
        assertEquals("the CPU must be held from the moment the adhan is accepted: " + lines(), 1, acquired())
        assertTrue("and held=true must be written: " + lockLines(), lockLines().first().contains("held=true"))
        assertFalse("no stop has happened: " + lines(), lines().any { it.contains("playback_stopped") })
        assertEquals("and nothing released it: " + lockLines(), 0, released())
    }

    @Test
    fun theNotificationStopReleasesTheCpu() {
        val service = started()
        assertEquals(1, acquired())
        // The stop the playing notification's button sends.
        service.onStartCommand(AdhanTest.stopIntent(app), 0, 1)
        assertEquals("the stop must release it: " + lines(), 1, released())
        assertTrue(
            "the stop is the notification's: " + lines(),
            lines().any { it.contains("playback_stopped") && it.contains("reason=notification") }
        )
        assertTrue("and the lock is not held afterwards: " + lockLines(), lockLines().last().contains("released"))
    }

    @Test
    fun destroyingTheServiceReleasesTheCpuEvenWithoutAStop() {
        val controller = Robolectric.buildService(AdhanService::class.java).create()
        started(controller)
        assertEquals(1, acquired())
        controller.destroy()
        assertTrue("destroy must release it: " + lines(), released() >= 1)
        assertTrue("and leave nothing held: " + lockLines(), lockLines().last().contains("released"))
    }

    @Test
    fun everyStopReasonReleasesTheCpu() {
        // Every reason the adhan can stop with, as the code names them.
        val reasons = listOf(
            "notification", "fallback", "completed", "error",
            "focus_lost", "focus_paused_too_long", "flip", "volume_key"
        )
        for (reason in reasons) {
            DiagLog.clear(app)
            val service = started()
            assertEquals("$reason: the lock must be held first: " + lockLines(), 1, acquired())
            stopWith(service, reason)
            assertEquals("$reason: the stop must release it: " + lines(), 1, released())
            assertTrue(
                "$reason: the reason is written: " + lines(),
                lines().any { it.contains("playback_stopped") && it.contains("reason=$reason") }
            )
        }
    }

    @Test
    fun theLockIsNotTakenTwiceWhenTheServiceIsStartedAgain() {
        val service = started()
        // A second start while the first adhan still holds the CPU must not stack locks: one acquire, one release.
        service.onStartCommand(AdhanTest.startIntent(app), 0, 1)
        assertEquals("one lock, not two: " + lockLines(), 1, acquired())
        assertEquals("and nothing has released it yet: " + lockLines(), 0, released())
        stopWith(service, "notification")
        assertEquals("and one release: " + lockLines(), 1, released())
    }
}
