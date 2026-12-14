package com.meeqat.prayer.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/**
 * Delivers every alert that is due according to the CURRENT settings and location, then schedules the next one.
 * Because delivery is decided from a fresh plan (not from the alarm's extras), an outdated alert after a location,
 * mode or settings change can never be delivered, and a delivered key is never delivered twice.
 */
class AlertReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALERT) return
        val pending = goAsync()
        val app = context.applicationContext
        // The shipped app's first line, written before anything is planned or delivered.
        DiagLog.add(app, "alarm_received")
        CoroutineScope(Dispatchers.Default).launch {
            var settings: com.meeqat.prayer.data.AppSettings? = null
            // What this alarm really delivered, so the status refresh can name the prayer in the log.
            var deliveredKeys: String? = null
            try {
                settings = SettingsRepository(app).current()
                // A delivery that throws is logged, not rethrown: the receiver must not die with the alert it failed
                // to deliver, and the next alert still has to be set.
                try {
                    deliveredKeys = deliverDue(app, settings, Instant.now()).joinToString(",") { it.key }
                } catch (t: Exception) {
                    DiagLog.add(app, "deliver_failed", t.toString())
                }
            } catch (t: Exception) {
                DiagLog.add(app, "settings_read_failed", t.toString())
            } finally {
                // The next alert is always set, even when reading the settings or delivering the current one failed,
                // so one bad alert can never end the chain. Its own failure is logged and goes no further.
                try {
                    val next = settings ?: SettingsRepository(app).current()
                    AlarmScheduler(app).scheduleNext(next, Instant.now().plusSeconds(1))
                } catch (t: Exception) {
                    DiagLog.add(app, "schedule_next_failed", t.toString())
                }
                // The prayer alarm is the exact one, so the permanent notification is switched to the next time here,
                // in the same moment the prayer arrives, instead of waiting for the 4004 alarm that Doze can hold
                // back by minutes. It runs after every prayer alarm whatever its kind, because a refresh with the
                // same content costs nothing and keeps the notification right when a prayer's adhan is switched off.
                // A failure here is logged and goes no further: the next alarm is already set and pending.finish()
                // still happens. When the settings could not be read, settings is null and this is skipped: the
                // screen-on check and the 4004 alarm still cover that case.
                try {
                    if (settings?.showStatusNotification == true) {
                        PrayerStatusService.refreshFromAlert(app, deliveredKeys)
                    }
                } catch (t: Exception) {
                    DiagLog.add(app, "status_refresh_from_alert_failed", t.javaClass.simpleName)
                }
                // A prayer alarm is the moment the widget's star, its «باقي على …» line and its countdown move on. The
                // widget has its own boundary alarm for this, so this is the same repaint arriving by the second route:
                // the card is right when the adhan is heard, not a few seconds later.
                try {
                    com.meeqat.prayer.widget.WidgetRender.refreshAll(app)
                } catch (t: Exception) {
                    DiagLog.add(app, "widget_refresh_from_alert_failed", t.javaClass.simpleName)
                }
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ALERT = "com.meeqat.prayer.ALERT"
        const val EXTRA_PRAYER = "prayer"
        const val EXTRA_REMINDER = "reminder"
        const val EXTRA_REMINDER_MIN = "reminder_min"
        const val EXTRA_TRIGGER = "trigger"
        const val EXTRA_PRAYER_AT = "prayer_at"
        const val EXTRA_SOUND = "sound"
        const val EXTRA_IQAMA = "iqama"
        /** How late an adhan or an iqama may be and still be worth delivering. Reminders are not bounded by this: see
         * [com.meeqat.prayer.domain.AlertPlanner.due]. */
        val MAX_LATE: Duration = Duration.ofMinutes(10)

        /** Past this, a delivered reminder writes the reminder_late line with its delay. */
        private const val REMINDER_LATE_MS = 120_000L
        private const val PREFS = "meeqat_delivery"
        private const val KEY_DELIVERED = "delivered_keys"

        /** Delivers all due events at [now]. Returns the delivered events (testable entry point). */
        fun deliverDue(ctx: Context, settings: com.meeqat.prayer.data.AppSettings, now: Instant): List<AlertEvent> {
            val nowMs = now.toEpochMilli()
            val delivered = AlertState.terminalKeys(ctx)
            reportMissed(ctx, settings, now, nowMs, delivered)
            val due = AlertPlanner.due(
                settings, PrayerCalculator.CAIRO, now, MAX_LATE, delivered,
                adhanDurationMs = { ref -> com.meeqat.prayer.data.SoundStore.durationMs(ctx, ref) },
                runState = { p, at -> AdhanRun.state(ctx, p, at, nowMs) },
                // When this prayer's reminder last fired today: the one-reminder-per-day rule compares against it.
                reminderDeliveredAt = { p, at -> AlertState.markMoment(ctx, reminderDayKey(p, at)) },
            )
            noteSuppressedReminders(ctx, settings, now, nowMs, delivered, due)
            if (due.isEmpty()) return emptyList()
            // The marks come first, one event at a time, so a crash or a repeated broadcast can never duplicate an
            // alert and a delivery that dies half way is retried instead of being lost.
            val toDeliver = due.filter { AlertState.canDeliver(ctx, it, nowMs) && AlertState.tryBegin(ctx, it, nowMs) }
            if (toDeliver.isEmpty()) return emptyList()
            // If several alerts are due at the same instant, only the last one plays audio; the others still notify.
            // A reminder joins them when it has a phrase of its own: playing it through the service is what gives it the
            // same flip and volume-key stop the adhan has, which a notification channel's sound can never have.
            val adhanIndex = toDeliver.indexOfLast { e ->
                if (e.isReminder) {
                    e.sound != AlertSound.SILENT &&
                        com.meeqat.prayer.data.SoundStore.resolve(ctx, soundRefFor(settings, e)) != null
                } else {
                    e.sound == AlertSound.ADHAN && adhanReady(ctx, settings, e)
                }
            }
            toDeliver.forEachIndexed { i, e ->
                // A reminder the system held back is still delivered, and the log says by how much.
                if (e.isReminder) {
                    val lateMs = nowMs - e.triggerAt.toEpochMilli()
                    if (lateMs > REMINDER_LATE_MS) DiagLog.add(ctx, "reminder_late", "delay=" + lateMs / 1000 + "s")
                }
                if (i == adhanIndex) startAdhan(ctx, settings, e)
                else {
                    val effective = if (e.sound == AlertSound.ADHAN) e.copy(sound = AlertSound.NOTIFICATION) else e
                    NotificationHelper.post(ctx, effective, PrayerCalculator.CAIRO, settings.use24Hour, settings.arabicDigits)
                }
                AlertState.setState(ctx, e, AlertState.S.COMPLETED, nowMs)
            }
            return toDeliver
        }

        /**
         * The alerts that fell due and were never delivered: written to the diagnostics once each, and told to him in
         * one quiet notification, because the log is not something a release build shows. Only today's alerts, only
         * those that fell due after this install first armed an alarm AND after the settings that build the plan last
         * changed, and only those inside [AlertPlanner.MISSED_WINDOW].
         *
         * Reported once per prayer, kind and day, not once per exact key: the key carries the minutes, so changing the
         * reminder lead or the iqama wait would mint a "new" alert for a prayer that was already reported and tell him
         * the same thing twice (his log, 13 December: the same Dhuhr notice at 14:26 and again at 16:45).
         */
        private fun reportMissed(
            ctx: Context, settings: com.meeqat.prayer.data.AppSettings, now: Instant, nowMs: Long, delivered: Set<String>
        ) {
            val armedSince = AlarmScheduler.armedSince(ctx)
            if (armedSince <= 0L) return
            val today = now.atZone(PrayerCalculator.CAIRO).toLocalDate()
            val already = AlertState.missedReported(ctx)
            // An alert is only "missed" if the app was expected to deliver it: the plan that was in force when it fell
            // due must already have contained it, so the later of the first armed alarm and the last plan change is the
            // earliest moment this notice may speak about.
            val expectedSince = maxOf(armedSince, AlarmScheduler.planSince(ctx))
            val missed = AlertPlanner.missed(
                settings, PrayerCalculator.CAIRO, now, MAX_LATE, delivered,
                adhanDurationMs = { ref -> com.meeqat.prayer.data.SoundStore.durationMs(ctx, ref) },
                runState = { p, at -> AdhanRun.state(ctx, p, at, nowMs) },
                reminderDeliveredAt = { p, at -> AlertState.markMoment(ctx, reminderDayKey(p, at)) },
            ).filter {
                it.triggerAt.toEpochMilli() >= expectedSince &&
                    it.prayerAt.atZone(PrayerCalculator.CAIRO).toLocalDate() == today &&
                    it.dayKey !in already &&
                    // Marks written by earlier builds hold the exact key; they still suppress what they named.
                    it.key !in already
            }
            if (missed.isEmpty()) return
            for (e in missed) DiagLog.add(ctx, "alert_missed", "ev=${e.key}")
            AlertState.markMissedReported(ctx, missed.map { it.dayKey })
            NotificationHelper.postMissed(ctx, missed)
        }

        /**
         * A reminder dropped by the one-reminder-a-day rule used to leave no trace at all: on 11 December the 47 and 44
         * minute reminders were refused and the log said nothing, so the drop could only be found by reading the code.
         * The drop is his own rule and not a fault, so the line only says which reminder was dropped and when that
         * prayer's reminder really fired. It costs nothing on a day where no reminder has fired yet.
         */
        private fun noteSuppressedReminders(
            ctx: Context, settings: com.meeqat.prayer.data.AppSettings, now: Instant, nowMs: Long, delivered: Set<String>,
            due: List<AlertEvent>
        ) {
            val today = "|R|" + now.atZone(PrayerCalculator.CAIRO).toLocalDate()
            if (delivered.none { it.startsWith("D|") && it.contains(today) }) return
            val withoutRule = AlertPlanner.due(
                settings, PrayerCalculator.CAIRO, now, MAX_LATE, delivered,
                adhanDurationMs = { ref -> com.meeqat.prayer.data.SoundStore.durationMs(ctx, ref) },
                runState = { p, at -> AdhanRun.state(ctx, p, at, nowMs) },
            ).filter { it.isReminder }.map { it.key }.toSet()
            val kept = due.map { it.key }.toSet()
            for (key in withoutRule - kept) {
                val parts = key.split("|")
                val p = runCatching { com.meeqat.prayer.domain.Prayer.valueOf(parts[0]) }.getOrNull() ?: continue
                val at = Instant.ofEpochSecond(parts[2].toLongOrNull() ?: continue)
                val fired = AlertState.markMoment(ctx, reminderDayKey(p, at))
                val firedText = if (fired == null) "unknown" else
                    Instant.ofEpochMilli(fired).atZone(PrayerCalculator.CAIRO).toLocalTime().toString()
                DiagLog.add(ctx, "reminder_suppressed", "ev=$key fired=$firedText")
            }
        }

        /** The day mark of [p]'s reminder for the day [prayerAt] falls on: "this prayer's reminder today". */
        fun reminderDayKey(p: Prayer, prayerAt: Instant): String =
            "D|${p.name}|R|${prayerAt.atZone(PrayerCalculator.CAIRO).toLocalDate()}"

        /** The sound reference an event plays: the prayer's iqama sound for an iqama, else its adhan sound. */
        fun soundRefFor(s: com.meeqat.prayer.data.AppSettings, e: AlertEvent): String? = when {
            // The iqama asks the settings which sound is really active for that prayer: the general iqama sound while
            // the general mode is on, else the prayer's own kept sound.
            e.isIqama -> s.iqamaSoundFor(e.prayer)
            // A reminder plays its own phrase, the one chosen for that prayer, not the adhan's recording.
            e.isReminder -> s.reminderSoundFor(e.prayer, e.prayerAt.atZone(com.meeqat.prayer.domain.PrayerCalculator.CAIRO))
            else -> s.audioUriFor(e.prayer)
        }

        /** Adhan needs the global adhan switch; iqama is independent of it. */
        fun adhanReady(ctx: Context, s: com.meeqat.prayer.data.AppSettings, e: AlertEvent) =
            (e.isIqama || s.adhanEnabled) && com.meeqat.prayer.data.SoundStore.resolve(ctx, soundRefFor(s, e)) != null

        private fun startAdhan(ctx: Context, s: com.meeqat.prayer.data.AppSettings, e: AlertEvent) {
            DiagLog.add(ctx, "service_start_requested", e.prayer.name)
            try {
                ContextCompat.startForegroundService(
                    ctx,
                    Intent(ctx, AdhanService::class.java)
                        .putExtra(EXTRA_PRAYER, e.prayer.name)
                        .putExtra(EXTRA_PRAYER_AT, e.prayerAt.toEpochMilli())
                        .putExtra(EXTRA_TRIGGER, e.triggerAt.toEpochMilli())
                        .putExtra(EXTRA_SOUND, e.sound.name)
                        .putExtra(EXTRA_IQAMA, e.isIqama)
                )
            } catch (t: Exception) {
                // Foreground start refused by the OS: fall back to a normal notification with the alert sound.
                NotificationHelper.post(ctx, e.copy(sound = AlertSound.NOTIFICATION), PrayerCalculator.CAIRO, s.use24Hour, s.arabicDigits)
            }
        }
    }
}
