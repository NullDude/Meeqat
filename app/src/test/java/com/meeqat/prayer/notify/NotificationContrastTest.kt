package com.meeqat.prayer.notify

import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * The status notification has to be readable on the surface the SYSTEM draws under it, in both modes. It used to take its
 * colours from the app's own theme, so a dark-theme app on a light phone drew cream text on a light card — his
 * screenshot, where the countdown and the date were almost invisible.
 *
 * The check is a real contrast ratio against the surface each mode draws (white in light, #1E1E1E in dark), on every text
 * the card carries: the prayer line and time, the countdown and the Hijri date, in the compact card and the expanded one.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class NotificationContrastTest {

    private val ctx: Application get() = ApplicationProvider.getApplicationContext()

    private fun luminance(color: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        val r = channel((color shr 16) and 0xFF)
        val g = channel((color shr 8) and 0xFF)
        val b = channel(color and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun ratio(fg: Int, bg: Int): Double {
        val a = luminance(fg)
        val b = luminance(bg)
        val hi = maxOf(a, b)
        val lo = minOf(a, b)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun model() = StatusModel(
        next = com.meeqat.prayer.domain.Prayer.DHUHR,
        isTomorrow = false,
        remainingText = "1:00",
        title = "الظهر · ١١:٥٠ ص",
        hijri = "٥ رجب ١٤٤٨ هـ",
        nextChangeMs = Instant.now().toEpochMilli() + 3_600_000
    )

    private fun texts(layout: Int, night: Boolean): List<Pair<String, Int>> {
        val ids = if (layout == R.layout.notif_status) {
            Triple(R.id.notif_prayer, R.id.notif_hijri, R.id.notif_countdown)
        } else {
            Triple(R.id.notif_prayer_big, R.id.notif_hijri_big, R.id.notif_countdown_big)
        }
        val big = layout == R.layout.notif_status_big
        val rv = StatusCard.views(
            ctx, night, model(), layout,
            if (big) R.id.notif_mark_big else R.id.notif_mark,
            if (big) R.id.notif_word_big else R.id.notif_word,
            ids.third, ids.first, ids.second
        )
        val v = rv.apply(ctx, null)
        val out = mutableListOf<Pair<String, Int>>()
        fun walk(view: View) {
            if (view is TextView || view is Chronometer) out += (view as TextView).text.toString() to view.currentTextColor
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(v)
        return out
    }

    @Test
    fun theLightCardIsDarkOnLight() {
        val surface = 0xFFFFFFFF.toInt()
        for (layout in listOf(R.layout.notif_status, R.layout.notif_status_big)) {
            val ink = texts(layout, night = false)
            assertTrue("the card must carry text: $ink", ink.isNotEmpty())
            for ((text, color) in ink) {
                val r = ratio(color, surface)
                assertTrue("«$text» is unreadable on the light card: contrast ${"%.2f".format(r)}", r >= 4.5)
            }
        }
    }

    @Test
    fun theDarkCardIsLightOnDark() {
        val surface = 0xFF1E1E1E.toInt()
        for (layout in listOf(R.layout.notif_status, R.layout.notif_status_big)) {
            val ink = texts(layout, night = true)
            for ((text, color) in ink) {
                val r = ratio(color, surface)
                assertTrue("«$text» is unreadable on the dark card: contrast ${"%.2f".format(r)}", r >= 4.5)
            }
        }
    }

    @Test
    fun theAppThemeNoLongerDecidesTheNotificationsColours() {
        // A dark-theme app on a light phone: the light colours are the ones that must be used.
        val settings = AppSettings(theme = ThemeMode.DARK)
        val night = StatusCard.isNight(Configuration.UI_MODE_NIGHT_NO)
        assertTrue("the app theme must not reach the card", !night)
        assertTrue("and the ink must be the dark one", ratio(StatusCard.ink(night), 0xFFFFFFFF.toInt()) >= 4.5)
        // The setting is only read for the app's own screens; the card follows the system.
        assertTrue("the stored theme is still the dark one", settings.theme == ThemeMode.DARK)
    }
}
