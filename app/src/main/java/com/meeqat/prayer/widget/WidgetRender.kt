package com.meeqat.prayer.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import kotlin.math.roundToInt
import com.meeqat.prayer.MainActivity
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.NextTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import com.meeqat.prayer.notify.DiagLog
import java.time.ZonedDateTime

/**
 * Builds the two home-screen widgets from [WidgetData] and repaints them.
 *
 * The horizontal card is the one he sketched: countdown top left, sun or moon top right, the seven times across the
 * middle, the Hijri date bottom right and the location bottom left. The vertical card is the tall version: Hijri,
 * weekday and Gregorian across the top, the countdown under them, then the seven times as rows.
 *
 * Both share one language: Cairo, Latin numerals, a gold four-pointed star under the last adhan that was called, gold
 * on the coming one, and a countdown whose seconds are written by [WidgetClock] so they stay Latin. The colours come
 * from [WidgetPalette], so each card follows the widget's own theme setting rather than the phone's.
 */
object WidgetRender {



    /**
     * Every failure in this file is logged under this tag. Nothing here may fail silently: a widget that cannot be
     * built shows as an empty rectangle on the home screen with no trace anywhere, which is exactly the fault that
     * took a screenshot to find.
     */
    const val TAG = "MeeqatWidget"

    /**
     * How long the card waits for the stored settings before it settles for the fallback. A cold start can be slow, and
     * a launcher update broadcast is cut off after about ten seconds: waiting longer than this buys nothing and risks
     * the card never arriving at all.
     */
    internal const val SETTINGS_TIMEOUT_MS = 3_000L

    enum class Kind { H, V }

    private val providers = listOf(
        HorizontalWidget::class.java to Kind.H,
        VerticalWidget::class.java to Kind.V
    )

    private val NAME_IDS = intArrayOf(R.id.wN0, R.id.wN1, R.id.wN2, R.id.wN3, R.id.wN4, R.id.wN5, R.id.wN6)
    private val TIME_IDS = intArrayOf(R.id.wT0, R.id.wT1, R.id.wT2, R.id.wT3, R.id.wT4, R.id.wT5, R.id.wT6)
    /** The horizontal card has no room for «ص» beside the digits at 250dp, so it sits under them. */
    private val MERIDIEM_IDS = intArrayOf(R.id.wP0, R.id.wP1, R.id.wP2, R.id.wP3, R.id.wP4, R.id.wP5, R.id.wP6)
    private val ICON_IDS = intArrayOf(R.id.wI0, R.id.wI1, R.id.wI2, R.id.wI3, R.id.wI4, R.id.wI5, R.id.wI6)
    private val STAR_IDS = intArrayOf(R.id.wS0, R.id.wS1, R.id.wS2, R.id.wS3, R.id.wS4, R.id.wS5, R.id.wS6)

    /**
     * A name the small card can hold. «الفجر الصادق» needs 51dp at 9.6sp and a column of a 250dp card gives 33dp,
     * so the narrow card shows «الصادق» instead of shrinking the name below a readable size. The wide card keeps
     * the full name.
     */
    private val NARROW_NAMES = mapOf("الفجر الصادق" to "الصادق")
    /** Under this width the seven columns are too narrow for a two-word name on one line. */
    private const val NARROW_WIDTH_DP = 300

    /**
     * The last card built for each widget id. The launcher inflates a card in its own process, where nothing in this app
     * can see it, so a test reads the exact RemoteViews a repaint produced from here instead of guessing at the pixels
     * the launcher happened to keep. Nothing in the app reads it back.
     */
    internal val lastCard = java.util.concurrent.ConcurrentHashMap<Int, RemoteViews>()

    /** True while at least one ميقات widget sits on a home screen. */
    fun anyWidgetPresent(ctx: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(ctx) ?: return false
        return providers.any { (cls, _) -> mgr.getAppWidgetIds(ComponentName(ctx, cls)).isNotEmpty() }
    }

    /**
     * Repaint every placed widget from the current settings, then arm the alarm for the next moment the card changes by
     * itself. Safe to call from any thread, and the one entry point every automatic repaint goes through: the boundary
     * alarm, the minute that keeps the seconds moving, a settings write, a process start, a reboot and a new day.
     */
    fun refreshAll(ctx: Context) {
        val app = ctx.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val now = WidgetScheduler.clock()
            val settings = runCatching {
                withTimeout(SETTINGS_TIMEOUT_MS) { SettingsRepository(app).settings.first() }
            }.onFailure {
                Log.e(TAG, "settings could not be read", it)
                DiagLog.add(app, "widget:settings(refresh)", it.javaClass.simpleName + ": " + it.message)
            }.getOrNull()
            val data = settings?.let {
                runCatching { WidgetDataFactory.compute(it, now) }
                    .onFailure { e ->
                        Log.e(TAG, "times could not be computed", e)
                        DiagLog.add(app, "widget:compute(refresh)", e.javaClass.simpleName + ": " + e.message)
                    }.getOrNull()
            }
            val mgr = AppWidgetManager.getInstance(app) ?: return@launch
            providers.forEach { (cls, kind) ->
                val ids = mgr.getAppWidgetIds(ComponentName(app, cls))
                ids.forEach { id ->
                    val rv = if (settings != null && data != null) {
                        runCatching { render(app, kind, settings, data, id) }
                            .onFailure { Log.e(TAG, "render failed for widget $id", it) }.getOrNull()
                    } else null
                    runCatching { mgr.updateAppWidget(id, rv ?: bare(app, kind, id)) }
                        .onFailure { Log.e(TAG, "updateAppWidget failed for widget $id", it) }
                }
            }
            // The next change is armed from the same moment the cards were drawn for, and after the cards are up: an
            // alarm with no card to redraw is the state this whole file exists to prevent.
            if (settings != null) WidgetScheduler.arm(app, settings, now) else WidgetScheduler.syncAsync(app)
        }
    }

    fun render(ctx: Context, kind: Kind, settings: AppSettings, data: WidgetData, widgetId: Int): RemoteViews {
        val layout = if (kind == Kind.H) R.layout.widget_h else R.layout.widget_v
        val rv = RemoteViews(ctx.packageName, layout)
        // The card's colours are handed over here rather than left in the layout: a colour in the XML follows the
        // phone's night mode, and the card follows the widget's own theme setting instead.
        val p = WidgetPalette.of(ctx, settings.widgetTheme)
        // The card's shape is an ImageView behind the content, not the root's background: setImageViewResource is a
        // plain RemoteViews call, while a background had to go through a reflected method name that the launcher has
        // to resolve in its own process.
        rv.setImageViewResource(R.id.wBg, p.card)

        rv.setTextViewText(R.id.wTargetLabel, "باقي على " + data.targetName)
        rv.setTextColor(R.id.wTargetLabel, p.soft)
        rv.setTextViewText(R.id.wHijri, data.hijri)
        rv.setTextColor(R.id.wHijri, p.gold)

        if (kind == Kind.H) {
            rv.setTextViewText(R.id.wLocation, data.locationName)
            rv.setTextColor(R.id.wLocation, p.soft)
            // The big icon is the icon of the prayer being counted to, in gold because gold means "the coming prayer".
            rv.setImageViewResource(R.id.wSymbol, iconAt(p.iconsGold, data.targetIndex))
        } else {
            rv.setTextViewText(R.id.wWeekday, data.weekday)
            rv.setTextColor(R.id.wWeekday, p.on)
            rv.setTextViewText(R.id.wGreg, data.gregorian)
            rv.setTextColor(R.id.wGreg, p.soft)
            rv.setInt(R.id.wDivider, "setBackgroundColor", p.divider)
        }

        // The seconds are written by the app, not by a Chronometer: a Chronometer formats with the launcher's locale,
        // so on an Arabic phone it would draw ٧:٣٤:٠٠ beside times written as 6:17. WidgetClock rewrites this one text
        // every second and every full repaint writes it too, so the card is never blank.
        rv.setTextViewText(R.id.wChrono, data.targetCountdown)
        rv.setTextColor(R.id.wChrono, p.on)
        // The track between the countdown and the prayer row: the gold part is the elapsed fraction of the interval,
        // and the dot rides at its head. The dot is a level-list frame per sixtieth, and the gold fill is a clip whose
        // level says how much shows, because a widget cannot move or resize a view before API 31 and setImageLevel is
        // a plain RemoteViews call on every API level. Both drawables come from the palette: the card follows the
        // widget's own theme setting, and a drawable resolved from resources would follow the phone's night mode
        // instead. The vertical card has none of these views.
        if (kind == Kind.H) {
            val fraction = data.fractionAt(System.currentTimeMillis())
            rv.setImageViewResource(R.id.wTrack, p.track)
            rv.setImageViewResource(R.id.wFill, p.fill)
            rv.setImageViewResource(R.id.wDot, p.dot)
            rv.setInt(R.id.wFill, "setImageLevel", (fraction * 10_000f).toInt().coerceIn(0, 10_000))
            rv.setInt(R.id.wDot, "setImageLevel", (fraction * 60f).roundToInt().coerceIn(0, 60))
        }

        val narrow = kind == Kind.H && isNarrow(ctx, widgetId)
        data.seven.take(7).forEachIndexed { i, row ->
            rv.setTextViewText(NAME_IDS[i], if (narrow) NARROW_NAMES[row.name] ?: row.name else row.name)
            rv.setTextColor(NAME_IDS[i], if (row.isNext) p.gold else p.soft)
            // «11:46 ص»: the meridiem goes on its own line in the horizontal card, because seven columns leave about
            // 86px at 250dp and «11:46 ص» needs 124px at this size. In 24-hour mode there is no meridiem at all.
            // The vertical card has no such view and the whole time stays on one line there.
            if (kind == Kind.H) {
                val t = row.time.trim()
                val mer = if (t.endsWith("ص") || t.endsWith("م")) t.takeLast(1) else ""
                rv.setTextViewText(TIME_IDS[i], if (mer.isEmpty()) t else t.dropLast(1).trim())
                rv.setTextViewText(MERIDIEM_IDS[i], mer)
                rv.setTextColor(MERIDIEM_IDS[i], if (row.isNext) p.gold else p.soft)
                rv.setViewVisibility(MERIDIEM_IDS[i], if (mer.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE)
            } else {
                rv.setTextViewText(TIME_IDS[i], row.time)
            }
            rv.setTextColor(TIME_IDS[i], if (row.isNext) p.gold else p.on)
            rv.setImageViewResource(ICON_IDS[i], if (row.isNext) iconAt(p.iconsGold, i) else iconAt(p.icons, i))
            rv.setImageViewResource(STAR_IDS[i], p.star)
            rv.setViewVisibility(STAR_IDS[i], if (row.isCurrent) android.view.View.VISIBLE else android.view.View.INVISIBLE)
        }

        rv.setOnClickPendingIntent(R.id.wRoot, openApp(ctx))
        // The seconds follow this widget from now on; the target is an absolute instant, so a late tick still lands right.
        WidgetClock.follow(ctx, widgetId, kind == Kind.H, data.intervalStartMillis, data.intervalEndMillis)
        lastCard[widgetId] = rv
        return rv
    }

    /** True when the card is narrow enough that a two-word prayer name cannot sit on one line. */
    private fun isNarrow(ctx: Context, widgetId: Int): Boolean {
        val mgr = AppWidgetManager.getInstance(ctx) ?: return false
        val o = mgr.getAppWidgetOptions(widgetId)
        val widths = intArrayOf(
            o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
            o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        ).filter { it > 0 }
        val w = widths.minOrNull() ?: return false
        return w < NARROW_WIDTH_DP
    }

    /** An icon by index, 0 when the array is short: a missing icon must never stop the card from being built. */
    private fun iconAt(icons: IntArray, index: Int): Int =
        if (icons.isEmpty()) 0 else icons[index.coerceIn(0, icons.lastIndex)]

    /**
     * The smallest card that can still be drawn: the seven names and the card's own shape, no times and no countdown.
     * It exists so that a failure anywhere above leaves a readable card with a logged error instead of an empty
     * rectangle. Only views both layouts have are touched here.
     */
    fun bare(ctx: Context, kind: Kind, widgetId: Int): RemoteViews {
        val layout = if (kind == Kind.H) R.layout.widget_h else R.layout.widget_v
        val rv = RemoteViews(ctx.packageName, layout)
        rv.setImageViewResource(R.id.wBg, WidgetPalette.of(ctx, com.meeqat.prayer.data.ThemeMode.DARK).card)
        rv.setTextViewText(R.id.wTargetLabel, "ميقات")
        rv.setTextViewText(R.id.wChrono, "--:--:--")
        rv.setTextViewText(R.id.wHijri, "")
        NextTarget.ORDER.take(7).forEachIndexed { i, p ->
            rv.setTextViewText(NAME_IDS[i], p.arabicName)
            rv.setTextViewText(TIME_IDS[i], "--:--")
            rv.setViewVisibility(STAR_IDS[i], android.view.View.INVISIBLE)
        }
        rv.setOnClickPendingIntent(R.id.wRoot, openApp(ctx))
        return rv
    }

    private fun openApp(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            ctx, 7302, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

}

/** Base for the two providers: repaint on update, on resize, and when the launcher re-binds. */
abstract class MeeqatWidgetProvider : AppWidgetProvider() {

    abstract val kind: WidgetRender.Kind

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        repaint(context, mgr, ids)
        WidgetScheduler.syncAsync(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, mgr: AppWidgetManager, id: Int, newOptions: android.os.Bundle
    ) {
        repaint(context, mgr, intArrayOf(id))
    }

    override fun onEnabled(context: Context) {
        WidgetScheduler.syncAsync(context)
    }

    override fun onDisabled(context: Context) {
        WidgetClock.stopAll()
        // Not cancelled outright: the other card may still be on a home screen. syncAsync arms again when one is left
        // and drops both alarms when none is.
        WidgetScheduler.syncAsync(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetClock.forget(it) }
    }

    private fun repaint(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val app = context.applicationContext
        // Nothing may wait before the card exists. The launcher shows a loading placeholder until a RemoteViews arrives,
        // and a cold start (process killed, phone restarted, battery saver) can take seconds: so the readable fallback
        // goes out on this thread first, and the real card replaces it as soon as the settings have been read.
        ids.forEach { id ->
            runCatching { mgr.updateAppWidget(id, WidgetRender.bare(app, kind, id)) }
                .onFailure {
                    Log.e(WidgetRender.TAG, "the fallback card could not be sent for widget $id", it)
                    DiagLog.add(app, "widget:fallback-failed", "id=$id " + it.javaClass.simpleName + ": " + it.message)
                }
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            val now = WidgetScheduler.clock()
            try {
                val settings = runCatching {
                    withTimeout(WidgetRender.SETTINGS_TIMEOUT_MS) { SettingsRepository(app).settings.first() }
                }.onFailure {
                    Log.e(WidgetRender.TAG, "settings could not be read", it)
                    DiagLog.add(app, "widget:settings", it.javaClass.simpleName + ": " + it.message)
                }.getOrNull()
                val data = settings?.let {
                    runCatching { WidgetDataFactory.compute(it, now) }
                        .onFailure { e ->
                            Log.e(WidgetRender.TAG, "times could not be computed", e)
                            DiagLog.add(app, "widget:compute", e.javaClass.simpleName + ": " + e.message)
                        }.getOrNull()
                }
                ids.forEach { id ->
                    val rv = if (settings != null && data != null) {
                        runCatching { WidgetRender.render(app, kind, settings, data, id) }
                            .onFailure {
                                Log.e(WidgetRender.TAG, "render failed for widget $id", it)
                                DiagLog.add(app, "widget:render", "id=$id " + it.javaClass.simpleName + ": " + it.message)
                            }.getOrNull()
                    } else null
                    runCatching { mgr.updateAppWidget(id, rv ?: WidgetRender.bare(app, kind, id)) }
                        .onFailure {
                            Log.e(WidgetRender.TAG, "updateAppWidget failed for widget $id", it)
                            DiagLog.add(app, "widget:update-failed", "id=$id " + it.javaClass.simpleName + ": " + it.message)
                        }
                }
                // A launcher-driven update is a repaint like any other: it re-arms the boundary alarm, so a card whose
                // alarm was lost (a reboot before this build, a restore, an OEM's cleaner) puts it back by itself.
                if (settings != null) WidgetScheduler.arm(app, settings, now) else WidgetScheduler.syncAsync(app)
            } finally {
                pending.finish()
            }
        }
    }
}

class HorizontalWidget : MeeqatWidgetProvider() {
    override val kind = WidgetRender.Kind.H
}

class VerticalWidget : MeeqatWidgetProvider() {
    override val kind = WidgetRender.Kind.V
}

/**
 * The widget's own alarm: the boundary that repaints at every prayer and at midnight, and the minute that keeps the
 * app-written seconds moving while the phone is awake. Registered in the manifest, so it works while the app process is
 * not running.
 */
class WidgetRefreshReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WidgetScheduler.ACTION_BOUNDARY, WidgetScheduler.ACTION_MINUTE -> WidgetRender.refreshAll(context)
        }
    }
}
