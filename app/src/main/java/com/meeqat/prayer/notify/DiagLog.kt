package com.meeqat.prayer.notify

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * A small in-memory ring of diagnostic lines, persisted to a private preference file so it survives a
 * restart. Nothing in this build shows them: there is no log screen and no way to reach one. It records what the app tried to do, never
 * what the user saw: a line saying a notification was published is not proof that the user heard it.
 */
object DiagLog {

    private const val PREFS = "meeqat_diag"
    private const val KEY_LINES = "lines"
    private const val KEY_LAST = "last_ms"
    private const val MAX_LINES = 400
    private const val SAVE_DELAY_MS = 400L

    private val LOCK = Any()
    private val TIME = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Africa/Cairo")
    }
    private val HANDLER = Handler(Looper.getMainLooper())
    private val LINES = ArrayList<String>(MAX_LINES + 1)

    private var loaded = false
    private var lastMs = 0L
    private var saveScheduled = false

    /** Appends one line. [detail] is optional and is separated from the stage by two spaces and a bar. */
    fun add(ctx: Context, stage: String, detail: String = "") {
        try {
            synchronized(LOCK) {
                ensureLoaded(ctx)
                val now = System.currentTimeMillis()
                lastMs = now
                val time = TIME.format(Date(now))
                val tail = if (detail.isEmpty()) "" else "  |  $detail"
                // One line is: the time, two spaces, the stage, then "  |  " and the detail. No millisecond delta
                // column: the shipped app's own log does not show one, and he asked for this log to read like it.
                LINES.add(time + "  " + stage + tail)
                while (LINES.size > MAX_LINES) LINES.removeAt(0)
                scheduleSave(ctx)
            }
        } catch (_: Throwable) {
            // Diagnostics must never take the app down.
        }
    }

    /** Drops every recorded line, in memory and on disk. Used by tests and by the diagnostics screen's clear button. */
    fun clear(ctx: Context) {
        synchronized(LOCK) {
            LINES.clear()
            lastMs = 0L
            loaded = true
            try {
                ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().clear().apply()
            } catch (_: Throwable) {
                // Diagnostics must never take the app down.
            }
        }
    }

    /** Every recorded line, oldest first. */
    fun lines(ctx: Context): List<String> = synchronized(LOCK) {
        ensureLoaded(ctx)
        LINES.toList()
    }

    /** One line describing the conditions that decide whether a notification can actually reach the user. */
    fun environment(ctx: Context): String {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val sdk = Build.VERSION.SDK_INT
        val importance = nm?.getNotificationChannel(NotificationHelper.CH_SOUND)?.importance?.toString() ?: "none"
        val canPost = NotificationHelper.canPost(ctx)
        val enabled = nm?.areNotificationsEnabled() ?: false
        val exact = AlarmScheduler(ctx).canScheduleExact()
        val pm = ctx.getSystemService(PowerManager::class.java)
        val ignoreBattery = pm?.isIgnoringBatteryOptimizations(ctx.packageName) ?: false
        return "sdk=$sdk brand=${Build.MANUFACTURER} notif=$canPost enabled=$enabled " +
            "soundChannelImportance=$importance exact=$exact ignoreBattery=$ignoreBattery"
    }

    /** One line describing a resolved place, for the location diagnostics. */
    fun place(place: String, lat: Double, lon: Double, bearing: Double, sensor: Boolean): String =
        "place=$place lat=" + String.format(Locale.US, "%.2f", lat) +
            " lon=" + String.format(Locale.US, "%.2f", lon) +
            " bearing=" + String.format(Locale.US, "%.1f", bearing) +
            " sensor=$sensor"

    /** The whole log as one text block, environment first. */
    fun dump(ctx: Context): String =
        "ميقات - سجل التشخيص\n" + environment(ctx) + "\n" + lines(ctx).joinToString("\n")

    private fun ensureLoaded(ctx: Context) {
        if (loaded) return
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, 0)
        LINES.clear()
        val saved = sp.getString(KEY_LINES, "") ?: ""
        LINES.addAll(saved.split('\n').filter { it.isNotEmpty() }.takeLast(MAX_LINES))
        lastMs = sp.getLong(KEY_LAST, 0L)
        loaded = true
    }

    private fun scheduleSave(ctx: Context) {
        if (saveScheduled) return
        saveScheduled = true
        val app = ctx.applicationContext
        HANDLER.postDelayed({ save(app) }, SAVE_DELAY_MS)
    }

    private fun save(ctx: Context) {
        synchronized(LOCK) {
            try {
                val sp = ctx.applicationContext.getSharedPreferences(PREFS, 0)
                sp.edit().putString(KEY_LINES, LINES.joinToString("\n")).putLong(KEY_LAST, lastMs).apply()
            } catch (_: Throwable) {
                // Ignore: a failed save must not break the caller.
            }
            saveScheduled = false
        }
    }
}
