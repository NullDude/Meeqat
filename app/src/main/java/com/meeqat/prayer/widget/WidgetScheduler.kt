package com.meeqat.prayer.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.NextTarget
import com.meeqat.prayer.notify.DiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.ZonedDateTime

/**
 * The two alarms that keep a placed card right when nobody touches it.
 *
 * He had to shrink and grow the widget to make it move from «الظهر» to «الجمعة», which means the only thing repainting
 * it was the launcher's resize callback. The card itself was never wrong: every draw computes the whole card from the
 * moment it is drawn (see [WidgetDataFactory]), so a repaint is all it needs. What was missing was anything that asks
 * for one on a schedule.
 *
 * [ACTION_BOUNDARY] is that schedule: ONE exact, wake-capable alarm at the next moment the card's content changes on its
 * own — the coming prayer time, or midnight, whichever comes first. When it fires the card is repainted and the next one
 * is armed from the new moment, so the chain never ends and never accumulates. The prayer instant moves the star, the
 * «باقي على …» line and the countdown to the next prayer; midnight turns «الظهر» into «الجمعة» and back. Both of those
 * happen with the phone asleep, because the alarm is the same class the adhan uses — the one his own log shows arriving
 * on his phone within two seconds, in Doze, at night. About seven wakes a day, each of which repaints and re-arms.
 *
 * [ACTION_MINUTE] is not a schedule of its own: it is a plain, inexact, non-waking alarm a minute ahead, re-armed by
 * itself and by every repaint. It exists only for the seconds. The countdown's seconds are written by the app, not by a
 * Chronometer (a Chronometer formats with the launcher's locale, so on his Arabic phone it draws Arabic-Indic digits
 * beside Latin times), which means something has to wake the app to write them. It asks for no wake-up: while the phone
 * sleeps this alarm simply waits, and the moment the phone is awake again it fires and the seconds resume, so the
 * countdown is never frozen behind a resize.
 *
 * Both alarms are re-armed from every place the app already knows something changed: a process start, a settings write,
 * the launcher asking for an update, a reboot, an app update, a clock or time-zone change, a new civil day, and the end
 * of a delivered prayer alert.
 */
object WidgetScheduler {

    /** The exact alarm at the next moment the card changes by itself. */
    const val ACTION_BOUNDARY = "com.meeqat.prayer.widget.BOUNDARY"

    /** The inexact, non-waking minute that keeps the app-written seconds moving while the phone is awake. */
    const val ACTION_MINUTE = "com.meeqat.prayer.widget.MINUTE"

    private const val REQ_BOUNDARY = 7310
    private const val REQ_MINUTE = 7311

    /**
     * Fired a little after the boundary, not on it: a card drawn at exactly 11:50:00.000 can still be told that the
     * coming time is 11:50, because the times are computed to the second. Two seconds makes the new interval certain.
     */
    private const val BOUNDARY_MARGIN_MS = 2_000L

    private const val MINUTE_MS = 60_000L

    /**
     * The clock the card and its alarms are drawn against. A `var` so a test can stand at a chosen moment — a Friday
     * morning, the last second before midnight — instead of waiting for the real clock to get there.
     */
    internal var clock: () -> ZonedDateTime = { ZonedDateTime.now() }

    /**
     * The next moment the card's content changes on its own: the coming prayer time, or the coming midnight when that
     * is sooner. Pure, so the whole schedule can be checked without an alarm manager.
     */
    fun nextChange(settings: AppSettings, now: ZonedDateTime): ZonedDateTime {
        val loc = settings.activeLocation
        val target = NextTarget.compute(loc.latitude, loc.longitude, now, settings.asr)
        val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        return if (target.at.isBefore(midnight)) target.at else midnight
    }

    /** Reads the stored settings and arms both alarms. Called from receivers, which may not block their thread. */
    fun syncAsync(ctx: Context) {
        val app = ctx.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val settings = runCatching {
                withTimeout(WidgetRender.SETTINGS_TIMEOUT_MS) { SettingsRepository(app).settings.first() }
            }.onFailure {
                DiagLog.add(app, "widget_alarm_settings", it.javaClass.simpleName + ": " + it.message)
            }.getOrNull() ?: return@launch
            arm(app, settings, clock())
        }
    }

    /**
     * Arms the boundary alarm for [settings] as of [now], and the minute that follows it. Safe to call on every repaint:
     * each alarm has one fixed identity, so the later call replaces the earlier one instead of adding to it.
     */
    fun arm(ctx: Context, settings: AppSettings, now: ZonedDateTime = clock()) {
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        if (!WidgetRender.anyWidgetPresent(app)) {
            cancel(app)
            return
        }
        val nowMs = now.toInstant().toEpochMilli()
        val change = nextChange(settings, now)
        // A boundary that has already passed (a clock set back, a long sleep) is not armed in the past: the card is
        // repainted now instead, and the chain continues from here.
        val at = maxOf(change.toInstant().toEpochMilli() + BOUNDARY_MARGIN_MS, nowMs + 1_000L)
        val boundary = boundaryIntent(app)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        val armed = runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, boundary)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, boundary)
        }.onFailure {
            DiagLog.add(app, "widget_alarm_failed", it.javaClass.simpleName + ": " + it.message)
        }
        if (armed.isSuccess) {
            DiagLog.add(
                app, "widget_alarm",
                "at=" + Instant.ofEpochMilli(at) + " change=" + change + " exact=" + exact
            )
        }
        // The minute only ever asks for a wake-up it does not get: RTC, inexact, no WAKEUP flag.
        runCatching { am.set(AlarmManager.RTC, nowMs + MINUTE_MS, minuteIntent(app)) }
            .onFailure { DiagLog.add(app, "widget_minute_failed", it.javaClass.simpleName + ": " + it.message) }
    }

    /** Drops both alarms: the last card is gone, so there is nothing left to redraw. */
    fun cancel(ctx: Context) {
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(boundaryIntent(app)) }
        runCatching { am.cancel(minuteIntent(app)) }
    }

    private fun boundaryIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, REQ_BOUNDARY,
        Intent(ctx, WidgetRefreshReceiver::class.java).setAction(ACTION_BOUNDARY),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun minuteIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, REQ_MINUTE,
        Intent(ctx, WidgetRefreshReceiver::class.java).setAction(ACTION_MINUTE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
