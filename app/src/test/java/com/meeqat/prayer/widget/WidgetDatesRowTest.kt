package com.meeqat.prayer.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The tall card's date line: Hijri date, weekday and Gregorian date in one row, right to left, in the picker preview
 * and in the real card alike.
 *
 * The row has to hold all three at the width the launcher gives the card, at font scale 1.0 and at 1.3, without
 * wrapping, clipping or running into each other. This measures the inflated row and, with native graphics for real
 * fonts, draws the card to a PNG so the line can be looked at rather than trusted.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w360dp-h800dp-xhdpi")
class WidgetDatesRowTest {

    private val out = File("/home/sandbox/work/shots50-out").apply { mkdirs() }
    private val zone = ZoneId.of("Africa/Cairo")
    private val loc = SavedLocation("أنشاص الرمل، الشرقية", "", 30.5965, 31.5021, LocationSource.CUSTOM)
    private val settings = AppSettings(locationMode = LocationMode.MANUAL, manualLocation = loc)
    private val now = ZonedDateTime.of(2026, 12, 5, 5, 36, 45, 0, zone)

    private fun context(fontScale: Float, night: Boolean = false): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val c = Configuration(base.resources.configuration)
        c.fontScale = fontScale
        // The picker preview takes its colours from the launcher's night mode; his phone is in dark mode, so the
        // preview is drawn the way his phone draws it.
        c.uiMode = (c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        return base.createConfigurationContext(c)
    }

    /** 200dp is the card's declared minimum width, 250dp the width his phone gives it, 290dp a wider placement. */
    private val widths = intArrayOf(200, 250, 290)

    private fun preview(fontScale: Float): View {
        val ctx = context(fontScale, night = true)
        return LayoutInflater.from(ctx).inflate(R.layout.widget_v_preview, null)
    }

    private fun real(fontScale: Float, theme: ThemeMode): View {
        val ctx = context(fontScale)
        val s = settings.copy(widgetTheme = theme)
        val data = WidgetDataFactory.compute(s, now)
        return WidgetRender.render(ctx, WidgetRender.Kind.V, s, data, 1).apply(ctx, null)
    }

    private fun layout(v: View, wDp: Int, hDp: Int, ctx: Context) {
        val d = ctx.resources.displayMetrics.density
        val w = Math.round(wDp * d)
        val h = Math.round(hDp * d)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, w, h)
    }

    /**
     * One row means: each of the three sits on a single line with its whole text inside its own box, the three do not
     * run into each other, and the order right to left is Hijri, weekday, Gregorian.
     */
    private fun checkRow(what: String, root: View, wDp: Int, fs: Float) {
        val hijri = root.findViewById<TextView>(R.id.wHijri)
        val weekday = root.findViewById<TextView>(R.id.wWeekday)
        val greg = root.findViewById<TextView>(R.id.wGreg)
        val row = hijri.parent as ViewGroup
        val parts = listOf("hijri" to hijri, "weekday" to weekday, "greg" to greg)
        val report = StringBuilder("$what at ${wDp}dp fs$fs: row=${row.width}px")
        for ((name, t) in parts) {
            val lay = t.layout
            assertTrue("$what at ${wDp}dp fs$fs: $name has no layout", lay != null)
            report.append(", $name \"${t.text}\" ${t.width}px need=${"%.1f".format(lay.getLineMax(0))}")
            assertEquals("$what at ${wDp}dp fs$fs: $name wrapped onto ${lay.lineCount} lines", 1, lay.lineCount)
            assertTrue(
                "$what at ${wDp}dp fs$fs: $name is clipped, needs ${lay.getLineMax(0)}px in ${t.width}px",
                lay.getLineMax(0) <= t.width + 1f
            )
            assertEquals("$what at ${wDp}dp fs$fs: $name is ellipsized", 0, lay.getEllipsisCount(0))
            assertTrue("$what at ${wDp}dp fs$fs: $name has no height", t.height > 0)
        }
        println("ROW $report")
        // Right to left: the Hijri date at the right edge, then the weekday, then the Gregorian date at the left.
        assertTrue(
            "$what at ${wDp}dp fs$fs: the weekday runs into the Hijri date (${weekday.right} > ${hijri.left})",
            weekday.right <= hijri.left
        )
        assertTrue(
            "$what at ${wDp}dp fs$fs: the Gregorian date runs into the weekday (${greg.right} > ${weekday.left})",
            greg.right <= weekday.left
        )
        assertTrue(
            "$what at ${wDp}dp fs$fs: the Hijri date leaves the row (${hijri.right} > ${row.width})",
            hijri.right <= row.width
        )
        assertTrue(
            "$what at ${wDp}dp fs$fs: the Gregorian date leaves the row (${greg.left} < 0)",
            greg.left >= 0
        )
        // One line, so the three share the row's vertical centre; when the row has shrunk, their type sizes differ and
        // the baselines legitimately differ with them.
        val centres = parts.map { (it.second.top + it.second.bottom) / 2f }
        assertTrue(
            "$what at ${wDp}dp fs$fs: the three are not on one line (centres $centres)",
            centres.max() - centres.min() <= 1.5f
        )
        // Whatever the type size ended at, it must stay readable rather than collapse to a sliver.
        for ((name, t) in parts) {
            val sp = t.textSize / (t.resources.displayMetrics.scaledDensity / t.resources.displayMetrics.density)
            assertTrue("$what at ${wDp}dp fs$fs: $name shrank to ${"%.1f".format(sp)}sp", sp >= 6.5f)
        }
        // One line tall: the row must not have grown to hold a second line.
        val tallest = parts.maxOf { it.second.height }
        assertTrue(
            "$what at ${wDp}dp fs$fs: the row is ${row.height}px tall for a ${tallest}px line",
            row.height <= tallest + 2
        )
    }

    @Test
    fun thePreviewRowHoldsAllThree() {
        for (fs in floatArrayOf(1.0f, 1.3f)) {
            val ctx = context(fs)
            for (w in widths) {
                val v = preview(fs)
                layout(v, w, 320, ctx)
                checkRow("preview", v, w, fs)
            }
        }
    }

    @Test
    fun theRealRowHoldsAllThree() {
        for (fs in floatArrayOf(1.0f, 1.3f)) {
            val ctx = context(fs)
            for (w in widths) {
                val v = real(fs, ThemeMode.DARK)
                layout(v, w, 320, ctx)
                checkRow("real", v, w, fs)
            }
        }
    }

    /** The real card still writes the Hijri date, the weekday and the Gregorian date, and no longer a bare second line. */
    @Test
    fun theRealCardStillCarriesAllThree() {
        val v = real(1.0f, ThemeMode.DARK)
        layout(v, 250, 320, context(1.0f))
        val hijri = v.findViewById<TextView>(R.id.wHijri).text.toString()
        val weekday = v.findViewById<TextView>(R.id.wWeekday).text.toString()
        val greg = v.findViewById<TextView>(R.id.wGreg).text.toString()
        println("TEXT hijri=\"$hijri\" weekday=\"$weekday\" greg=\"$greg\"")
        assertTrue("the Hijri date is empty", hijri.isNotBlank())
        assertTrue("the weekday is empty", weekday.isNotBlank())
        assertTrue("the Gregorian date is empty", greg.isNotBlank())
    }

    private fun draw(name: String, v: View, ctx: Context, wDp: Int, hDp: Int) {
        layout(v, wDp, hDp, ctx)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val f = File(out, "$name.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("DRAW $name ${bmp.width}x${bmp.height} -> ${f.absolutePath}")
        assertTrue(f.length() > 0)
    }

    @Test
    fun drawTheTallCard() {
        for (fs in floatArrayOf(1.0f, 1.3f)) {
            val tag = if (fs == 1.0f) "fs1_0" else "fs1_3"
            draw("v-preview-$tag", preview(fs), context(fs, night = true), 250, 320)
            draw("v-real-dark-$tag", real(fs, ThemeMode.DARK), context(fs), 250, 320)
            draw("v-real-light-$tag", real(fs, ThemeMode.LIGHT), context(fs), 250, 320)
        }
        // The narrowest placement, to show the row still holds at the card's declared minimum.
        draw("v-preview-200dp", preview(1.0f), context(1.0f, night = true), 200, 320)
    }

    @Test
    fun drawTheWidePreview() {
        val ctx = context(1.0f, night = true)
        val v = LayoutInflater.from(ctx).inflate(R.layout.widget_h_preview, null)
        draw("h-preview-250", v, ctx, 250, 260)
        assertTrue("the wide preview must not show a location", v.findViewById<View>(R.id.wLocation) == null)
    }
}
