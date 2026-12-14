package com.meeqat.prayer.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.meeqat.prayer.MainActivity
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.Formatting
import java.time.ZoneId

object NotificationHelper {
    const val CH_SOUND = "prayer_sound"
    const val CH_SILENT = "prayer_silent"
    const val CH_ADHAN = "adhan_playback"
    /** Its own channel, so the pre-adhan reminder can be controlled without touching the adhan channel. */
    const val CH_REMINDER = "prayer_reminders"
    /** The persistent status notification (next prayer + countdown): silent, low importance, no badge. */
    const val CH_STATUS = "prayer_status"
    const val ACTION_STOP_ADHAN = "com.meeqat.prayer.STOP_ADHAN"
    /** One fixed id for the missed-alert notice, so it replaces itself and never stacks. */
    const val ID_MISSED = 7003

    /**
     * A reminder channel carries its sound inside its own id, because a channel's sound is frozen the moment it is
     * created. Bumping this revision is what stops an already-installed app from keeping the old recording: every
     * revision builds brand-new channels, and the ones from older revisions are removed on the next start.
     */
    const val REMINDER_CHANNEL_PREFIX = "reminder_v2_"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_SOUND, "تنبيهات الصلاة", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "إشعارات أوقات الصلاة والتذكير المسبق بصوت التنبيه"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_REMINDER, "تذكيرات الصلاة", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "التذكير المسبق قبل وقت الصلاة"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SILENT, "تنبيهات صامتة", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "إشعارات أوقات الصلاة بدون صوت"
                setSound(null, null)
                enableVibration(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, "الصلاة القادمة", NotificationManager.IMPORTANCE_LOW).apply {
                description = "إشعار ثابت يعرض الصلاة القادمة ووقتها والعدّ التنازلي"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ADHAN, "تشغيل الأذان", NotificationManager.IMPORTANCE_LOW).apply {
                description = "يظهر أثناء تشغيل ملف الأذان فقط"
                setSound(null, null)
            }
        )
        // Reminder channels of an older revision of the sound library: left in place they keep the file they froze.
        runCatching {
            nm.notificationChannels
                .filter { it.id.startsWith("reminder_") && !it.id.startsWith(REMINDER_CHANNEL_PREFIX) }
                .forEach { nm.deleteNotificationChannel(it.id) }
        }
    }

    /**
     * One channel per reminder sound. A channel's sound cannot be changed after it is created, so the choice is carried
     * by the channel itself: the app picks the channel that matches the sound he chose, and the sound really plays.
     */
    fun reminderChannel(ctx: Context, soundId: String?): String {
        val id = com.meeqat.prayer.data.ReminderLibrary.byId(soundId)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        // Bypassing Do Not Disturb is a channel property frozen at creation, so it is part of the channel identity:
        // the moment the access is granted the next post moves to a new channel that really sounds through DND.
        val bypass = dndAccess(ctx)
        val ch = REMINDER_CHANNEL_PREFIX + id.id + "_" + com.meeqat.prayer.data.ReminderLibrary.bundleVersion(ctx, id.id) +
            (if (bypass) "_dnd" else "")
        if (nm.getNotificationChannel(ch) == null) {
            val c = NotificationChannel(ch, "تذكيرات الصلاة: " + id.title, NotificationManager.IMPORTANCE_HIGH)
            val raw = com.meeqat.prayer.data.ReminderLibrary.rawId(ctx, id.id)
            if (raw != 0) c.setSound(
                android.net.Uri.parse("android.resource://" + ctx.packageName + "/" + raw), null
            )
            if (bypass) runCatching { c.setBypassDnd(true) }
            nm.createNotificationChannel(c)
        }
        return ch
    }

    /** True when the user allowed ميقات in the system's Do Not Disturb access list (needs ACCESS_NOTIFICATION_POLICY). */
    fun dndAccess(ctx: Context): Boolean =
        runCatching { ctx.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted }
            .getOrDefault(false)

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notificationId(e: AlertEvent): Int = e.prayer.ordinal * 10 + if (e.isIqama) 2 else if (e.isReminder) 1 else 0

    fun title(e: AlertEvent): String =
        if (e.isIqama) "قد قامت صلاة ${e.prayer.displayName(e.prayerAt.atZone(com.meeqat.prayer.domain.PrayerCalculator.CAIRO))}"
        else if (e.isReminder) "اقترب وقت ${e.prayer.displayName(e.prayerAt.atZone(com.meeqat.prayer.domain.PrayerCalculator.CAIRO))}" else "حان الآن وقت ${e.prayer.displayName(e.prayerAt.atZone(com.meeqat.prayer.domain.PrayerCalculator.CAIRO))}"

    fun body(e: AlertEvent, zone: ZoneId, use24: Boolean, arabicDigits: Boolean, manualTest: Boolean = false): String {
        val t = Formatting.time(e.prayerAt.atZone(zone), use24, arabicDigits)
        val text = if (e.isIqama) "بعد الأذان بـ ${Formatting.digits(e.reminderMinutes.toString(), arabicDigits)} دقيقة (أذان $t)"
        else if (e.isReminder)
            "باقي ${Formatting.digits(e.reminderMinutes.toString(), arabicDigits)} دقيقة على ${e.prayer.displayName(e.prayerAt.atZone(zone))} ($t)"
        else "${e.prayer.displayName(e.prayerAt.atZone(zone))} - $t"
        // A notification fired by the «إرسال إشعار تجريبي الآن» button is marked as such, so it can never be mistaken
        // for a real prayer alert. The shipped build carries the same marker.
        return if (manualTest) "$text (تجربة يدوية، ليست صلاة حقيقية)" else text
    }

    /**
     * One quiet notification for the alerts that never arrived: the prayers by name, or all of them in one line when
     * several were lost at once. It goes on the silent channel, carries no sound, and always uses [ID_MISSED], so a
     * second report replaces the first instead of stacking.
     */
    fun postMissed(ctx: Context, missed: List<AlertEvent>): Boolean {
        if (missed.isEmpty()) return false
        ensureChannels(ctx)
        if (!canPost(ctx)) { DiagLog.add(ctx, "notification_blocked", "missed: permission not granted"); return false }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) {
            DiagLog.add(ctx, "notification_blocked", "missed: notifications disabled for the app"); return false
        }
        val names = missed.map { it.prayer.displayName(it.prayerAt.atZone(com.meeqat.prayer.domain.PrayerCalculator.CAIRO)) }.distinct()
        val body = "لم يصل تنبيه " + names.joinToString(" و") + " في وقته. تأكد من إعدادات البطارية والمنبهات."
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, CH_SILENT)
            .setSmallIcon(R.drawable.ic_stat_crescent)
            .setContentTitle("فاتك تنبيه")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return try {
            nm.notify(ID_MISSED, n)
            DiagLog.add(ctx, "missed_notified", "count=" + missed.size + " prayers=" + names.joinToString(","))
            true
        } catch (t: Throwable) {
            DiagLog.add(ctx, "missed_notify_failed", t.toString())
            false
        }
    }

    fun build(
        ctx: Context, e: AlertEvent, zone: ZoneId, use24: Boolean, arabicDigits: Boolean,
        adhanPlaying: Boolean, manualTest: Boolean = false
    ): Notification {
        ensureChannels(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val channel = when {
            adhanPlaying -> CH_ADHAN
            e.isReminder && e.sound != AlertSound.SILENT -> reminderChannel(ctx, e.reminderSoundId)
            e.sound == AlertSound.SILENT -> CH_SILENT
            else -> CH_SOUND
        }
        val b = NotificationCompat.Builder(ctx, channel)
            // The same crescent the status notification carries: one mark for the app, whether it is the prayer
            // countdown or the adhan itself. The old dome mark it replaced has been deleted from the project, so no
            // reference to it is left anywhere.
            .setSmallIcon(R.drawable.ic_stat_crescent)
            .setContentTitle(title(e))
            .setContentText(body(e, zone, use24, arabicDigits, manualTest))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (adhanPlaying) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(!adhanPlaying)
            // Only the ongoing adhan notification is allowed to update quietly. A prayer alert or a reminder must be a
            // fresh notification every time, or a stale one under the same id would swallow its sound and heads-up.
            .setOnlyAlertOnce(adhanPlaying)
        if (e.sound == AlertSound.SILENT) b.setSilent(true)
        if (adhanPlaying) {
            val stop = PendingIntent.getService(
                ctx, 1, Intent(ctx, AdhanService::class.java).setAction(ACTION_STOP_ADHAN),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            b.addAction(0, if (e.isIqama) "إيقاف الإقامة" else "أوقف الأذان", stop).setOngoing(true)
            // Dismissing the notification (allowed for a foreground service since Android 13) must stop the sound
            // too, so the audio focus is let go at once and whatever the user was listening to comes back.
            b.setDeleteIntent(stop)
        }
        return b.build()
    }

    /**
     * Posts a normal notification and reports what REALLY happened (not just the attempt). Returns true when the
     * system accepted the post: the pre-checks (permission, app notifications enabled, channel not muted) passed and
     * notify() did not throw. Visibility in the shade is verified ~500 ms later as DIAGNOSTICS ONLY
     * ("notification_confirmed_visible" / "notification_not_visible_after_delay"); it never changes this return value
     * nor any delivery state, because an immediate visibility check races the system's own enqueue.
     */
    fun post(ctx: Context, e: AlertEvent, zone: ZoneId, use24: Boolean, arabicDigits: Boolean, eventId: String = "", manualTest: Boolean = false): Boolean {
        // A post can arrive before anything ever scheduled an alarm (a direct delivery, a test, a service restart), so
        // the channels are made here too: notifying on a missing channel throws on Android 8 and later.
        ensureChannels(ctx)
        val ev = if (eventId.isEmpty()) "" else " ev=$eventId"
        if (!canPost(ctx)) { DiagLog.add(ctx, "notification_blocked", "permission not granted$ev"); return false }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) { DiagLog.add(ctx, "notification_blocked", "notifications disabled for the app$ev"); return false }
        val channelId = when {
            e.isReminder && e.sound != AlertSound.SILENT -> reminderChannel(ctx, e.reminderSoundId)
            e.sound == AlertSound.SILENT -> CH_SILENT
            else -> CH_SOUND
        }
        val imp = if (Build.VERSION.SDK_INT >= 26) nm.getNotificationChannel(channelId)?.importance else null
        if (imp == NotificationManager.IMPORTANCE_NONE) { DiagLog.add(ctx, "notification_blocked", "channel muted/closed$ev"); return false }
        return try {
            Fault.at("notify")
            val n = build(ctx, e, zone, use24, arabicDigits, adhanPlaying = false, manualTest = manualTest)
            // Cancel whatever still carries this id before posting: replacing an existing notification would keep it
            // quiet, which is exactly how yesterday's reminder left in the shade silenced today's.
            nm.cancel(notificationId(e))
            nm.notify(notificationId(e), n)
            // Publish success = the system accepted the post: the pre-checks passed and notify() did not throw.
            // Checking activeNotifications IMMEDIATELY races the system's own enqueue (observed on an emulator: the
            // notification was audible yet the check missed it), so visibility is confirmed a moment later and is
            // DIAGNOSTICS ONLY: it never changes the return value nor any delivery state after publish success.
            if (imp != null && imp < NotificationManager.IMPORTANCE_DEFAULT && e.sound != AlertSound.SILENT)
                DiagLog.add(ctx, "notification_published", e.prayer.name + ev + " (low importance: may be silent; not proof the user saw or heard it)")
            else
                DiagLog.add(ctx, "notification_published", e.prayer.name + ev + " (accepted by the system; not proof the user saw or heard it)")
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                val visible = runCatching { nm.activeNotifications.any { it.id == notificationId(e) } }.getOrDefault(false)
                DiagLog.add(ctx, if (visible) "notification_confirmed_visible" else "notification_not_visible_after_delay", e.prayer.name + ev)
            }, 500L)
            true
        } catch (t: Throwable) { DiagLog.add(ctx, "notification_failed", t.javaClass.simpleName + ev); false }
    }
}
