package com.meeqat.prayer.notify

import android.content.Context
import com.meeqat.prayer.domain.AlertEvent

/**
 * The delivery marks: which alert has been attempted, started, finished or given up, so an alert is never delivered
 * twice and a delivery that dies half way is retried instead of being lost.
 *
 * Ported from the v31 code (smali of the original notify package, prefs file of the original app).
 *
 * Layout of the prefs file:
 *  - `st_<key>` for both the event key and the day key, value `"<STATE>,<attempt>,<millis>"`. Both keys are written
 *    together so a changed iqama wait or a re-planned reminder is still recognised as the same prayer of the same day.
 *  - `delivered_keys`, the keys that reached STARTED or COMPLETED, capped at the newest [MAX_KEYS].
 *  - `missed_logged`, the keys already reported as missed, so the report is written once.
 * Old `st_` entries are pruned to the newest [MAX_KEYS] whenever a state is written, and pending ones are never
 * pruned: an unfinished delivery must stay retryable.
 */
object AlertState {

    /** How many marks are kept. The original used 80. */
    const val MAX_KEYS = 80

    /** A pending mark younger than this is not delivered again: the first attempt may still be running. */
    const val RETRY_GUARD_MS = 30_000L

    /** After this many attempts the alert is given up instead of retried forever. */
    const val MAX_ATTEMPTS = 3

    private const val PREFS = "meeqat_delivery"
    private const val KEY_DELIVERED = "delivered_keys"
    private const val KEY_MISSED = "missed_logged"
    private const val PREFIX = "st_"

    enum class S { PENDING, STARTED, COMPLETED, GAVE_UP }

    data class Entry(val state: S, val attempt: Int, val atMs: Long)

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The mark stored for [key], or null when there is none (or it cannot be read). */
    fun get(ctx: Context, key: String): Entry? {
        val raw = prefs(ctx).getString(PREFIX + key, null) ?: return null
        val parts = raw.split(",")
        if (parts.size < 3) return null
        val state = runCatching { S.valueOf(parts[0]) }.getOrNull() ?: return null
        val attempt = parts[1].toIntOrNull() ?: return null
        val at = parts[2].toLongOrNull() ?: return null
        return Entry(state, attempt, at)
    }

    /**
     * The moment the day mark [dayKey] was written, which for a delivered reminder is when it really fired, or null
     * when that mark does not exist. Used by the one-reminder-per-day rule in [com.meeqat.prayer.domain.AlertPlanner].
     */
    fun markMoment(ctx: Context, dayKey: String): Long? = get(ctx, dayKey)?.atMs

    /** The mark for the event, falling back to its day mark. */
    private fun entryFor(ctx: Context, e: AlertEvent): Entry? =
        get(ctx, e.key) ?: get(ctx, e.dayKey)

    /**
     * The mark that decides a reminder. A reminder's day mark is written by whichever of its minutes fired first, and it
     * is not evidence that THIS reminder was delivered: his own rule is that a reminder he set again for a later moment
     * is a new instruction and must fire (AlertPlanner.due compares the two moments). Falling back to the day mark here
     * would drop that later reminder without a word, which is what happened on 11 December: 50 minutes before Isha was
     * delivered at 17:27, and the 47 and 44 minute reminders at 17:30 and 17:33 were dropped after due() had allowed
     * them. A reminder is therefore judged by its own key alone. The iqama and the prayer alert keep the day mark.
     */
    private fun markFor(ctx: Context, e: AlertEvent): Entry? =
        if (e.isReminder) get(ctx, e.key) else entryFor(ctx, e)

    private fun write(ctx: Context, e: AlertEvent, state: S, attempt: Int, atMs: Long) {
        val value = "$state,$attempt,$atMs"
        prefs(ctx).edit()
            .putString(PREFIX + e.key, value)
            .putString(PREFIX + e.dayKey, value)
            .apply()
    }

    /**
     * Marks the event as being attempted. Returns false when it has already used up its attempts, and in that case the
     * event is marked [S.GAVE_UP] so it is not tried again.
     */
    fun tryBegin(ctx: Context, e: AlertEvent, nowMs: Long): Boolean {
        val attempt = (markFor(ctx, e)?.attempt ?: 0) + 1
        if (attempt > MAX_ATTEMPTS) {
            setState(ctx, e, S.GAVE_UP, nowMs)
            return false
        }
        write(ctx, e, S.PENDING, attempt, nowMs)
        DiagLog.add(ctx, "state_PENDING", "ev=${e.key} attempt=$attempt")
        return true
    }

    /**
     * Records [state] for the event, keeping the attempt count, and adds the event to the delivered keys when it
     * started or completed. [note] is appended to the log line as-is.
     */
    fun setState(ctx: Context, e: AlertEvent, state: S, atMs: Long, note: String = "") {
        val attempt = entryFor(ctx, e)?.attempt ?: 1
        val delivered = (terminalKeys(ctx) + e.key + e.dayKey).toList().takeLast(MAX_KEYS).toSet()
        write(ctx, e, state, attempt, atMs)
        prefs(ctx).edit().putStringSet(KEY_DELIVERED, delivered).apply()
        val suffix = if (note.isEmpty()) "" else " $note"
        DiagLog.add(ctx, "state_$state", "ev=${e.key}$suffix")
        if (state == S.STARTED || state == S.COMPLETED) {
            DiagLog.add(ctx, "delivered", "ev=${e.key} as=$state")
        }
        prune(ctx)
    }

    /**
     * Whether the event may be delivered now. An event with no mark at all is always allowed. A pending mark blocks a
     * second delivery for [RETRY_GUARD_MS]; any other state blocks it for good.
     */
    fun canDeliver(ctx: Context, e: AlertEvent, nowMs: Long): Boolean {
        val entry = markFor(ctx, e) ?: return true
        if (entry.state != S.PENDING) return false
        return nowMs - entry.atMs >= RETRY_GUARD_MS
    }

    /** The keys that reached STARTED or COMPLETED, newest [MAX_KEYS]. */
    fun terminalKeys(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(KEY_DELIVERED, emptySet())?.toSet() ?: emptySet()

    /** Clears the marks of [keys], so an alert that became due again is delivered again. */
    fun reopen(ctx: Context, keys: Set<String>) {
        if (keys.isEmpty()) return
        val editor = prefs(ctx).edit()
        for (k in keys) editor.remove(PREFIX + k)
        editor.putStringSet(KEY_DELIVERED, terminalKeys(ctx) - keys)
        editor.apply()
    }

    /** The keys already reported as missed. */
    fun missedReported(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(KEY_MISSED, emptySet())?.toSet() ?: emptySet()

    /** Adds [keys] to the missed report, newest [MAX_KEYS]. */
    fun markMissedReported(ctx: Context, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val merged = (missedReported(ctx) + keys).toList().takeLast(MAX_KEYS).toSet()
        prefs(ctx).edit().putStringSet(KEY_MISSED, merged).apply()
    }

    /** True when some event is still pending and has attempts left. */
    fun hasRetryablePending(ctx: Context): Boolean =
        prefs(ctx).all.any { (key, value) ->
            if (!key.startsWith(PREFIX)) return@any false
            val raw = value as? String ?: return@any false
            if (!raw.startsWith("PENDING,")) return@any false
            val attempt = raw.split(",").getOrNull(1)?.toIntOrNull() ?: 99
            attempt < MAX_ATTEMPTS
        }

    /** Keeps the newest [MAX_KEYS] marks and drops the older ones, never dropping a pending one. */
    private fun prune(ctx: Context) {
        val prefs = prefs(ctx)
        val entries = prefs.all.entries.mapNotNull { (key, value) ->
            if (!key.startsWith(PREFIX)) return@mapNotNull null
            val raw = value as? String ?: return@mapNotNull null
            val parts = raw.split(",")
            if (parts.size < 3) return@mapNotNull null
            Triple(key, parts[2].toLongOrNull() ?: 0L, parts[0])
        }
        if (entries.size <= MAX_KEYS) return
        val stale = entries.sortedBy { it.second }.drop(entries.size - MAX_KEYS)
        val editor = prefs.edit()
        for ((key, _, state) in stale) {
            if (state != S.PENDING.name) editor.remove(key)
        }
        editor.apply()
    }
}
