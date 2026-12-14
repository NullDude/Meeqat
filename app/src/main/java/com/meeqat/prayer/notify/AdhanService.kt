package com.meeqat.prayer.notify

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaPlayer
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Short-lived foreground service that exists only while an Adhan file is playing. It stops itself when the audio
 * ends, on error, or when the user stops it: with the notification button, by turning the phone face down, or by
 * changing the volume while the adhan plays (each of the last two only when its switch is on).
 *
 * While the adhan plays it also holds the alarm stream at the level set for it and puts it back afterwards; the
 * previous level is written down first, so a process killed mid-adhan is recovered on the next start
 * (see [AdhanAlarmVolumeController]).
 */
class AdhanService : Service() {

    private var player: MediaPlayer? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var flip: FlipStop? = null
    private var keyStop: VolumeKeyStop? = null
    private var volume: AdhanAlarmVolumeController? = null
    private var playbackCb: AudioManager.AudioPlaybackCallback? = null
    private var focus: AdhanAudioFocus? = null
    private var heldFraction = 1f
    /**
     * Held from the moment an adhan is accepted until its playback stops. The foreground service keeps the process
     * alive, but it does not keep the CPU running: with the screen off and the device idle, everything between the
     * alarm and the first audio frame (reading the settings, creating the player, prepare()) can otherwise be held
     * back until something wakes the phone. This is that gap closed.
     */
    private var playLock: PowerManager.WakeLock? = null
    private var pauseTimer: Runnable? = null
    private var beatRunnable: Runnable? = null
    /** The run currently playing: the prayer and prayer instant its [AdhanRun] record belongs to. */
    private var runPrayer: Prayer? = null
    private var runAt: java.time.Instant? = null
    /** True only for a real adhan (not an iqama, not the manual test): only that one writes an [AdhanRun] record. */
    private var runReal = false
    /** True between [AdhanRun.begin] and [AdhanRun.end], so the record is opened and closed exactly once. */
    private var runOpen = false
    /** Set when this service really played something, so the alarm is re-planned only after a real run. */
    private var played = false
    /** Not the service's own scope: the re-plan after an adhan must finish even when the service is being destroyed. */
    private val replanScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == NotificationHelper.ACTION_STOP_ADHAN) {
            // The notification's own stop button, and the log screen's: it must silence a preview player too, which
            // is not the service's, so nothing the user can start is left without a way to stop it.
            AdhanTest.stopPreview()
            stopPlayback("notification")
            return START_NOT_STICKY
        }
        val event = intent?.let { AlarmScheduler.eventFromExtras(it) }
        if (event == null) { stopSelf(); return START_NOT_STICKY }
        // Past this line an adhan is going to play, so the CPU is held from here and not from the moment the player
        // exists. Released in stopPlayback (every stop reason) and in onDestroy.
        acquirePlayLock()
        // A test adhan runs the whole path, so its notification says it is a test and the adhan switch cannot turn it
        // into a plain notification: he pressed a button that says «جرّب الأذان» and expects to hear an adhan.
        val test = intent.getBooleanExtra(AdhanTest.EXTRA_TEST, false)
        // Only a real adhan (not an iqama, not the manual test) keeps a run record: the iqama wait counts from the
        // real end of the adhan, and a test must never move a real schedule.
        val realAdhan = !event.isIqama && !event.isReminder && !test
        scope.launch {
            val settings = SettingsRepository(this@AdhanService).current()
            val notification = NotificationHelper.build(
                // A reminder's phrase is played here, by the player below, so its notification goes out silent: the
                // channel's own sound would play the phrase a second time.
                this@AdhanService, if (event.isReminder) event.copy(sound = com.meeqat.prayer.data.AlertSound.SILENT) else event,
                PrayerCalculator.CAIRO, settings.use24Hour, settings.arabicDigits,
                adhanPlaying = true, manualTest = test
            )
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            ServiceCompat.startForeground(this@AdhanService, FOREGROUND_ID, notification, type)
            val uri = com.meeqat.prayer.data.SoundStore.resolve(this@AdhanService, AlertReceiver.soundRefFor(settings, event))
            // Starting a new adhan replaces one still playing (for example Fajr followed closely by Fajr Sadiq):
            // the old one is closed properly first, record, gestures, focus and level included.
            stopPrevious("replaced")
            runPrayer = event.prayer
            runAt = event.prayerAt
            runReal = realAdhan
            runOpen = false
            if ((!event.isIqama && !settings.adhanEnabled && !test) || uri == null || !play(this@AdhanService, uri)) {
                // Missing/deleted/unreadable file: fall back to a normal notification so the alert is never lost.
                NotificationHelper.post(this@AdhanService, event.copy(sound = com.meeqat.prayer.data.AlertSound.NOTIFICATION),
                    PrayerCalculator.CAIRO, settings.use24Hour, settings.arabicDigits)
                stopPlayback("fallback")
            } else {
                armStopGestures(settings, event)
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Turns on the three ways of handling a playing adhan that v31 had: the level it is given, the volume-key stop
     * and the flip stop. Each one is read from its own switch, and none of them applies to the iqama.
     *
     * The level is planned on every adhan, even with the raise switch off: the shipped app writes
     * `volume_plan | off pct=-1` and, when the adhan ends, `volume_restore | skipped reason=... applied=null` in that
     * case too, and he reads those lines to see that the switch was seen and nothing was touched.
     */
    private fun armStopGestures(settings: AppSettings, event: AlertEvent) {
        if (event.isIqama || event.isReminder) {
            // The iqama and the reminder play at the alarm level the adhan just put back, which can be 0: with the level
            // switch on they get the same raise and restore as the adhan.
            val levelTag = if (event.isIqama) "iqama_level" else "reminder_level"
            if (!settings.adhanVolumeOn) {
                DiagLog.add(this, levelTag, "skipped setting=off")
            } else {
                val controller = AdhanAlarmVolumeController(this)
                volume = controller
                val fraction = controller.raise(settings.adhanVolumePercent)
                heldFraction = fraction ?: 1f
                if (fraction != null) player?.runCatching { setVolume(fraction, fraction) }
                DiagLog.add(this, levelTag, "raised pct=" + settings.adhanVolumePercent + " fraction=" + fraction)
            }
            // His ask: the same two gestures that stop the adhan stop these too, so an iqama that fires while he is at
            // the mosque can be silenced without touching the screen.
            armWatchers(settings, event)
            return
        }
        val controller = AdhanAlarmVolumeController(this)
        volume = controller
        val fraction = controller.raise(if (settings.adhanVolumeOn) settings.adhanVolumePercent else -1)
        heldFraction = fraction ?: 1f
        if (fraction != null) player?.runCatching { setVolume(fraction, fraction) }
        audioLines(settings)
        startBeat(settings)
        // The focus comes after the sound has started, as in the shipped app: a refused request changes nothing.
        val audioFocus = AdhanAudioFocus(this) { action -> handleFocus(action) }
        focus = audioFocus
        audioFocus.request()
        armWatchers(settings, event)
    }

    /**
     * The flip and the volume key, armed for whatever is playing: the adhan, the iqama, and the pre-adhan reminder.
     * Each gesture follows its own switch, so turning one off still turns it off for all three; nothing new is added.
     */
    private fun armWatchers(settings: AppSettings, event: AlertEvent) {
        val kind = when {
            event.isIqama -> "iqama"
            event.isReminder -> "reminder"
            else -> "adhan"
        }
        DiagLog.add(
            this, "flip_setting",
            "on=${settings.stopOnFlip} vol=${settings.stopOnVolumeKey} sensor=" +
                (if (hasAccelerometer()) "present" else "missing") + " kind=" + kind
        )
        if (settings.stopOnVolumeKey) {
            val watch = VolumeKeyStop(this, System.currentTimeMillis()) { stopFromGesture("volume_key") }
            keyStop = watch
            watch.start()
            DiagLog.add(this, "gestures_armed", "kind=" + kind + " volume_key=on")
        }
        if (settings.stopOnFlip) {
            val sensor = FlipStop(this) { stopFromGesture("flip") }
            if (sensor.start()) flip = sensor
            DiagLog.add(this, "gestures_armed", "kind=" + kind + " flip=on")
        } else {
            DiagLog.add(this, "flip_skipped", "setting=off (الإيقاف بالقلب مغلق في الإعدادات) kind=" + kind)
        }
    }

    /** The audio lines the shipped app writes when the adhan starts: the playback configs, then the stream levels. */
    private fun audioLines(settings: AppSettings) {
        val am = getSystemService(AudioManager::class.java)
        val configs = runCatching { am?.activePlaybackConfigurations?.size ?: 0 }.getOrDefault(0)
        DiagLog.add(this, "audio_playback", "configs=$configs playing=" + (player?.isPlaying == true))
        DiagLog.add(this, "adhan_beat", beat(settings))
        if (Build.VERSION.SDK_INT >= 26 && playbackCb == null) {
            val cb = object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                    val playing = player?.isPlaying == true
                    DiagLog.add(
                        this@AdhanService, "audio_playback",
                        "configs=" + (configs?.size ?: 0) + " playing=$playing"
                    )
                }
            }
            runCatching { am?.registerAudioPlaybackCallback(cb, Handler(Looper.getMainLooper())) }
                .onFailure { DiagLog.add(this, "audio_playback", "register_failed " + it.javaClass.simpleName) }
            playbackCb = cb
        }
    }

    /**
     * A beat every half minute while the adhan plays: it is the only line that proves the sound is still running
     * when nothing else is being written.
     */
    private fun startBeat(settings: AppSettings) {
        stopBeat()
        val h = Handler(Looper.getMainLooper())
        val r = object : Runnable {
            override fun run() {
                if (player?.isPlaying == true) {
                    DiagLog.add(this@AdhanService, "adhan_beat", beat(settings))
                    val p = runPrayer
                    val at = runAt
                    if (runReal && runOpen && p != null && at != null) {
                        AdhanRun.heartbeat(this@AdhanService, p, at, System.currentTimeMillis())
                    }
                    h.postDelayed(this, BEAT_MS)
                }
            }
        }
        beatRunnable = r
        h.postDelayed(r, BEAT_MS)
    }

    private fun stopBeat() {
        beatRunnable?.let { r -> Handler(Looper.getMainLooper()).removeCallbacks(r) }
        beatRunnable = null
    }

    /** What the system's focus change asks of the adhan: duck, pause, resume, or stop. */
    private fun handleFocus(action: FocusAction) {
        val mp = player ?: return
        when (action) {
            FocusAction.DUCK -> runCatching { mp.setVolume(heldFraction * 0.2f, heldFraction * 0.2f) }
            FocusAction.UNDUCK -> runCatching { mp.setVolume(heldFraction, heldFraction) }
            FocusAction.PAUSE -> {
                runCatching { if (mp.isPlaying) mp.pause() }
                schedulePauseLimit()
            }
            FocusAction.RESUME -> {
                cancelPauseLimit()
                runCatching { if (!mp.isPlaying) mp.start() }
            }
            FocusAction.STOP -> stopPlayback("focus_lost")
            FocusAction.NONE -> Unit
        }
    }

    /** A call that never ends must not leave the adhan silent for good: after three minutes it is stopped. */
    private fun schedulePauseLimit() {
        cancelPauseLimit()
        val h = Handler(Looper.getMainLooper())
        val r = Runnable {
            DiagLog.add(this, "audio_focus", "paused_too_long")
            stopPlayback("focus_paused_too_long")
        }
        pauseTimer = r
        h.postDelayed(r, PAUSE_LIMIT_MS)
    }

    private fun cancelPauseLimit() {
        pauseTimer?.let { r -> Handler(Looper.getMainLooper()).removeCallbacks(r) }
        pauseTimer = null
    }

    /** Every stream the adhan can be heard on, its ceiling, whether it is muted, and whether the adhan is playing. */
    private fun beat(settings: AppSettings): String {
        val am = getSystemService(AudioManager::class.java)
        fun part(stream: Int): String {
            val level = runCatching { am?.getStreamVolume(stream) ?: -1 }.getOrDefault(-1)
            val max = runCatching { am?.getStreamMaxVolume(stream) ?: -1 }.getOrDefault(-1)
            val muted = runCatching { am?.isStreamMute(stream) ?: false }.getOrDefault(false)
            return "$level/$max" + if (muted) "(muted)" else ""
        }
        return "alarm=" + part(AudioManager.STREAM_ALARM) + " music=" + part(AudioManager.STREAM_MUSIC) +
            " notif=" + part(AudioManager.STREAM_NOTIFICATION) + " playing=" + (player?.isPlaying == true) +
            " volStop=" + settings.stopOnVolumeKey
    }

    private fun hasAccelerometer(): Boolean =
        runCatching {
            getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        }.getOrDefault(false)

    /** A sensor or an observer calls this from its own thread; playback and the service belong to the main thread. */
    private fun stopFromGesture(reason: String) {
        Handler(Looper.getMainLooper()).post { stopPlayback(reason) }
    }

    private fun play(ctx: Context, uri: Uri): Boolean {
        var mp: MediaPlayer? = null
        return try {
            val p = MediaPlayer()
            mp = p
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            // The player holds the CPU for the length of the recording: the belt to the service wakelock's braces. A
            // ROM that ignores it loses nothing, because the service wakelock above is already held.
            runCatching { p.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK) }
            p.setDataSource(ctx, uri)
            p.setOnCompletionListener {
                DiagLog.add(this, "audio_completed")
                stopPlayback("completed")
            }
            p.setOnErrorListener { _, what, extra ->
                DiagLog.add(this, "audio_error", "$what/$extra")
                stopPlayback("error")
                true
            }
            p.prepare()
            p.start()
            // The moment sound really starts, so a log can tell a late start from a start that was then stopped.
            DiagLog.add(this, "audio_started", "pos=" + runCatching { p.currentPosition }.getOrDefault(-1) + "ms")
            player = p
            played = true
            AdhanPlayState.set(true)
            val rp = runPrayer
            val rat = runAt
            if (runReal && rp != null && rat != null) {
                val now = System.currentTimeMillis()
                AdhanRun.begin(this, rp, rat, now)
                runOpen = true
                DiagLog.add(this, "adhan_run", "begin prayer=" + rp.name + " at=" + rat.toEpochMilli() + " now=" + now)
            }
            true
        } catch (t: Exception) {
            // A player that never started must not keep its file handle or its native buffers.
            runCatching { mp?.release() }
            DiagLog.add(this, "audio_play_failed", t.javaClass.simpleName)
            false
        }
    }

    /** Closes the current run record, if one is open, and writes its end line. */
    private fun closeRun(reason: String) {
        val p = runPrayer
        val at = runAt
        if (runReal && p != null && at != null) {
            AdhanRun.end(this, p, at, System.currentTimeMillis())
            DiagLog.add(this, "adhan_run", "end reason=" + reason + " prayer=" + p.name)
        }
        runOpen = false
        runPrayer = null
        runAt = null
        runReal = false
    }

    /**
     * Tears down a run that a new one is replacing, without stopping the service: its record is closed, its gestures
     * and focus released and its level put back before the new adhan raises its own.
     */
    private fun stopPrevious(reason: String) {
        if (player == null && volume == null && flip == null && keyStop == null && focus == null) return
        DiagLog.add(
            this, "playback_stopped",
            "reason=" + reason + " pos=" + (player?.let { runCatching { it.currentPosition }.getOrNull() } ?: -1) + "ms"
        )
        unwatchPlayback()
        stopBeat()
        cancelPauseLimit()
        focus?.abandon()
        focus = null
        player?.runCatching { if (isPlaying) stop(); release() }
        player = null
        flip?.stop(reason)
        flip = null
        keyStop?.stop()
        keyStop = null
        volume?.stop(reason)
        volume = null
        closeRun(reason)
        AdhanPlayState.set(false)
        played = false
    }

    /**
     * Re-plans the coming alarm once an adhan has really ended, so the iqama is counted from the REAL end of the
     * adhan instead of its file length. Never throws, and never blocks the stop.
     */
    private fun replanAfterAdhan(realRun: Boolean) {
        if (!realRun) { played = false; return }
        played = false
        replanScope.launch {
            try {
                val settings = SettingsRepository(this@AdhanService).current()
                val next = AlarmScheduler(this@AdhanService).scheduleNext(settings, java.time.Instant.now().plusSeconds(1))
                DiagLog.add(this@AdhanService, "schedule_after_adhan", "next=" + (next?.prayer?.name ?: "none"))
            } catch (t: Throwable) {
                DiagLog.add(this@AdhanService, "schedule_after_adhan_failed", t.javaClass.simpleName)
            }
        }
    }

    /**
     * Stops the adhan and everything that was watching it. [forced] only matters for the level: true puts the alarm
     * level back even when the user changed it, which is what the service going away should do.
     */
    private fun stopPlayback(reason: String, forced: Boolean = false) {
        DiagLog.add(
            this, "playback_stopped",
            "reason=$reason pos=" + (player?.let { runCatching { it.currentPosition }.getOrNull() } ?: -1) + "ms"
        )
        unwatchPlayback()
        stopBeat()
        cancelPauseLimit()
        focus?.abandon()
        focus = null
        player?.runCatching { if (isPlaying) stop(); release() }
        player = null
        flip?.stop(reason)
        flip = null
        keyStop?.stop()
        keyStop = null
        volume?.stop(reason, forced)
        volume = null
        // Only an adhan that really opened a run record can move the iqama, so only that one re-plans the alarm: a
        // test, an iqama or a fallback must never touch the real schedule.
        val realRun = runOpen && runReal
        closeRun(reason)
        AdhanPlayState.set(false)
        releasePlayLock()
        replanAfterAdhan(realRun)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        unwatchPlayback()
        stopBeat()
        cancelPauseLimit()
        focus?.abandon()
        focus = null
        player?.runCatching { release() }
        player = null
        flip?.stop("destroy")
        flip = null
        keyStop?.stop()
        keyStop = null
        volume?.stop("destroy", forced = true)
        volume = null
        val realRun = runOpen && runReal
        closeRun("destroy")
        AdhanPlayState.set(false)
        releasePlayLock()
        replanAfterAdhan(realRun)
        scope.cancel()
        super.onDestroy()
    }

    private fun acquirePlayLock() {
        if (playLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        val lock = runCatching { pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "meeqat:adhan-play") }.getOrNull() ?: return
        lock.setReferenceCounted(false)
        val ok = runCatching { lock.acquire(PLAY_LOCK_CAP_MS) }.isSuccess
        playLock = if (ok) lock else null
        DiagLog.add(this, "playback_wakelock", "acquired held=${lock.isHeld} cap=${PLAY_LOCK_CAP_MS / 60_000}min")
    }

    private fun releasePlayLock() {
        val lock = playLock ?: return
        playLock = null
        runCatching { if (lock.isHeld) lock.release() }
        DiagLog.add(this, "playback_wakelock", "released")
    }

    private fun unwatchPlayback() {
        playbackCb?.let { cb ->
            runCatching { getSystemService(AudioManager::class.java)?.unregisterAudioPlaybackCallback(cb) }
        }
        playbackCb = null
    }

    companion object {
        const val FOREGROUND_ID = 7001
        private const val PAUSE_LIMIT_MS = 180_000L
        private const val BEAT_MS = 30_000L

        /**
         * A cap on the playback wakelock, so a service that somehow never stops cannot hold the CPU for ever. An adhan
         * recording is about five minutes; the longest one in the library is well under this.
         */
        private const val PLAY_LOCK_CAP_MS = 15 * 60_000L

        /** Plays a preview of the selected file (from the settings screen). Returns the player or null on failure. */
        fun preview(ctx: Context, uri: Uri): MediaPlayer? = try {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setDataSource(ctx, uri)
                prepare()
                start()
            }
        } catch (t: Exception) { null }
    }
}
