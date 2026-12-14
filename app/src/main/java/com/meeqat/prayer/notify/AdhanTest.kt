package com.meeqat.prayer.notify

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import java.time.Instant

/**
 * The manual test adhan, ported from the shipped app.
 *
 * It starts the REAL adhan service with a fake event, not a preview player: the flip stop, the volume-key stop, the
 * volume raise and restore, the audio focus and every diagnostic line then behave exactly as they do at a real prayer.
 * A preview player only tests the sound file, which is not what the test button is for.
 *
 * The service marks the run as a test, so the playing notification says it is one and the adhan switch cannot make it
 * fall back to a plain notification.
 */
object AdhanTest {

    /** Carried on the service intent so the run knows it is a test. */
    const val EXTRA_TEST = "meeqat_test_adhan"

    /** The fake event: the Fajr adhan, right now, nothing scheduled, not an iqama. */
    fun event(now: Instant = Instant.now()): AlertEvent =
        AlertEvent(Prayer.FAJR, false, 0, now, now, AlertSound.ADHAN, false)

    fun startIntent(ctx: Context, now: Instant = Instant.now()): Intent {
        val e = event(now)
        return Intent(ctx, AdhanService::class.java)
            .putExtra(EXTRA_TEST, true)
            .putExtra(AlertReceiver.EXTRA_PRAYER, e.prayer.name)
            .putExtra(AlertReceiver.EXTRA_REMINDER, e.isReminder)
            .putExtra(AlertReceiver.EXTRA_REMINDER_MIN, e.reminderMinutes)
            .putExtra(AlertReceiver.EXTRA_TRIGGER, e.triggerAt.toEpochMilli())
            .putExtra(AlertReceiver.EXTRA_PRAYER_AT, e.prayerAt.toEpochMilli())
            .putExtra(AlertReceiver.EXTRA_SOUND, e.sound.name)
            .putExtra(AlertReceiver.EXTRA_IQAMA, e.isIqama)
    }

    /** The same stop the playing notification's own button sends, so both stop the same thing. */
    fun stopIntent(ctx: Context): Intent =
        Intent(ctx, AdhanService::class.java).setAction(NotificationHelper.ACTION_STOP_ADHAN)

    /** Starts the test adhan. Returns false when the service refuses to start. */
    fun start(ctx: Context, now: Instant = Instant.now()): Boolean {
        DiagLog.add(
            ctx, "test_adhan_started",
            "prayer=" + Prayer.FAJR.name + " (تجربة يدوية، ليست صلاة حقيقية)"
        )
        return try {
            ContextCompat.startForegroundService(ctx, startIntent(ctx, now))
            true
        } catch (t: Throwable) {
            DiagLog.add(ctx, "test_adhan_refused", t.javaClass.simpleName)
            false
        }
    }

    /**
     * The next alertable prayer of the current plan, so a test plays the sound that prayer would really play. Falls
     * back to Fajr when nothing is coming (for example the Fajr mode excludes every remaining prayer today).
     */
    fun nextAlertablePrayer(settings: AppSettings, now: Instant = Instant.now()): Prayer {
        val zone = PrayerCalculator.CAIRO
        val date = now.atZone(zone).toLocalDate()
        val loc = settings.activeLocation
        val times = PrayerCalculator.calculate(loc.latitude, loc.longitude, date, zone, settings.asr)
        return Prayer.alertables
            .filter { settings.fajrMode.includes(it) && times[it].toInstant().isAfter(now) }
            .minByOrNull { times[it].toInstant() } ?: Prayer.FAJR
    }

    /** The fake iqama event: the next alertable prayer, right now, nothing scheduled, marked as an iqama. */
    fun iqamaEvent(settings: AppSettings, now: Instant = Instant.now()): AlertEvent =
        AlertEvent(nextAlertablePrayer(settings, now), false, 0, now, now, AlertSound.ADHAN, isIqama = true)

    /**
     * Starts the REAL iqama path with a fake event, so the level raise and restore, the notification, the sound of
     * that prayer and the diagnostic lines are exactly a real iqama's. No run record is written.
     */
    fun startIqama(ctx: Context, settings: AppSettings, now: Instant = Instant.now()): Boolean {
        val e = iqamaEvent(settings, now)
        DiagLog.add(ctx, "test_iqama_started", "prayer=" + e.prayer.name + " (تجربة يدوية، ليست إقامة حقيقية)")
        val intent = Intent(ctx, AdhanService::class.java)
            .putExtra(EXTRA_TEST, true)
            .putExtra(AlertReceiver.EXTRA_PRAYER, e.prayer.name)
            .putExtra(AlertReceiver.EXTRA_REMINDER, e.isReminder)
            .putExtra(AlertReceiver.EXTRA_REMINDER_MIN, e.reminderMinutes)
            .putExtra(AlertReceiver.EXTRA_TRIGGER, e.triggerAt.toEpochMilli())
            .putExtra(AlertReceiver.EXTRA_PRAYER_AT, e.prayerAt.toEpochMilli())
            .putExtra(AlertReceiver.EXTRA_SOUND, e.sound.name)
            .putExtra(AlertReceiver.EXTRA_IQAMA, e.isIqama)
        return try {
            ContextCompat.startForegroundService(ctx, intent)
            true
        } catch (t: Throwable) {
            DiagLog.add(ctx, "test_iqama_refused", t.javaClass.simpleName)
            false
        }
    }

    /**
     * Posts the real pre-adhan reminder now, through the same post a real reminder uses: the coming prayer, its own
     * minutes (15 when the plan has none, so the text carries a number) and the sound that reminder would really make.
     * Nothing is marked delivered and no alarm is touched.
     */
    fun postTestReminder(ctx: Context, settings: AppSettings, now: Instant = Instant.now()): Boolean {
        val p = nextAlertablePrayer(settings, now)
        val minutes = settings.reminderMinutesFor(p).let { if (it == 0) 15 else it }
        val sound = if (!settings.reminderSoundEnabled) AlertSound.SILENT else AlertSound.NOTIFICATION
        val e = AlertEvent(
            p, true, minutes, now, now.plusSeconds(minutes * 60L), sound,
            reminderSoundId = if (sound == AlertSound.SILENT) null else settings.reminderSoundFor(p)
        )
        DiagLog.add(ctx, "test_reminder_started", "prayer=" + p.name + " minutes=" + minutes + " sound=" + sound.name)
        return NotificationHelper.post(
            ctx, e, PrayerCalculator.CAIRO, settings.use24Hour, settings.arabicDigits, manualTest = true
        )
    }

    /** Stops the test adhan through the service's own stop path, and any preview player with it. */
    fun stop(ctx: Context) {
        DiagLog.add(ctx, "test_adhan_stopped", "من زر التجربة")
        stopPreview()
        runCatching { ctx.startService(stopIntent(ctx)) }
    }

    /**
     * A preview player is not the service's business, but the user must never have a sound he cannot silence: the
     * service's stop action stops one too, so the notification's stop button works whatever is playing.
     */
    fun stopPreview() {
        runCatching { com.meeqat.prayer.ui.AdhanPreview.stop() }
    }
}
