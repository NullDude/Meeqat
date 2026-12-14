package com.meeqat.prayer.notify

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.Prayer
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * The flip and the volume key stop the adhan, and now the pre-adhan reminder and the iqama too, on the same two switches
 * and with nothing new to learn. His reason: an iqama can fire while he is at the mosque, and it must be possible to
 * silence it without touching the screen.
 *
 * The arming itself is what is checked here: which gestures the service starts for each kind of alert, read from the
 * lines it writes. That a stop then really silences the sound is covered by the wake-lock tests, which call the same stop
 * routine for both reasons.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class StopGesturesForEveryAlertTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DiagLog.clear(app)
    }

    private fun arm(event: AlertEvent, settings: AppSettings): List<String> {
        val service = Robolectric.buildService(AdhanService::class.java).create().get()
        val m = AdhanService::class.java.getDeclaredMethod(
            "armStopGestures", AppSettings::class.java, AlertEvent::class.java
        )
        m.isAccessible = true
        m.invoke(service, settings, event)
        return DiagLog.lines(app)
    }

    private val at: Instant = Instant.parse("2026-12-14T10:00:00Z")

    private fun adhan() = AlertEvent(Prayer.DHUHR, false, 0, at, at, AlertSound.ADHAN, false)
    private fun iqama() = AlertEvent(Prayer.DHUHR, false, 10, at, at, AlertSound.ADHAN, true)
    private fun reminder() = AlertEvent(Prayer.DHUHR, true, 10, at, at, AlertSound.NOTIFICATION, false)

    private fun bothSwitchesOn() = AppSettings(adhanVolumeOn = false, stopOnFlip = true, stopOnVolumeKey = true)

    @Test
    fun theIqamaIsArmedWithTheSameTwoGesturesAsTheAdhan() {
        val lines = arm(iqama(), bothSwitchesOn())
        assertTrue("the volume key must be armed for the iqama: $lines",
            lines.any { it.contains("gestures_armed") && it.contains("kind=iqama") && it.contains("volume_key=on") })
        assertTrue("the flip must be armed for the iqama: $lines",
            lines.any { it.contains("gestures_armed") && it.contains("kind=iqama") && it.contains("flip=on") })
    }

    @Test
    fun theReminderIsArmedWithTheSameTwoGesturesAsTheAdhan() {
        val lines = arm(reminder(), bothSwitchesOn())
        assertTrue("the volume key must be armed for the reminder: $lines",
            lines.any { it.contains("gestures_armed") && it.contains("kind=reminder") && it.contains("volume_key=on") })
        assertTrue("the flip must be armed for the reminder: $lines",
            lines.any { it.contains("gestures_armed") && it.contains("kind=reminder") && it.contains("flip=on") })
    }

    @Test
    fun theAdhanKeepsBothGestures() {
        val lines = arm(adhan(), bothSwitchesOn())
        assertTrue("the adhan keeps the volume key: $lines",
            lines.any { it.contains("gestures_armed") && it.contains("kind=adhan") && it.contains("volume_key=on") })
        assertTrue("the adhan keeps the flip: $lines",
            lines.any { it.contains("gestures_armed") && it.contains("kind=adhan") && it.contains("flip=on") })
    }

    @Test
    fun oneSwitchTurnsTheGestureOffForAllThreeKinds() {
        val settings = AppSettings(adhanVolumeOn = false, stopOnFlip = false, stopOnVolumeKey = false)
        for ((kind, event) in listOf("adhan" to adhan(), "iqama" to iqama(), "reminder" to reminder())) {
            DiagLog.clear(app)
            val lines = arm(event, settings)
            assertTrue("$kind: no flip may be armed: $lines",
                lines.none { it.contains("gestures_armed") && it.contains("kind=$kind") && it.contains("flip=on") })
            assertTrue("$kind: the switch being off is written down: $lines",
                lines.any { it.contains("flip_skipped") && it.contains("kind=$kind") })
        }
    }
}
