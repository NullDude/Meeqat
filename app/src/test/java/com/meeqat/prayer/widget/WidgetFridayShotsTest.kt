package com.meeqat.prayer.widget

import android.app.Application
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * His two widget layouts, photographed on a Friday and on an ordinary day: the real RemoteViews the app builds, inflated
 * and drawn by the framework at the size the widget is tuned for. Nothing here is a drawing.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetFridayShotsTest {

    private val ctx: Application get() = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("Africa/Cairo")
    private val settings = AppSettings(
        locationMode = LocationMode.MANUAL,
        manualLocation = SavedLocation("ديرب نجم، الشرقية", "", 30.7530, 31.4570, LocationSource.CUSTOM),
        widgetTheme = ThemeMode.LIGHT
    )

    private fun shot(kind: WidgetRender.Kind, date: LocalDate, name: String) {
        val at = ZonedDateTime.of(date, LocalTime.of(11, 40), zone)
        val data = WidgetDataFactory.compute(settings, at)
        val v = WidgetRender.render(ctx, kind, settings, data, 7).apply(ctx, null)
        val d = ctx.resources.displayMetrics.density
        val (wd, ht) = if (kind == WidgetRender.Kind.H) 325 to 240 else 240 to 340
        val w = (wd * d).toInt()
        val h = (ht * d).toInt()
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val dir = File("build/outputs/vc9").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("VC9SHOT $name ${bmp.width}x${bmp.height}")
    }

    @Test fun horizontalFriday() = shot(WidgetRender.Kind.H, LocalDate.of(2026, 12, 18), "widget-h-friday")

    @Test fun horizontalMonday() = shot(WidgetRender.Kind.H, LocalDate.of(2026, 12, 14), "widget-h-monday")

    @Test fun verticalFriday() = shot(WidgetRender.Kind.V, LocalDate.of(2026, 12, 18), "widget-v-friday")

    @Test fun verticalMonday() = shot(WidgetRender.Kind.V, LocalDate.of(2026, 12, 14), "widget-v-monday")
}
