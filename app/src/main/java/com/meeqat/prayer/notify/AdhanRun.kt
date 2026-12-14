package com.meeqat.prayer.notify

import android.content.Context
import com.meeqat.prayer.domain.AdhanRunState
import com.meeqat.prayer.domain.Prayer
import java.time.Instant

/**
 * The record of the adhan run for one prayer at one prayer instant, kept in its own prefs file so a reschedule, a
 * reboot or a service restart can tell a run that is still playing from one that already finished.
 *
 * Ported from the v31 code (smali `Z1/h`, prefs file of the original app). Every key carries the prayer name:
 *  - `<P>_at`    the prayer instant the run belongs to, -1 when no run was ever recorded
 *  - `<P>_start` when the run began
 *  - `<P>_end`   when it ended, 0 while it is still open
 *  - `<P>_beat`  the last sign of life from the player
 *
 * A write is only accepted while `<P>_at` still holds the same prayer instant, so a run recorded for an older
 * schedule can never overwrite the current one.
 */
object AdhanRun {

    /**
     * How long after the start a run still counts as playing without an end. Twenty minutes, the same value the
     * original used (0x124F80): longer than any adhan in the library, short enough that a player killed mid-run does
     * not block the next prayer.
     */
    const val STALE_MS = 1_200_000L

    private const val PREFS = "meeqat_adhan_run"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keyAt(p: Prayer) = p.name + "_at"
    private fun keyStart(p: Prayer) = p.name + "_start"
    private fun keyEnd(p: Prayer) = p.name + "_end"
    private fun keyBeat(p: Prayer) = p.name + "_beat"

    /** True while the stored run belongs to [prayerAt]; a run for any other instant is left alone. */
    private fun current(ctx: Context, p: Prayer, prayerAt: Instant): Boolean =
        prefs(ctx).getLong(keyAt(p), -1L) == prayerAt.toEpochMilli()

    /** Records the start of a run: the prayer instant, the start, an open end and a first beat. */
    fun begin(ctx: Context, p: Prayer, prayerAt: Instant, nowMs: Long) {
        prefs(ctx).edit()
            .putLong(keyAt(p), prayerAt.toEpochMilli())
            .putLong(keyStart(p), nowMs)
            .putLong(keyEnd(p), 0L)
            .putLong(keyBeat(p), nowMs)
            .apply()
    }

    /** Closes a run that is still open. A run already closed keeps its first end. */
    fun end(ctx: Context, p: Prayer, prayerAt: Instant, nowMs: Long) {
        if (!current(ctx, p, prayerAt)) return
        val prefs = prefs(ctx)
        if (prefs.getLong(keyEnd(p), 0L) != 0L) return
        prefs.edit().putLong(keyEnd(p), nowMs).apply()
    }

    /** The player's sign of life, so a long adhan is not mistaken for a dead one. */
    fun heartbeat(ctx: Context, p: Prayer, prayerAt: Instant, nowMs: Long) {
        if (!current(ctx, p, prayerAt)) return
        prefs(ctx).edit().putLong(keyBeat(p), nowMs).apply()
    }

    /**
     * The state of the run for [p]: no run recorded for this prayer instant, still playing, or ended at the given
     * moment. A run with no end counts as playing only while the player says it is playing and the start is less than
     * [STALE_MS] old; otherwise it ended, and the moment is the later of the start and the last beat.
     */
    fun state(ctx: Context, p: Prayer, prayerAt: Instant, nowMs: Long): AdhanRunState {
        if (!current(ctx, p, prayerAt)) return AdhanRunState.None
        val prefs = prefs(ctx)
        val start = prefs.getLong(keyStart(p), 0L)
        val end = prefs.getLong(keyEnd(p), 0L)
        if (end != 0L) return AdhanRunState.Ended(end)
        if (AdhanPlayState.playing.value && nowMs - start < STALE_MS) return AdhanRunState.Playing
        return AdhanRunState.Ended(maxOf(start, prefs.getLong(keyBeat(p), 0L)))
    }
}
