package com.meeqat.prayer.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import java.time.Instant

/**
 * Schedules exactly ONE pending alarm: the next alert event. When it fires the receiver delivers it and schedules
 * the following one. A single PendingIntent identity (fixed request code, FLAG_UPDATE_CURRENT) means an earlier
 * schedule is always replaced, so duplicate alarms cannot accumulate, and a stale Adhan can never survive a
 * location or settings change.
 */
class AlarmScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    private fun pendingIntent(extras: Intent.() -> Unit = {}, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent {
        val i = Intent(context, AlertReceiver::class.java).setAction(AlertReceiver.ACTION_ALERT).apply(extras)
        return PendingIntent.getBroadcast(context, REQUEST_CODE, i, flags or PendingIntent.FLAG_IMMUTABLE)!!
    }

    fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()

    fun cancel() {
        val existing = PendingIntent.getBroadcast(
            context, REQUEST_CODE,
            Intent(context, AlertReceiver::class.java).setAction(AlertReceiver.ACTION_ALERT),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (existing != null) { alarmManager.cancel(existing); existing.cancel() }
    }

    /** Computes the next event from [settings] and replaces whatever alarm was set before. Returns it. */
    fun scheduleNext(settings: AppSettings, now: Instant = Instant.now()): AlertEvent? {
        NotificationHelper.ensureChannels(context)
        // The clock baseline travels with every schedule write, so a backward jump is measured from the last time the
        // alarms were known to be right.
        ClockGuard.noteNow(context)
        // Which settings this plan is built from, and since when: the missed-alert notice must not speak about an
        // alert that fell due before the setting creating it was switched on.
        notePlanSince(settings)
        val event = AlertPlanner.next(
            settings, PrayerCalculator.CAIRO, now,
            // The iqama waits for the adhan that really plays, so its trigger needs the real length of that recording
            // and the state of the run in progress, not a guess.
            adhanDurationMs = { ref -> com.meeqat.prayer.data.SoundStore.durationMs(context, ref) },
            runState = { p, at -> AdhanRun.state(context, p, at, System.currentTimeMillis()) },
        )
        if (event == null) { cancel(); return null }
        val pi = pendingIntent(extras = {
            putExtra(AlertReceiver.EXTRA_PRAYER, event.prayer.name)
            putExtra(AlertReceiver.EXTRA_REMINDER, event.isReminder)
            putExtra(AlertReceiver.EXTRA_REMINDER_MIN, event.reminderMinutes)
            putExtra(AlertReceiver.EXTRA_TRIGGER, event.triggerAt.toEpochMilli())
            putExtra(AlertReceiver.EXTRA_PRAYER_AT, event.prayerAt.toEpochMilli())
            putExtra(AlertReceiver.EXTRA_SOUND, event.sound.name)
            putExtra(AlertReceiver.EXTRA_IQAMA, event.isIqama)
        })
        val at = event.triggerAt.toEpochMilli()
        // The slot remembers which event is scheduled, so a replacement can name both events in the log instead of
        // leaving "something was replaced" as the only trace.
        val slot = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // The first moment this install armed anything. The missed-alert notice only speaks about alerts that fell due
        // after it: a phone that just installed the app must not be told it missed this morning's prayers.
        if (!slot.contains(KEY_ARMED_AT)) slot.edit().putLong(KEY_ARMED_AT, System.currentTimeMillis()).apply()
        val previous = slot.getString(KEY_SLOT, null)
        val exact = canScheduleExact()
        if (previous != null && previous != event.key) {
            DiagLog.add(context, "alarm_replaced", "old=$previous new=${event.key}")
        }
        // Every event kind is an alarm-clock alarm now: the adhan, the iqama, and the reminder. His own log from the
        // night of 11 to 12 December settled it: with the ordinary exact class the Fajr reminder arrived two minutes
        // late and the Fajr as-Sadiq reminder three minutes late, because the phone was in Doze, while the adhan, which
        // was already on this class, arrived at 05:09:00.042. The price is that the status bar and the system's «next
        // alarm» show the time of the next event, a reminder included.
        val alarmClock = exact
        // The line names the call that is actually made. It used to say "setAlarmClock" for both branches, which was not
        // what the code did: setExactAndAllowWhileIdle is exact, but it is not an alarm clock (no icon in the status bar,
        // and the system may batch several of them), so the log claimed more than it delivered. The field names and their
        // order are the shipped app's; the values are this app's own calls.
        DiagLog.add(
            context, "alarm_class",
            "kind=" + when {
                alarmClock -> "SET_ALARM_CLOCK"
                exact -> "SET_EXACT_AND_ALLOW_WHILE_IDLE"
                else -> "SET_AND_ALLOW_WHILE_IDLE"
            } + " exactPermitted=$exact sdk=${Build.VERSION.SDK_INT}" + when {
                alarmClock -> " requested=setAlarmClock unavailable=none substitute=none timing=guaranteed"
                exact -> " requested=setExactAndAllowWhileIdle unavailable=none substitute=none timing=guaranteed"
                // What the app asks for is the same for every kind now, so the fallback names the same call.
                else -> " requested=setAlarmClock unavailable=exact_alarm_permission_denied " +
                    "substitute=setAndAllowWhileIdle timing=NOT_GUARANTEED"
            }
        )
        when {
            // The status-bar entry is the price of this class: the system shows it, and the app is what opens when the
            // user taps it.
            alarmClock -> alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(
                    at,
                    PendingIntent.getActivity(
                        context, SHOW_REQUEST_CODE, Intent(context, com.meeqat.prayer.MainActivity::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                ),
                pi
            )
            exact -> alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else -> alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
        // Which event was armed, and whether the call that armed it was exact.
        val kind = if (event.isIqama) ":iqama" else if (event.isReminder) ":reminder" else ""
        DiagLog.add(
            context, "scheduled",
            event.prayer.name + kind + " at " + event.triggerAt + (if (exact) " exact" else " INEXACT")
        )
        slot.edit().putString(KEY_SLOT, event.key).apply()
        return event
    }

    /**
     * Writes the moment the plan-building settings last changed. The fingerprint holds only what the plan is computed
     * from, so a theme or a widget change does not move it, while the reminder minutes, the iqama switch and wait, the
     * alert types, the adhan file, the Asr method, the Fajr mode and the location do.
     *
     * Why it exists: on 13 December the general reminder and the general iqama were switched on after 14:20, and at
     * 14:26 the app announced that Dhuhr's 11:29 reminder and 12:02 iqama had been missed. They had never been in the
     * plan while they were due: the settings that create them did not exist yet. A missed alert means the app was
     * supposed to deliver something and did not; it does not mean the app was asked for it after the fact.
     */
    private fun notePlanSince(settings: AppSettings) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val fingerprint = planFingerprint(settings)
        if (prefs.getString(KEY_PLAN_FP, null) == fingerprint) return
        prefs.edit()
            .putString(KEY_PLAN_FP, fingerprint)
            .putLong(KEY_PLAN_SINCE, System.currentTimeMillis())
            .apply()
    }

    companion object {
        const val REQUEST_CODE = 4001
        private const val SHOW_REQUEST_CODE = 4002
        private const val PREFS = "meeqat_alarm"
        private const val KEY_SLOT = "slot"
        private const val KEY_ARMED_AT = "armed_at"
        private const val KEY_PLAN_FP = "plan_fp"
        private const val KEY_PLAN_SINCE = "plan_since"

        /** When the plan-building settings last changed, or 0 when this build never wrote one. */
        fun planSince(context: Context): Long =
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_PLAN_SINCE, 0L)

        /** Everything the plan is computed from, in a fixed order: prayer order never changes, so the string is stable. */
        private fun planFingerprint(s: AppSettings): String = buildString {
            append(s.asr).append('|').append(s.fajrMode).append('|')
            append(s.activeLocation.latitude).append(',').append(s.activeLocation.longitude).append('|')
            append(s.generalReminderMinutes).append('|').append(s.generalReminderSoundId).append('|')
            append(s.reminderSoundEnabled).append('|').append(s.generalAlertSound).append('|')
            append(s.generalIqamaEnabled).append('|').append(s.generalIqamaWaitMinutes).append('|')
            append(s.adhanUri).append('|').append(s.iqamaGeneralSound).append('|').append(s.iqamaGeneralEnabled).append('|')
            for (p in Prayer.alertables) {
                val a = s.alertFor(p)
                append(p.name).append(':').append(a.enabled).append(a.sound).append(a.soundIsCustom)
                append(a.reminderMinutes).append(a.reminderIsCustom).append(a.reminderSoundId)
                append(a.iqamaEnabled).append(a.iqamaIsCustom).append(a.iqamaWaitMinutes)
                append(a.audioUri).append(a.iqamaSound).append(';')
            }
        }

        /** When this install first armed an alarm, or 0 when it never has. */
        fun armedSince(context: Context): Long =
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_ARMED_AT, 0L)

        fun eventFromExtras(i: Intent): AlertEvent? {
            val prayer = runCatching { Prayer.valueOf(i.getStringExtra(AlertReceiver.EXTRA_PRAYER) ?: "") }.getOrNull()
                ?: return null
            val sound = runCatching { AlertSound.valueOf(i.getStringExtra(AlertReceiver.EXTRA_SOUND) ?: "") }
                .getOrDefault(AlertSound.NOTIFICATION)
            return AlertEvent(
                prayer, i.getBooleanExtra(AlertReceiver.EXTRA_REMINDER, false),
                i.getIntExtra(AlertReceiver.EXTRA_REMINDER_MIN, 0),
                Instant.ofEpochMilli(i.getLongExtra(AlertReceiver.EXTRA_TRIGGER, 0L)),
                Instant.ofEpochMilli(i.getLongExtra(AlertReceiver.EXTRA_PRAYER_AT, 0L)),
                sound, i.getBooleanExtra(AlertReceiver.EXTRA_IQAMA, false)
            )
        }

        /** Re-plans from the stored settings. Called on boot, time/zone change, app update, settings and location changes. */
        suspend fun reschedule(context: Context) {
            val settings = SettingsRepository(context).current()
            AlarmScheduler(context).scheduleNext(settings)
        }
    }
}
