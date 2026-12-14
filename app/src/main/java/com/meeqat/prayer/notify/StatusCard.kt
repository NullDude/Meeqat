package com.meeqat.prayer.notify

import android.content.Context
import android.os.SystemClock
import android.widget.RemoteViews
import com.meeqat.prayer.R

/**
 * The colours of the persistent status notification and the two cards it is built from.
 *
 * They live here, outside the service, for one reason: the notification's surface belongs to the SYSTEM, so its text has
 * to follow the system's night mode and never the app's own theme. Reading the app theme drew cream text on a light
 * notification card for a dark-theme app on a light phone — the screenshot he sent, where the countdown and the Hijri date
 * were almost invisible. A test can now draw both cards in both modes and measure the ink against the surface.
 */
internal object StatusCard {

    fun isNight(uiMode: Int): Boolean =
        (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    fun gold(night: Boolean): Int = if (night) 0xFFE6C77A.toInt() else 0xFFC49A3A.toInt()

    /** The prayer line's ink: dark on the light notification card, cream on the dark one. */
    fun ink(night: Boolean): Int = if (night) 0xFFFBF6E9.toInt() else 0xFF14201F.toInt()

    /** The countdown and the Hijri line: the secondary colour of each mode, never the same as the surface. */
    fun muted(night: Boolean): Int = if (night) 0xFFCBD3CF.toInt() else 0xFF3F4B47.toInt()

    fun views(
        ctx: Context, night: Boolean, model: StatusModel,
        layout: Int, mark: Int, word: Int, countdown: Int, prayer: Int, hijri: Int
    ): RemoteViews {
        val rv = RemoteViews(ctx.packageName, layout)
        rv.setInt(mark, "setColorFilter", gold(night))
        rv.setInt(word, "setColorFilter", gold(night))
        rv.setTextViewText(prayer, model.title)
        rv.setTextViewText(hijri, model.hijri)
        rv.setTextColor(prayer, ink(night))
        // v31 colours both the Hijri line and the countdown with its secondary colour (C.f light, C.g dark).
        rv.setTextColor(hijri, muted(night))
        rv.setTextColor(countdown, muted(night))
        // A Chronometer counts in the elapsedRealtime timebase, not in wall-clock time. Handing it the epoch millis of
        // the coming prayer made it count up from 1970, which is the 499046 hours his phone showed. Convert the
        // remaining time into that timebase, and never let it go negative on a stale model.
        val remaining = (model.nextChangeMs - System.currentTimeMillis()).coerceAtLeast(0L)
        rv.setChronometerCountDown(countdown, true)
        rv.setChronometer(countdown, SystemClock.elapsedRealtime() + remaining, null, true)
        return rv
    }
}
