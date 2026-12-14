package com.meeqat.prayer.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.data.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAppWidgetManager
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The card photographed on both sides of a midnight it was not touched for.
 *
 * This is the picture of his complaint: one widget, one id, placed once, and the only thing that happens between the two
 * frames is the alarm the card armed itself. Nothing resizes it and nothing calls the options-changed callback, so what
 * the second frame shows is what a launcher would show on Friday morning without him doing anything.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetBoundaryShotsTest {

    private val ctx: Application get() = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("Africa/Cairo")

    private val settings = AppSettings(
        locationMode = LocationMode.MANUAL,
        manualLocation = SavedLocation("ديرب نجم، الشرقية", "", 30.7530, 31.4570, LocationSource.CUSTOM),
        widgetTheme = ThemeMode.LIGHT
    )

    private var savedClock: () -> ZonedDateTime = { ZonedDateTime.now() }

    @Before
    fun setUp() {
        savedClock = WidgetScheduler.clock
        WidgetRender.lastCard.clear()
        runBlocking { SettingsRepository(ctx).update { settings } }
    }

    @After
    fun tearDown() {
        WidgetScheduler.clock = savedClock
        WidgetScheduler.cancel(ctx)
        WidgetClock.stopAll()
    }

    private fun settle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(50)
    }

    private fun shoot(v: View, name: String) {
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
        val dir = File("build/outputs/vc11").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("VC11SHOT $name ${bmp.width}x${bmp.height}")
    }

    @Test
    fun theCardTurnsOverAtMidnightByItself() {
        val mgr = AppWidgetManager.getInstance(ctx)
        val shadow = Shadows.shadowOf(mgr) as ShadowAppWidgetManager
        val id = shadow.createWidget(HorizontalWidget::class.java, R.layout.widget_h)

        // Thursday 23:59:50: the card is placed and drawn, the way the launcher does it.
        WidgetScheduler.clock = { ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(23, 59, 50), zone) }
        HorizontalWidget().onUpdate(ctx, mgr, intArrayOf(id))
        var view: View? = null
        repeat(120) {
            val rv = WidgetRender.lastCard[id]
            val t = rv?.apply(ctx, null)?.let { texts(it) } ?: emptyList()
            if (t.contains("الظهر") && t.any { x -> x.contains("هـ") }) { view = rv!!.apply(ctx, null); return@repeat }
            settle()
        }
        val before = view ?: throw AssertionError("the card never drew for Thursday")
        assertTrue("the Thursday card must say «الظهر»", texts(before).contains("الظهر"))
        shoot(before, "widget-2359-thursday-aldhuhr")

        // The alarm the card armed fires; nothing else happens to the widget.
        WidgetScheduler.clock = { ZonedDateTime.of(LocalDate.of(2026, 12, 18), LocalTime.of(0, 0, 3), zone) }
        WidgetRefreshReceiver().onReceive(
            ctx,
            Intent(ctx, WidgetRefreshReceiver::class.java).setAction(WidgetScheduler.ACTION_BOUNDARY)
        )
        var after: View? = null
        repeat(120) {
            val rv = WidgetRender.lastCard[id]
            if (rv != null && texts(rv.apply(ctx, null)).contains("الجمعة")) { after = rv.apply(ctx, null); return@repeat }
            settle()
        }
        val friday = after ?: throw AssertionError("the card never turned over to «الجمعة»")
        assertTrue("the Friday card must not still say «الظهر»", !texts(friday).contains("الظهر"))
        shoot(friday, "widget-0000-friday-aljumuah")
    }

    private fun texts(v: View): List<String> {
        val out = mutableListOf<String>()
        fun walk(view: View) {
            if (view is android.widget.TextView) view.text?.toString()?.let { out += it }
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(v)
        return out
    }
}
