package com.meeqat.prayer.notify

import android.content.Context
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import java.util.ArrayDeque

/**
 * The two ways of stopping a playing adhan without touching the screen, ported from the shipped app.
 *
 * Both only stop the sound. Neither touches the schedule, the iqama or any saved setting.
 *
 *  - [FlipStop] watches the accelerometer while the adhan plays and stops it when the phone is laid face down. The
 *    decision itself is in [FaceDownDetector], the same rules v31 used (`Z1.t` with `Z1.q` and `Z1.r`).
 *  - [VolumeKeyStop] watches the alarm level and stops the adhan when the user changes it (`Z1.N` with `Z1.M`,
 *    `Z1.L` and `Z1.E`).
 */

/**
 * Decides "the phone was just laid face down" from a stream of accelerometer samples.
 *
 * The rules, all from v31 and kept as they are:
 *  - the phone must be ARMED first: seen roughly upright (mean z above -5.0) within the last 10 seconds;
 *  - then the mean z over a 200 ms window must fall to -5.0 or below;
 *  - it must STAY down for 500 ms before the adhan stops, so a single jolt cannot stop it;
 *  - a phone that is covered (proximity sensor) is in a pocket, not on a table: no stop, however it is lying;
 *  - lifting it back above +2.0 for 200 ms resets the "down" state, so a second flip starts a fresh hold.
 *
 * The diagnostic lines are the ones v31 wrote, with its own names and fields: `flip_armed`, `flip_down`,
 * `flip_dwell_start`, `flip_stop`, `flip_suppressed`, `flip_proximity_ignored`, `flip_sample`, `flip_arm_expired`
 * and `flip_reset`. None of them changes a decision; they only record what the samples did.
 */
class FaceDownDetector(
    private val holdMs: Long = 500L,
    private val downMean: Float = -5.0f,
    private val upMean: Float = 2.0f,
    private val upHoldMs: Long = 200L,
    private val windowMs: Long = 200L,
    private val minSamples: Int = 2,
    private val armWindowMs: Long = 10_000L,
    private val state: () -> String = { "" },
    private val log: (String, String) -> Unit = { _, _ -> }
) {

    private class Sample(val at: Long, val z: Float)

    private val window = ArrayDeque<Sample>()

    /** Mean and standard deviation of z over the window, for the diagnostics. */
    var meanZ: Float = 0f
        private set
    var sdZ: Float = 0f
        private set

    /** How many samples this detector has been fed, for the `flip_stop` line's `n=` field. */
    var sampleCount: Int = 0
        private set

    /** How long the phone was held face down before the stop, for the `flip_stop` line's `held=` field. */
    var lastHoldMs: Long = 0L
        private set

    private var armedAt = -1L
    private var downAt = 0L
    private var upSince = 0L
    private var stopped = false
    private var suppressedLogged = false
    private var ignoredLogged = false
    private var sampleLogAt = -1L

    /** True once this detector has asked for a stop; it never asks twice. */
    val hasStopped: Boolean get() = stopped

    /**
     * Feeds one sample. Returns true on the single sample where the adhan should stop.
     * [covered] is the proximity sensor's reading: something is right against the phone.
     */
    fun update(nowMs: Long, x: Float, y: Float, z: Float, covered: Boolean): Boolean {
        sampleCount++
        window.addLast(Sample(nowMs, z))
        while (window.size > 1 && nowMs - (window.peekFirst()?.at ?: nowMs) > windowMs) window.removeFirst()

        val zs = FloatArray(window.size)
        var n = 0
        for (s in window) {
            if (s != null) zs[n++] = s.z
        }
        val size = n
        var sum = 0f
        for (i in 0 until size) sum += zs[i]
        val mean = if (size > 0) sum / size else 0f
        var acc = 0f
        for (i in 0 until size) {
            val d = zs[i] - mean
            acc += d * d
        }
        meanZ = mean
        sdZ = if (size > 0) Math.sqrt((acc / size).toDouble()).toFloat() else 0f

        if (stopped) return false

        // A phone that is already flat on its face, and covered, was face down before the adhan started: named once,
        // and it does not count as a flip. v31 writes this line and takes no action on it either.
        if (covered && mean <= downMean) {
            if (!ignoredLogged) {
                ignoredLogged = true
                log("proximity_ignored", "reason=face-down covered=true mean=" + fmt(mean) + " sd=" + fmt(sdZ))
            }
        } else {
            ignoredLogged = false
        }

        val enough = size >= minSamples
        val faceDown = enough && mean <= downMean

        // Covered and not yet flat on its face: the phone is in a pocket or a bag. This is the pocket branch, and it
        // is a LABEL, not a block - exactly as in v31, where the same branch logs "suppressed" and then arms. A phone
        // that goes on to lie flat (mean z at or below -5.0) still stops the adhan, pocket or not: v31's own log
        // shows suppressed at 11:47:08.034, down at 08.156 and stop at 08.659. Changing that would be new behaviour,
        // not a port, so it is left as it is.
        if (enough && downAt == 0L && isPocket(covered, mean)) {
            if (!suppressedLogged) {
                suppressedLogged = true
                log("suppressed", "reason=pocket covered=true mean=" + fmt(mean) + " sd=" + fmt(sdZ))
            }
            arm(nowMs, mean)
            return false
        }
        suppressedLogged = false

        if (enough && !faceDown) arm(nowMs, mean)

        if (faceDown) {
            if (armedAt >= 0 && nowMs - armedAt <= armWindowMs) {
                if (downAt == 0L) {
                    downAt = nowMs
                    log("down", "z=" + z + " mean=" + fmt(mean) + " sd=" + fmt(sdZ))
                    log("dwell_start", "x=" + fmt(x) + " y=" + fmt(y) + " z=" + fmt(z) + " " + state())
                }
                if (nowMs - downAt < holdMs) return false
                lastHoldMs = nowMs - downAt
                stopped = true
                downAt = 0L
                return true
            }
        }

        if (downAt == 0L) {
            if (armedAt >= 0 && nowMs - armedAt > armWindowMs) {
                armedAt = -1L
                log("arm_expired", "no face-down within " + armWindowMs + "ms")
            }
        } else if (mean > upMean) {
            if (upSince == 0L) upSince = nowMs
            if (nowMs - upSince >= upHoldMs) {
                log("reset", "z=" + z + " mean=" + fmt(mean) + " sd=" + fmt(sdZ) + " above=" + (nowMs - upSince) + "ms")
                downAt = 0L
                upSince = 0L
            }
        } else {
            upSince = 0L
        }

        // Once every ten seconds: what the sensor is actually reporting, so a sensor that lies can be seen lying.
        if (sampleLogAt < 0L || nowMs - sampleLogAt >= 10_000L) {
            sampleLogAt = nowMs
            log("sample", "n=" + sampleCount + " z=" + fmt(z) + " mean=" + fmt(mean) + " sd=" + fmt(sdZ) + " " + state())
        }
        return false
    }

    private fun arm(nowMs: Long, mean: Float) {
        if (armedAt < 0L) log("armed", "mean=" + fmt(mean))
        armedAt = nowMs
    }

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.1f", v)

    private companion object {
        /** Covered and not flat on its face: the phone is in a pocket or a bag, not on a table. */
        fun isPocket(covered: Boolean, mean: Float): Boolean = covered && mean > -5.0f
    }
}

/**
 * Registers the accelerometer (and the proximity sensor that keeps a pocketed phone quiet) for as long as the adhan
 * plays, and stops the adhan on the flip. Nothing stays registered after [stop].
 */
class FlipStop(private val context: Context, private val onStop: () -> Unit) {

    private val app = context.applicationContext
    private val detector = FaceDownDetector(
        state = { wlState() + " " + screenState() },
        log = { stage, detail -> DiagLog.add(app, "flip_$stage", detail) }
    )

    private var accelListener: SensorEventListener? = null
    private var proxListener: SensorEventListener? = null
    private var thread: HandlerThread? = null
    private var wake: PowerManager.WakeLock? = null
    private var heldSince = 0L
    private var samples = 0
    private var covered = false
    private var proxSeen = false

    /** Starts listening. Returns false when the phone has no accelerometer or the registration failed. */
    fun start(): Boolean {
        val sm = app.getSystemService(SensorManager::class.java)
        val sensor = pickAccelerometer(sm)
        if (sm == null || sensor == null) {
            DiagLog.add(app, "flip_register_failed", "sensor=missing " + screenState())
            return false
        }
        // Held before the sensor is registered, so the registration line can say whether the CPU is being held: with
        // the screen off that wakelock is the only reason a sample arrives at all.
        holdWakeLock()
        val ht = HandlerThread("meeqat-flip").also { it.start() }
        val h = Handler(ht.looper)
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) {
                samples++
                val v = e.values
                val stop = detector.update(SystemClock.elapsedRealtime(), v[0], v[1], v[2], covered)
                if (samples == 1) {
                    DiagLog.add(
                        app, "flip_first_sample",
                        "x=" + f(v[0]) + " y=" + f(v[1]) + " z=" + f(v[2]) + " " + wlState() + " " + screenState()
                    )
                }
                if (stop) {
                    DiagLog.add(
                        app, "flip_stop",
                        "n=" + samples + " x=" + f(v[0]) + " y=" + f(v[1]) + " z=" + f(v[2]) +
                            " held=" + detector.lastHoldMs + "ms " + wlState() + " " + screenState()
                    )
                    onStop()
                }
            }
        }
        val ok = runCatching { sm.registerListener(listener, sensor, 20_000, 0, h) }.getOrDefault(false)
        val wakeUp = runCatching { sensor.isWakeUpSensor }.getOrDefault(false)
        DiagLog.add(
            app, "flip_register",
            "periodUs=20000 maxLatency=0 ret=$ok sensor=" + sensor.name + " wakeup=" + wakeUp + " " +
                screenState() + " " + wlState()
        )
        if (!ok) {
            ht.quitSafely()
            return false
        }
        accelListener = listener
        thread = ht
        registerProximity(sm, h)
        // A sensor that never reports is the usual failure on phones that throttle them: ask again once.
        h.postDelayed({
            if (samples == 0) {
                DiagLog.add(app, "flip_no_samples", "after=3000ms " + screenState() + " " + wlState() + " retrying=true")
                val ret = runCatching { sm.registerListener(listener, sensor, 60_000, 0, h) }.getOrDefault(false)
                DiagLog.add(app, "flip_register_retry", "periodUs=60000 ret=$ret")
            }
        }, 3_000L)
        return true
    }

    /** Unregisters everything. Safe to call twice, and safe when [start] never ran. */
    fun stop(reason: String) {
        val accel = accelListener
        accelListener = null
        proxListener?.let { p -> runCatching { app.getSystemService(SensorManager::class.java)?.unregisterListener(p) } }
        proxListener = null
        accel?.let { a -> runCatching { app.getSystemService(SensorManager::class.java)?.unregisterListener(a) } }
        thread?.quitSafely()
        thread = null
        DiagLog.add(
            app, "flip_listener_off",
            "reason=$reason samples=$samples registered=" + (accel != null) + " " + screenState()
        )
        releaseWakeLock()
    }

    private fun registerProximity(sm: SensorManager, h: Handler) {
        val prox = runCatching { sm.getDefaultSensor(Sensor.TYPE_PROXIMITY) }.getOrNull() ?: run {
            DiagLog.add(app, "flip_proximity", "sensor=missing")
            return
        }
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) {
                val max = e.sensor.maximumRange
                val value = if (e.values.isNotEmpty()) e.values[0] else max
                val nowCovered = value < max
                // The first reading is always written, then only a change: a covered pocket is the one thing that
                // keeps the flip quiet, so it has to be visible in the log.
                if (!proxSeen || nowCovered != covered) {
                    proxSeen = true
                    covered = nowCovered
                    DiagLog.add(
                        app, "flip_proximity",
                        "covered=$nowCovered v=" + f(value) + " max=" + f(max) + " " + screenState()
                    )
                }
            }
        }
        val ok = runCatching { sm.registerListener(listener, prox, 200_000, 0, h) }.getOrDefault(false)
        val wakeUp = runCatching { prox.isWakeUpSensor }.getOrDefault(false)
        DiagLog.add(app, "flip_proximity", "registered=$ok name=" + prox.name + " wakeup=$wakeUp")
        if (ok) proxListener = listener
    }

    /** The sensor must keep reporting with the screen off, so the CPU is held for the length of one adhan at most. */
    private fun holdWakeLock() {
        if (wake?.isHeld == true) return
        val pm = app.getSystemService(PowerManager::class.java) ?: return
        val lock = runCatching {
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "meeqat:adhan-flip").also { it.acquire(WAKE_CAP_MS) }
        }.getOrNull()
        if (lock == null) {
            DiagLog.add(app, "flip_wakelock", "acquire_failed PowerManager")
            return
        }
        wake = lock
        heldSince = SystemClock.elapsedRealtime()
        DiagLog.add(app, "flip_wakelock", "acquired held=" + lock.isHeld + " cap=10min")
    }

    private fun releaseWakeLock() {
        val lock = wake
        wake = null
        if (lock == null) return
        val wasHeld = lock.isHeld
        if (wasHeld) runCatching { lock.release() }
        DiagLog.add(
            app, "flip_wakelock",
            "released wasHeld=$wasHeld after=" + (SystemClock.elapsedRealtime() - heldSince) + "ms"
        )
    }

    private fun pickAccelerometer(sm: SensorManager?): Sensor? {
        if (sm == null) return null
        val all = runCatching { sm.getSensorList(Sensor.TYPE_ACCELEROMETER) }.getOrDefault(emptyList())
        // A wake-up accelerometer reports with the screen off, which is the only kind that matters here.
        val wakeUp = all.firstOrNull { runCatching { it.isWakeUpSensor }.getOrDefault(false) }
        return wakeUp ?: runCatching { sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }.getOrNull()
    }

    private fun screenState(): String {
        val pm = app.getSystemService(PowerManager::class.java)
        return if (pm == null || !pm.isInteractive) "screen=off" else "screen=on"
    }

    private fun wlState(): String = if (wake?.isHeld == true) "wl=held" else "wl=NOT_held"

    private fun f(v: Float): String = String.format(java.util.Locale.US, "%.1f", v)

    private companion object {
        const val WAKE_CAP_MS = 600_000L
    }
}

/**
 * Stops the adhan when the user changes the alarm level with the volume keys, the way v31 did: it watches the system
 * settings (a volume press writes one) and compares the alarm level with the one it saw when the adhan started.
 *
 * The 1500 ms grace matters: the raise the app itself makes at the start must never be read as the user's press.
 */
class VolumeKeyStop(private val context: Context, private val startMs: Long, private val onStop: () -> Unit) {

    private val app = context.applicationContext
    private val am: AudioManager? = app.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var observer: ContentObserver? = null
    private var last = -1

    fun start() {
        last = level()
        DiagLog.add(app, "volume_baseline", "alarm=$last usage=ALARM focus=not_requested")
        val o = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                val now = level()
                // A write that leaves the level where it was is not a press and cannot stop anything: some phones post
                // a burst of them during playback, and logging each one buried the log in no-op lines.
                if (now == last) return
                val elapsed = System.currentTimeMillis() - startMs
                DiagLog.add(app, "volume_change", "alarm=$last->$now t=" + elapsed + "ms")
                if (VolumeStopRule.shouldStop(true, startMs, System.currentTimeMillis(), last, now)) {
                    last = now
                    onStop()
                } else {
                    last = now
                }
            }
        }
        runCatching { app.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, o) }
            .onFailure { DiagLog.add(app, "volume_watch", "register_failed " + it.javaClass.simpleName) }
        observer = o
    }

    fun stop() {
        observer?.let { o -> runCatching { app.contentResolver.unregisterContentObserver(o) } }
        observer = null
    }

    private fun level(): Int = runCatching { am?.getStreamVolume(AudioManager.STREAM_ALARM) ?: -1 }.getOrDefault(-1)
}

/** The one rule behind "the volume key stops the adhan", kept pure so it can be tested without a phone. */
object VolumeStopRule {

    /** The grace period after the start, long enough that the app's own raise is never taken for a press. */
    const val GRACE_MS = 1_500L

    fun shouldStop(enabled: Boolean, startMs: Long, nowMs: Long, before: Int, after: Int): Boolean =
        enabled && before >= 0 && after >= 0 && after != before && nowMs - startMs > GRACE_MS
}
