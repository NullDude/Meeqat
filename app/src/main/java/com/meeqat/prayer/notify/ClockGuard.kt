package com.meeqat.prayer.notify

import android.content.Context
import android.os.SystemClock
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.PrayerCalculator
import java.time.Instant

/**
 * Watches the wall clock against the monotonic clock, so a user who sets the time back is noticed and the alerts that
 * became due again are delivered again instead of staying marked as done.
 *
 * Ported from the v31 code (smali `Z1/m`, prefs file of the original app). The baseline is the pair (`last_wall`, `last_rt`)
 * written every time the alarm schedule is refreshed. A backward jump is only acted on when it is at least
 * [BACKWARD_THRESHOLD_MS]; a small correction, a forward jump and a missing baseline all leave the delivery marks
 * alone, because a phone whose clock drifts by seconds must not replay the day's adhans.
 */
object ClockGuard {

    /** 75 s: below this a step back is clock drift, not the user changing the time. */
    const val BACKWARD_THRESHOLD_MS = 75_000L

    private const val PREFS = "meeqat_clock"
    private const val KEY_WALL = "last_wall"
    private const val KEY_RT = "last_rt"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Records the clock pair as the new baseline. Called whenever the schedule is (re)written. */
    fun noteNow(ctx: Context, wallMs: Long = System.currentTimeMillis(), rtMs: Long = SystemClock.elapsedRealtime()) {
        prefs(ctx).edit().putLong(KEY_WALL, wallMs).putLong(KEY_RT, rtMs).apply()
    }

    /**
     * How far the wall clock went back since the baseline, in milliseconds, or null when there is no baseline yet.
     * Positive means it went back; a forward jump gives a negative number.
     */
    fun backwardByMs(ctx: Context, wallMs: Long, rtMs: Long): Long? {
        val prefs = prefs(ctx)
        if (!prefs.contains(KEY_WALL) || !prefs.contains(KEY_RT)) return null
        val lastWall = prefs.getLong(KEY_WALL, 0L)
        val lastRt = prefs.getLong(KEY_RT, 0L)
        return lastWall + (rtMs - lastRt) - wallMs
    }

    /**
     * The day's events whose trigger is in the future again at [now], so the ones the user has already passed stay
     * delivered and only the ones he moved back before become due once more.
     */
    private fun eventsFutureAgain(settings: AppSettings, now: Instant): List<AlertEvent> {
        val zone = PrayerCalculator.CAIRO
        val date = now.atZone(zone).toLocalDate()
        return AlertPlanner.plan(settings, zone, date, 1).filter { it.triggerAt.isAfter(now) }
    }

    /**
     * Checks for a backward jump and, when there is one worth acting on, reopens the alerts that are due again.
     * Returns true when the jump was handled. Logs `clock_back_detected` and `clock_back_reopened`.
     */
    fun checkBackwardJump(ctx: Context, settings: AppSettings, wallMs: Long, rtMs: Long): Boolean {
        val back = backwardByMs(ctx, wallMs, rtMs) ?: return false
        if (back < BACKWARD_THRESHOLD_MS) return false
        DiagLog.add(ctx, "clock_back_detected", "by=${back / 1000}s")
        val now = Instant.ofEpochMilli(wallMs)
        val events = eventsFutureAgain(settings, now)
        val keys = HashSet<String>()
        for (e in events) {
            keys.add(e.key)
            keys.add(e.dayKey)
        }
        AlertState.reopen(ctx, keys)
        DiagLog.add(ctx, "clock_back_reopened", "events=${events.size}")
        return true
    }
}
