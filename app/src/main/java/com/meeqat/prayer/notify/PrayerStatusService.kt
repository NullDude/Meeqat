package com.meeqat.prayer.notify

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.NextTarget
import com.meeqat.prayer.domain.PrayerCalculator
import com.meeqat.prayer.widget.WidgetPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * The persistent status notification: the coming time, its clock, and a countdown that keeps ticking.
 *
 * It never wakes the device for a prayer; the alerts do that. This service exists so the notification is already
 * on screen when the user looks, and it sleeps exactly until the next time changes rather than polling.
 */
class PrayerStatusService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loop: Job? = null

    /** When the recent re-posts happened, so a misbehaving system cannot spin the service. */
    private val reposts = ArrayDeque<Long>()
    private var throttleLogged = false

    /** The model on screen, so a wake-up can tell whether what is shown has gone stale. */
    private var shown: StatusModel? = null

    /**
     * The screen coming on is the moment to check the notification is still telling the truth: the countdown loop
     * sleeps on uptime, which stops in deep sleep, so what is on screen can be hours behind.
     */
    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val model = shown ?: return
            if (model.nextChangeMs > System.currentTimeMillis()) return
            DiagLog.add(this@PrayerStatusService, "status_refresh_stale", "was=" + model.next.name)
            refreshNow("stale")
        }
    }

    override fun onCreate() {
        super.onCreate()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenOn, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_REPOST) {
            // The user swiped the permanent notification away, or «Clear all» took it. It has to be back within about a
            // second, and the service has to be foreground again, not merely notified.
            if (!repostAllowed()) return START_STICKY
            scope.launch {
                val settings = SettingsRepository(this@PrayerStatusService).current()
                if (!settings.showStatusNotification) {
                    // The setting says it should stay away: the same behaviour as a normal start with it off.
                    DiagLog.add(this@PrayerStatusService, "status_service_stopped", "setting off")
                    stopEverything()
                    return@launch
                }
                val model = StatusModel.build(settings, ZonedDateTime.now(PrayerCalculator.CAIRO))
                val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
                ServiceCompat.startForeground(this@PrayerStatusService, STATUS_ID, buildNotification(model, settings), type)
                DiagLog.add(this@PrayerStatusService, "status_notification_dismissed_reposted")
                // The loop is left alone when it is running; only a service that somehow lost it starts one.
                if (loop?.isActive != true) startLoop()
            }
            return START_STICKY
        }
        if (intent?.action == ACTION_REFRESH) {
            // The alarm that fires the moment the coming time passes: switch the notification to the next prayer.
            // A refresh a prayer alarm asked for carries that event's key; the 4004 alarm carries nothing.
            refreshNow(
                if (intent.hasExtra(EXTRA_REFRESH_EVENT)) "alert" else "alarm",
                intent.getStringExtra(EXTRA_REFRESH_EVENT)
            )
            return START_STICKY
        }
        startForegroundCompat()
        DiagLog.add(this, "status_service_started")
        scope.launch {
            val settings = SettingsRepository(this@PrayerStatusService).current()
            if (!settings.showStatusNotification) {
                DiagLog.add(this@PrayerStatusService, "status_service_stopped", "setting off")
                stopEverything()
                return@launch
            }
            refresh(settings)
            startLoop()
        }
        return START_STICKY
    }

    /**
     * Rebuilds and re-posts the notification now, renewing the foreground state, re-arming the refresh alarm and making
     * sure the loop is running. Used by the refresh alarm and by the screen-on check.
     */
    private fun refreshNow(why: String, eventKey: String? = null) {
        scope.launch {
            val settings = SettingsRepository(this@PrayerStatusService).current()
            if (!settings.showStatusNotification) {
                DiagLog.add(this@PrayerStatusService, "status_service_stopped", "setting off")
                stopEverything()
                return@launch
            }
            val model = StatusModel.build(settings, ZonedDateTime.now(PrayerCalculator.CAIRO))
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this@PrayerStatusService, STATUS_ID, buildNotification(model, settings), type)
            shown = model
            armRefreshAlarm(model.nextChangeMs)
            // One line per refresh, naming which of the three triggers asked for it: the 4004 alarm, the screen
            // coming on, or a prayer alarm wanting the refresh itself. The prayer alarm's line also carries the
            // event that fired, so his log shows the prayer and the new coming time together.
            DiagLog.add(
                this@PrayerStatusService,
                when (why) {
                    "stale" -> "status_refresh_stale"
                    "alert" -> "status_refresh_from_alert"
                    else -> "status_refresh_alarm"
                },
                if (eventKey.isNullOrEmpty()) "next=" + model.next.name
                else "ev=$eventKey next=" + model.next.name
            )
            if (loop?.isActive != true) startLoop()
        }
    }

    /** One alarm, its own request code, that wakes the service a second after the coming time passes. */
    private fun armRefreshAlarm(nextChangeMs: Long) {
        val am = getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getForegroundService(
            this, REFRESH_REQUEST_CODE,
            Intent(this, PrayerStatusService::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = nextChangeMs + 1_000L
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }.onFailure { DiagLog.add(this, "status_refresh_alarm_failed", it.javaClass.simpleName) }
    }

    private fun cancelRefreshAlarm() {
        val am = getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getForegroundService(
            this, REFRESH_REQUEST_CODE,
            Intent(this, PrayerStatusService::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        am.cancel(pi)
        pi.cancel()
    }

    /** The countdown loop: sleep until the coming time changes, post, repeat. Started once, never twice. */
    private fun startLoop() {
        loop?.cancel()
        loop = scope.launch {
            while (true) {
                val s = SettingsRepository(this@PrayerStatusService).current()
                if (!s.showStatusNotification) {
                    DiagLog.add(this@PrayerStatusService, "status_service_stopped", "setting off")
                    stopEverything()
                    return@launch
                }
                val model = StatusModel.build(s, ZonedDateTime.now(PrayerCalculator.CAIRO))
                post(model, s)
                // Sleep until the next time changes, plus two seconds of slack so the tick lands after it,
                // and never less than five seconds so a bad clock cannot spin the loop.
                // Rebuild just after the coming time passes, not two seconds after: with a Chronometer the
                // countdown would read a small negative number in that gap, so keep the slack short.
                val wait = (model.nextChangeMs - System.currentTimeMillis() + 400L).coerceAtLeast(5_000L)
                delay(wait)
            }
        }
    }

    /**
     * True when this re-post may go ahead. Five in ten seconds are allowed; past that the window is throttled and the
     * line is written once, so a system that keeps dismissing the notification cannot spin the service.
     */
    private fun repostAllowed(): Boolean {
        val now = SystemClock.elapsedRealtime()
        while (reposts.isNotEmpty() && now - reposts.first() >= REPOST_WINDOW_MS) reposts.removeFirst()
        if (reposts.isEmpty()) throttleLogged = false
        if (reposts.size >= REPOST_MAX_PER_WINDOW) {
            if (!throttleLogged) {
                throttleLogged = true
                DiagLog.add(this, "status_repost_throttled", "count=" + reposts.size + " window=10s")
            }
            return false
        }
        reposts.addLast(now)
        return true
    }

    /**
     * What runs when the notification is dismissed. The service is already running and foreground when that happens, so
     * a plain getService is allowed. Request code 4003 is not used by the alarms (4001) or their show intent (4002).
     */
    private fun deleteIntent(): PendingIntent = PendingIntent.getService(
        this, REPOST_REQUEST_CODE,
        Intent(this, PrayerStatusService::class.java).setAction(ACTION_REPOST),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOn) }
        loop?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        // Before the model is known the notification says it is updating, in v31's own shape: the compact RemoteViews
        // with «جارٍ التحديث…» on the prayer line and the Hijri line and countdown hidden.
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val placeholder = RemoteViews(packageName, R.layout.notif_status).apply {
            setInt(R.id.notif_mark, "setColorFilter", if (night) 0xFFE6C77A.toInt() else 0xFFC49A3A.toInt())
            setInt(R.id.notif_word, "setColorFilter", if (night) 0xFFE6C77A.toInt() else 0xFFC49A3A.toInt())
            setTextViewText(R.id.notif_prayer, "جارٍ التحديث…")
            setTextColor(R.id.notif_prayer, if (night) 0xFFFBF6E9.toInt() else 0xFF14201F.toInt())
            setViewVisibility(R.id.notif_hijri, android.view.View.GONE)
            setViewVisibility(R.id.notif_countdown, android.view.View.GONE)
        }
        val notification = NotificationCompat.Builder(this, NotificationHelper.CH_STATUS)
            .setSmallIcon(com.meeqat.prayer.R.drawable.ic_stat_crescent)
            .setCustomContentView(placeholder)
            .setContentTitle("ميقات")
            .setContentText("جارٍ التحديث…")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            // The placeholder carries the same delete intent as the real one: without it, a swipe in the second
            // before the first refresh would leave the notification gone until the next prayer.
            .setDeleteIntent(deleteIntent())
            .build()
        // The service type exists only from API 34; below it the same call is made without a type.
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, STATUS_ID, notification, type)
    }

    private fun refresh(settings: com.meeqat.prayer.data.AppSettings) {
        try {
            val model = StatusModel.build(settings, ZonedDateTime.now(PrayerCalculator.CAIRO))
            post(model, settings)
            DiagLog.add(this, "status_service_refreshed", model.next.name)
        } catch (t: Throwable) {
            DiagLog.add(this, "status_service_refresh_failed", t.javaClass.simpleName)
        }
    }

    private fun post(model: StatusModel, settings: AppSettings) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(STATUS_ID, buildNotification(model, settings))
        shown = model
        // Every post re-arms it, so the loop, the re-post and the refresh all leave the same single alarm behind.
        armRefreshAlarm(model.nextChangeMs)
    }

    /**
     * v31's own notification: two RemoteViews, the compact one and the expanded one, each a crescent and a wordmark
     * tinted with the app's gold, a ticking countdown, «prayer · time» and the Hijri date. The countdown is a system
     * Chronometer running down to the coming time, so it keeps moving without the app waking up.
     */
    private fun buildNotification(model: StatusModel, settings: AppSettings): Notification {
        val dark = WidgetPalette.isDark(this, settings.theme)
        val gold = if (dark) 0xFFE6C77A.toInt() else 0xFFC49A3A.toInt()
        val ink = if (dark) 0xFFFBF6E9.toInt() else 0xFF14201F.toInt()
        val muted = if (dark) 0xFFCBD3CF.toInt() else 0xFF3F4B47.toInt()

        fun views(layout: Int, mark: Int, word: Int, countdown: Int, prayer: Int, hijri: Int): RemoteViews {
            val rv = RemoteViews(packageName, layout)
            rv.setInt(mark, "setColorFilter", gold)
            rv.setInt(word, "setColorFilter", gold)
            rv.setTextViewText(prayer, model.title)
            rv.setTextViewText(hijri, model.hijri)
            rv.setTextColor(prayer, ink)
            // v31 colours both the Hijri line and the countdown with its secondary colour (C.f light, C.g dark).
            rv.setTextColor(hijri, muted)
            rv.setTextColor(countdown, muted)
            // A Chronometer counts in the elapsedRealtime timebase, not in wall-clock time. Handing it the epoch
            // millis of the coming prayer made it count up from 1970, which is the 499046 hours his phone showed.
            // Convert the remaining time into that timebase, and never let it go negative on a stale model.
            val remaining = (model.nextChangeMs - System.currentTimeMillis()).coerceAtLeast(0L)
            rv.setChronometerCountDown(countdown, true)
            rv.setChronometer(countdown, SystemClock.elapsedRealtime() + remaining, null, true)
            return rv
        }

        val compact = views(
            R.layout.notif_status, R.id.notif_mark, R.id.notif_word, R.id.notif_countdown,
            R.id.notif_prayer, R.id.notif_hijri
        )
        val expanded = views(
            R.layout.notif_status_big, R.id.notif_mark_big, R.id.notif_word_big, R.id.notif_countdown_big,
            R.id.notif_prayer_big, R.id.notif_hijri_big
        )
        return NotificationCompat.Builder(this, NotificationHelper.CH_STATUS)
            .setSmallIcon(R.drawable.ic_stat_crescent)
            .setCustomContentView(compact)
            .setCustomBigContentView(expanded)
            .setContentTitle(model.title)
            .setContentText(model.hijri)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // v31 sets the notification's substitution name to a zero-width space, so the header shows no app name.
            .addExtras(Bundle().apply { putCharSequence("android.substName", "\u200b") })
            // Dismissing it brings it straight back: on Android 13 and 14 an ongoing notification can be swiped away
            // and «Clear all» takes it too, and until now it only returned at the next prayer.
            .setDeleteIntent(deleteIntent())
            .build()
    }

    private fun stopEverything() {
        cancelRefreshAlarm()
        loop?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val ACTION_STOP = "com.meeqat.prayer.STATUS_STOP"
        const val ACTION_REPOST = "com.meeqat.prayer.STATUS_REPOST"
        const val ACTION_REFRESH = "com.meeqat.prayer.STATUS_REFRESH"
        const val STATUS_ID = 7002
        private const val REPOST_REQUEST_CODE = 4003
        /** The status-refresh alarm: 4001 and 4002 are the prayer alarms, 4003 is the re-post. */
        private const val REFRESH_REQUEST_CODE = 4004
        /**
         * Set when a prayer alarm asks for the refresh: it carries that alert's event key. Its absence means the
         * 4004 alarm, which is how the two are told apart in the log.
         */
        private const val EXTRA_REFRESH_EVENT = "refresh_event"
        private const val REPOST_WINDOW_MS = 10_000L
        private const val REPOST_MAX_PER_WINDOW = 5

        /** Starts or stops the service to match the stored setting. Called on every process start. */
        fun syncAsync(ctx: Context) {
            val app = ctx.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                val s = SettingsRepository(app).current()
                if (s.showStatusNotification) start(app) else stop(app)
            }
        }

        fun start(ctx: Context) {
            val i = Intent(ctx, PrayerStatusService::class.java)
            androidx.core.content.ContextCompat.startForegroundService(ctx, i)
        }

        /**
         * A prayer alarm asking for the refresh itself. The adhan alarm is a setAlarmClock alarm and arrived within
         * 0.04 to 1.7 seconds of its time on his phone even at night, where the 4004 alarm can be two to three
         * minutes late in Doze. This starts the service with [ACTION_REFRESH] and nothing else: the rebuild, the
         * re-post, the 4004 re-arm and the loop are the ones [refreshNow] already does.
         */
        fun refreshFromAlert(ctx: Context, eventKey: String? = null) {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, PrayerStatusService::class.java)
                    .setAction(ACTION_REFRESH)
                    .putExtra(EXTRA_REFRESH_EVENT, eventKey ?: "")
            )
        }

        fun stop(ctx: Context) {
            val i = Intent(ctx, PrayerStatusService::class.java).setAction(ACTION_STOP)
            ctx.startService(i)
        }
    }
}
