package com.meeqat.prayer.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import com.meeqat.prayer.R
import java.time.Duration
import kotlin.math.roundToInt
import java.util.concurrent.ConcurrentHashMap

/**
 * The countdown's seconds, written by the app in Latin digits.
 *
 * A [android.widget.Chronometer] ticks for free inside the launcher, but it formats its own text with the launcher's
 * locale, so on an Arabic phone it draws «٧:٣٤:٠٠» next to times the app wrote as «6:17». The digits he asked for
 * therefore have to be produced by the app: one [android.widget.TextView], rewritten once a second through a partial
 * update that touches nothing else in the card.
 *
 * Cost: one wake-up per second while the app process is alive. A tick is one string format and one binder call; it
 * holds no wakelock and takes no doze exemption, so while the phone sleeps the ticks simply stop and nothing is held.
 * Every full repaint writes the same text, and the one-minute repaint alarm wakes the app again, so a stopped ticker
 * costs at most a minute of a stale second, never a wrong countdown.
 */
object WidgetClock {

    private val handler = Handler(Looper.getMainLooper())

    /** widget id -> the interval it counts through, and whether the card carries the track. */
    private data class Interval(val start: Long, val end: Long, val horizontal: Boolean)
    private val targets = ConcurrentHashMap<Int, Interval>()

    private var app: Context? = null

    private val tick = object : Runnable {
        override fun run() {
            push()
            handler.postDelayed(this, 1_000L)
        }
    }

    /** Remembers what a widget counts to and makes sure the seconds are being written for it. */
    fun follow(ctx: Context, widgetId: Int, horizontal: Boolean, startEpochMillis: Long, endEpochMillis: Long) {
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        app = ctx.applicationContext
        targets[widgetId] = Interval(startEpochMillis, endEpochMillis, horizontal)
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 1_000L)
    }

    fun forget(widgetId: Int) {
        targets.remove(widgetId)
    }

    /** Called when the last widget is removed: nothing left to count for. */
    fun stopAll() {
        targets.clear()
        handler.removeCallbacks(tick)
    }

    /** Writes the countdown of every followed widget. Public so a test can drive one tick without waiting a second. */
    fun push() {
        val ctx = app ?: return
        if (targets.isEmpty()) { handler.removeCallbacks(tick); return }
        val mgr = AppWidgetManager.getInstance(ctx) ?: return
        val now = System.currentTimeMillis()
        val ids = ArrayList<Int>(targets.size)
        val views = ArrayList<RemoteViews>(targets.size)
        targets.forEach { (id, interval) ->
            // The widget's own layout says which card this is, so one ticker serves both shapes.
            val layout = runCatching { mgr.getAppWidgetInfo(id)?.initialLayout }.getOrNull() ?: return@forEach
            val rv = RemoteViews(ctx.packageName, layout)
            rv.setTextViewText(R.id.wChrono, WidgetDataFactory.clock(Duration.ofMillis((interval.end - now).coerceAtLeast(0L))))
            // The track moves with the seconds, not only when the card is rebuilt.
            if (interval.horizontal) {
                val span = interval.end - interval.start
                val fraction = if (span <= 0L) 0f else ((now - interval.start).toDouble() / span).coerceIn(0.0, 1.0).toFloat()
                rv.setInt(R.id.wFill, "setImageLevel", (fraction * 10_000f).toInt().coerceIn(0, 10_000))
                rv.setInt(R.id.wDot, "setImageLevel", (fraction * 60f).roundToInt().coerceIn(0, 60))
            }
            ids.add(id)
            views.add(rv)
        }
        // One call per widget: no overload takes several ids together with several RemoteViews, and each card needs
        // its own countdown text.
        for (i in ids.indices) {
            runCatching { mgr.partiallyUpdateAppWidget(ids[i], views[i]) }
        }
    }
}
