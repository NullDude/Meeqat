package com.meeqat.prayer.notify

import android.content.Context
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * The adhan's own level on the ALARM stream: raised while the adhan plays, put back when it stops, and put back on
 * the next start if a previous run was cut short.
 *
 * Ported from the shipped app's own class (`Z1.a` with `Z1.c`, `Z1.H`, `Z1.E`, `Z1.I` and `Z1.k` in v31):
 *  - the level is a PERCENT of the stream's range, not an absolute step, so it means the same on every phone;
 *  - the previous level is written down BEFORE the raise, so a process killed mid-adhan still leaves enough behind
 *    to restore it on the next start;
 *  - a change the USER makes to the alarm level during the adhan cancels the restore: putting the phone back the way
 *    it was must never undo his own press;
 *  - an audio route change (headphones in or out) re-applies the level the adhan was given.
 *
 * The decisions live in [AdhanVolumePlan] so they can be tested without an audio device.
 */
class AdhanAlarmVolumeController(private val context: Context) {

    private val app = context.applicationContext
    private val am: AudioManager? = app.getSystemService(AudioManager::class.java)
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())

    private var observer: ContentObserver? = null
    private var deviceCallback: AudioDeviceCallback? = null
    private var poll: Runnable? = null

    private var active = false
    private var restored = false
    private var original = -1
    private var target = -1
    private var userChanged = false

    /**
     * Raises the alarm stream to [percent] of its range and starts watching it. Returns the fraction of the stream
     * the adhan should play at, so a player can match the level it actually got; null when nothing was changed.
     */
    fun raise(percent: Int): Float? {
        restored = false
        val min = minLevel()
        val max = maxLevel()
        val current = level()
        if (percent <= 0) {
            DiagLog.add(app, "volume_plan", "off pct=$percent")
            return null
        }
        if (am?.isVolumeFixed == true) {
            DiagLog.add(app, "volume_plan", "fixed_volume min=$min max=$max")
            return null
        }
        val want = AdhanVolumePlan.targetLevel(percent, min, max)
        if (want == null) {
            DiagLog.add(app, "volume_plan", "no_range min=$min max=$max pct=$percent")
            return null
        }
        if (want == current) {
            DiagLog.add(app, "volume_plan", "already=$current min=$min max=$max pct=$percent")
            return AdhanVolumePlan.fraction(current, min, max)
        }
        original = current
        target = want
        userChanged = false
        active = true
        val id = prefs.getInt(KEY_SEQUENCE, 0) + 1
        // Written first, so the next process start can put the level back even if this one dies here.
        prefs.edit()
            .putInt(KEY_SEQUENCE, id)
            .putInt(KEY_ID, id)
            .putInt(KEY_ORIGINAL, current)
            .putInt(KEY_TARGET, want)
            .apply()
        val wrote = runCatching { am?.setStreamVolume(AudioManager.STREAM_ALARM, want, 0) }.isSuccess
        val actual = level()
        DiagLog.add(
            app, "volume_set",
            "min=$min max=$max pct=$percent target=$want actual=$actual original=$current wrote=$wrote " +
                "accepted=" + (wrote && actual == want)
        )
        watch()
        return AdhanVolumePlan.fraction(actual, min, max)
    }

    /**
     * Stops watching and puts the level back, unless the user changed it himself (see the class note). The line is
     * written even when nothing was ever raised, which is the case with the raise switch off: the shipped app writes
     * `volume_restore | skipped reason=... override=false forced=false current=<n> applied=null` there, and he reads it.
     */
    fun stop(reason: String, forced: Boolean = false) {
        unwatch()
        if (restored) {
            DiagLog.add(app, "volume_restore", "already reason=$reason")
            return
        }
        restored = true
        val current = level()
        if (target >= 0 && AdhanVolumePlan.shouldRestore(userChanged, forced, current, original)) {
            runCatching { am?.setStreamVolume(AudioManager.STREAM_ALARM, original, 0) }
            DiagLog.add(app, "volume_restore", "reason=$reason alarm=$current->$original actual=${level()}")
        } else {
            val applied = if (target >= 0) target.toString() else "null"
            DiagLog.add(
                app, "volume_restore",
                "skipped reason=$reason override=$userChanged forced=$forced current=$current applied=$applied"
            )
        }
        clearRecord()
        active = false
        original = -1
        target = -1
        userChanged = false
    }

    /**
     * Puts back an alarm level a previous run raised and never restored. Called once on every process start; silent
     * when the last run ended cleanly.
     */
    fun recoverIfSafe() {
        val id = prefs.getInt(KEY_ID, -1)
        if (id < 0) return
        val originalLevel = prefs.getInt(KEY_ORIGINAL, -1)
        val current = level()
        var ok = false
        if (originalLevel >= 0 && current != originalLevel) {
            ok = runCatching { am?.setStreamVolume(AudioManager.STREAM_ALARM, originalLevel, 0) }.isSuccess
        }
        DiagLog.add(app, "volume_recovery", "id=$id alarm=$current->$originalLevel ok=$ok")
        clearRecord()
    }

    /** The level the adhan was given, as a fraction of the stream's range; null when nothing is being held. */
    fun heldFraction(): Float? {
        if (!active || target < 0) return null
        return AdhanVolumePlan.fraction(target, minLevel(), maxLevel())
    }

    private fun watch() {
        if (observer == null) {
            val o = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) = noteUserChange()
            }
            runCatching { app.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, o) }
                .onFailure { DiagLog.add(app, "volume_watch", "register_failed " + it.javaClass.simpleName) }
            observer = o
        }
        if (deviceCallback == null) {
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = reapply("added")
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = reapply("removed")
            }
            runCatching { am?.registerAudioDeviceCallback(cb, handler) }
                .onFailure { DiagLog.add(app, "volume_watch", "device_register_failed " + it.javaClass.simpleName) }
            deviceCallback = cb
        }
        if (poll == null) {
            val r = object : Runnable {
                override fun run() {
                    noteUserChange()
                    handler.postDelayed(this, POLL_MS)
                }
            }
            poll = r
            handler.postDelayed(r, POLL_MS)
        }
    }

    private fun unwatch() {
        poll?.let { handler.removeCallbacks(it) }
        poll = null
        observer?.let { o -> runCatching { app.contentResolver.unregisterContentObserver(o) } }
        observer = null
        deviceCallback?.let { cb -> runCatching { am?.unregisterAudioDeviceCallback(cb) } }
        deviceCallback = null
    }

    /** A level that is no longer ours while we still hold the raise is the user's own change. */
    private fun noteUserChange() {
        if (!active || userChanged || target < 0) return
        val current = level()
        if (current == target || current < 0) return
        userChanged = true
        DiagLog.add(app, "volume_user", "alarm=$target->$current restore=cancelled")
    }

    private fun reapply(why: String) {
        if (!active || target < 0) return
        if (userChanged) {
            DiagLog.add(app, "volume_route", "$why user_changed=true skip")
            return
        }
        val current = level()
        if (current == target || current < 0) {
            DiagLog.add(app, "volume_route", "$why level=$current unchanged")
            return
        }
        runCatching { am?.setStreamVolume(AudioManager.STREAM_ALARM, target, 0) }
        DiagLog.add(app, "volume_route", "$why alarm=$current->$target")
    }

    private fun clearRecord() {
        prefs.edit().remove(KEY_ID).remove(KEY_ORIGINAL).remove(KEY_TARGET).apply()
    }

    private fun level(): Int = runCatching { am?.getStreamVolume(AudioManager.STREAM_ALARM) ?: -1 }.getOrDefault(-1)

    private fun maxLevel(): Int = runCatching { am?.getStreamMaxVolume(AudioManager.STREAM_ALARM) ?: 0 }.getOrDefault(0)

    private fun minLevel(): Int = if (Build.VERSION.SDK_INT >= 28) {
        runCatching { am?.getStreamMinVolume(AudioManager.STREAM_ALARM) ?: 0 }.getOrDefault(0)
    } else 0

    private companion object {
        const val PREFS = "meeqat_adhan_volume"
        const val KEY_SEQUENCE = "sequence"
        const val KEY_ID = "id"
        const val KEY_ORIGINAL = "original"
        const val KEY_TARGET = "target"
        const val POLL_MS = 200L
    }
}

/** The arithmetic of the adhan level, kept apart from the audio device so it can be tested on its own. */
object AdhanVolumePlan {

    /** The level a percentage of the stream's own range means. Null when the range is unusable or the raise is off. */
    fun targetLevel(percent: Int, min: Int, max: Int): Int? {
        if (percent <= 0) return null
        if (max <= min) return null
        val span = max - min
        val level = min + Math.round(span * (percent.coerceIn(0, 100) / 100f))
        return level.coerceIn(min, max)
    }

    /** How far up the range a level sits, 0..1, for a player that should match it. */
    fun fraction(level: Int, min: Int, max: Int): Float =
        if (max > min) ((level - min).toFloat() / (max - min)).coerceIn(0f, 1f) else 1f

    /** Whether the level must be put back: only when we hold one, it differs, and the user did not change it. */
    fun shouldRestore(userChanged: Boolean, forced: Boolean, current: Int, original: Int): Boolean =
        original >= 0 && current != original && (!userChanged || forced)
}
