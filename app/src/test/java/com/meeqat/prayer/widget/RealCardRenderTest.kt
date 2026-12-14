package com.meeqat.prayer.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.data.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Draws the real horizontal card, both palettes, at the fixed 325x240dp it is tuned for, so the countdown track can be
 * looked at instead of described: the unfilled bar has to read as a bar on the dark card, not as a floating stub.
 *
 * Native graphics for real fonts and real shapes; the PNGs land in /tmp and are not part of the app.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xhdpi")
class RealCardRenderTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("Africa/Cairo")
    private val loc = SavedLocation("أنشاص الرمل، الشرقية", "", 30.5965, 31.5021, LocationSource.CUSTOM)
    private val settings = AppSettings(locationMode = LocationMode.MANUAL, manualLocation = loc)

    /** His screenshot: 5:36 in the morning, counting to الشروق at 6:36. */
    private val now = ZonedDateTime.of(2026, 12, 5, 5, 36, 45, 0, zone)

    private fun draw(mode: ThemeMode, name: String) {
        val s = settings.copy(widgetTheme = mode)
        val data = WidgetDataFactory.compute(s, now)
        val v = WidgetRender.render(ctx, WidgetRender.Kind.H, s, data, 7).apply(ctx, null)
        val d = ctx.resources.displayMetrics.density
        val w = (325 * d).toInt()
        val h = (240 * d).toInt()
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val dot = v.findViewById<android.widget.ImageView>(com.meeqat.prayer.R.id.wDot)
        val dd = dot?.drawable
        println("DOT class=${dd?.javaClass?.simpleName} level=${dd?.level} bounds=${dd?.bounds} view=${dot?.width}x${dot?.height}")
        val probe = Bitmap.createBitmap(610, 16, Bitmap.Config.ARGB_8888)
        dd?.setBounds(0, 0, 610, 16)
        dd?.draw(Canvas(probe))
        var painted = 0
        for (x in 0 until 610) for (y in 0 until 16) if (probe.getPixel(x, y) ushr 24 > 0) painted++
        println("DOT probe painted=$painted of 9760")
        val out = File("/tmp/$name.png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("DRAW $name ${bmp.width}x${bmp.height} fraction=${data.fractionAt(now.toInstant().toEpochMilli())} -> ${out.absolutePath}")
        assertTrue(out.length() > 0)
    }

    @Test
    fun darkCard() = draw(ThemeMode.DARK, "card325dark")

    @Test
    fun lightCard() = draw(ThemeMode.LIGHT, "card325light")
}
