package com.meeqat.prayer.notify

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.FajrMode
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/**
 * Backward clock jumps: the user sets the time back, an alert already delivered becomes pending again ONLY when its
 * real trigger time is in the future again, and it is delivered (and logged "delivered") again. Small corrections,
 * forward jumps and a missing baseline never touch the delivery marks.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class ClockBackTests {
    private lateinit var app: Application
    private val date = LocalDate.of(2026, 3, 10)
    // Notification-only on purpose: these tests are about clock jumps and delivery marks, and a full adhan in a test
    // process has no sound to play. The general default in the app is «أذان كامل»; this keeps the test on its subject.
    private val settings = AppSettings(fajrMode = FajrMode.BOTH, generalAlertSound = AlertSound.NOTIFICATION)

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { SettingsRepository(app).reset() }
        AdhanPlayState.set(false); DiagLog.clear(app)
        app.getSharedPreferences("meeqat_delivery", 0).edit().clear().commit()
        app.getSharedPreferences("meeqat_clock", 0).edit().clear().commit()
    }

    private fun prayerAt(p: Prayer) = AlertPlanner.plan(settings, PrayerCalculator.CAIRO, date, 1)
        .first { it.prayer == p && !it.isReminder && !it.isIqama }.prayerAt
    private fun log() = DiagLog.lines(app).joinToString("\n")
    private fun clockPrefs() = app.getSharedPreferences("meeqat_clock", 0)

    @Test fun schedulingRecordsTheClockBaseline() {
        AlarmScheduler(app).scheduleNext(AppSettings(), Instant.now())
        assertTrue(clockPrefs().contains("last_wall") && clockPrefs().contains("last_rt"))
    }

    @Test fun noBaseline_nothingHappens() {
        assertNull(ClockGuard.backwardByMs(app, 1_000_000L, 500L))
        assertFalse(ClockGuard.checkBackwardJump(app, settings, 1_000_000L, 500L))
        assertFalse(log().contains("clock_back"))
    }

    @Test fun smallBackwardCorrectionIsIgnored() {
        ClockGuard.noteNow(app, wallMs = 1_000_000L, rtMs = 10_000L)
        // monotonic advanced 10 s, wall stepped back 30 s: a 40 s correction, below the 75 s threshold
        assertFalse(ClockGuard.checkBackwardJump(app, settings, 1_000_000L - 30_000L, 10_000L + 10_000L))
        assertFalse(log().contains("clock_back_detected"))
    }

    @Test fun forwardJumpDoesNothing() {
        ClockGuard.noteNow(app, wallMs = 1_000_000L, rtMs = 10_000L)
        assertFalse(ClockGuard.checkBackwardJump(app, settings, 1_000_000L + 7_200_000L, 10_000L + 1_800_000L))
        assertFalse(log().contains("clock_back_detected"))
    }

    /** Delivers Fajr and Dhuhr (both terminal), notes the baseline just after Dhuhr, then jumps the wall clock back to before Dhuhr. */
    private fun deliverThenJumpBack(): Pair<Instant, Instant> {
        val fajr = prayerAt(Prayer.FAJR)
        val dhuhr = prayerAt(Prayer.DHUHR)
        AlertReceiver.deliverDue(app, settings, fajr.plusSeconds(1))
        AlertReceiver.deliverDue(app, settings, dhuhr.plusSeconds(1))
        val rt0 = 1_000_000L
        ClockGuard.noteNow(app, wallMs = dhuhr.plusSeconds(60).toEpochMilli(), rtMs = rt0)
        val jumpedTo = dhuhr.minusSeconds(20 * 60)              // 20 min before Dhuhr, hours after Fajr
        val handled = ClockGuard.checkBackwardJump(app, settings, jumpedTo.toEpochMilli(), rt0 + 5 * 60_000L)
        assertTrue(handled)
        return fajr to dhuhr
    }

    @Test fun backwardJumpReopensOnlyTheEventsFutureAgain() {
        val (fajr, dhuhr) = deliverThenJumpBack()
        // Dhuhr (trigger in the future again): every mark cleared
        val dhuhrEvent = AlertPlanner.plan(settings, PrayerCalculator.CAIRO, date, 1).first { it.prayer == Prayer.DHUHR && !it.isReminder && !it.isIqama }
        assertNull(AlertState.get(app, dhuhrEvent.key))
        assertFalse(AlertState.terminalKeys(app).contains(dhuhrEvent.key) || AlertState.terminalKeys(app).contains(dhuhrEvent.dayKey))
        // Fajr (trigger still in the past): still delivered
        val fajrEvent = AlertPlanner.plan(settings, PrayerCalculator.CAIRO, date, 1).first { it.prayer == Prayer.FAJR && !it.isReminder && !it.isIqama }
        assertEquals(AlertState.S.COMPLETED, AlertState.get(app, fajrEvent.key)!!.state)
        assertTrue(AlertState.terminalKeys(app).contains(fajrEvent.key))
        assertTrue(log().contains("clock_back_detected") && log().contains("clock_back_reopened"))
    }

    @Test fun reopenedEventIsDeliveredAgain_andLoggedDeliveredAgain() {
        val (_, dhuhr) = deliverThenJumpBack()
        val key = AlertPlanner.plan(settings, PrayerCalculator.CAIRO, date, 1).first { it.prayer == Prayer.DHUHR && !it.isReminder && !it.isIqama }.key
        assertEquals(1, DiagLog.lines(app).count { it.contains("delivered") && it.contains(key) })
        // time reaches Dhuhr once more: the reopened event is delivered again
        val again = AlertReceiver.deliverDue(app, settings, dhuhr.plusSeconds(2))
        assertTrue(again.any { it.prayer == Prayer.DHUHR })
        assertEquals(2, DiagLog.lines(app).count { it.contains("delivered") && it.contains(key) })
        assertEquals(AlertState.S.COMPLETED, AlertState.get(app, key)!!.state)
    }

    @Test fun aSecondBackwardJumpReopensItOnceMore() {
        val (_, dhuhr) = deliverThenJumpBack()
        AlertReceiver.deliverDue(app, settings, dhuhr.plusSeconds(2))            // delivered again
        val rt1 = 2_000_000L
        ClockGuard.noteNow(app, wallMs = dhuhr.plusSeconds(90).toEpochMilli(), rtMs = rt1)
        assertTrue(ClockGuard.checkBackwardJump(app, settings, dhuhr.minusSeconds(10 * 60).toEpochMilli(), rt1 + 60_000L))
        AlertReceiver.deliverDue(app, settings, dhuhr.plusSeconds(3))            // and again
        val key = AlertPlanner.plan(settings, PrayerCalculator.CAIRO, date, 1).first { it.prayer == Prayer.DHUHR && !it.isReminder && !it.isIqama }.key
        assertEquals(3, DiagLog.lines(app).count { it.contains("delivered") && it.contains(key) })
    }

    @Test fun reopenWithNoOrUnknownKeysIsHarmless() {
        val fajr = prayerAt(Prayer.FAJR)
        AlertReceiver.deliverDue(app, settings, fajr.plusSeconds(1))
        val before = AlertState.terminalKeys(app)
        AlertState.reopen(app, emptySet())
        AlertState.reopen(app, setOf("FAJR|P|0", "D|FAJR|P|1970-01-01"))   // not present
        assertEquals(before, AlertState.terminalKeys(app))
        val fajrEvent = AlertPlanner.plan(settings, PrayerCalculator.CAIRO, date, 1).first { it.prayer == Prayer.FAJR && !it.isReminder && !it.isIqama }
        assertEquals(AlertState.S.COMPLETED, AlertState.get(app, fajrEvent.key)!!.state)
    }
}
