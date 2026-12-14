package com.meeqat.prayer.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.widget.Chronometer
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import com.meeqat.prayer.widget.WidgetDataFactory
import com.meeqat.prayer.widget.WidgetRender
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The screenshots for the public repo page: every one is a render of the real thing at his phone's size
 * (720x1600 at density 320, which is w360dp-h800dp-xhdpi), never a drawing. Compose screens are drawn from the real
 * composables; the widget and the permanent notification are the real layouts the app inflates, drawn by the framework.
 * Files land in app/build/outputs/repo/ and are not part of the app.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RepoShotsTest {

    @get:Rule val rule = createComposeRule()

    @org.junit.Before fun setUp() {
        org.robolectric.Shadows.shadowOf(ctx).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        // A phone that has been set up: exact alarms allowed, so the home screens are not photographed with the
        // "permissions needed" banner across the top.
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private val zone = ZoneId.of("Africa/Cairo")
    private val loc = SavedLocation("ديرب نجم، الشرقية", "", 30.7530, 31.4570, LocationSource.CUSTOM)
    private val settings = AppSettings(locationMode = LocationMode.MANUAL, manualLocation = loc)

    private fun save(name: String) {
        rule.waitForIdle()
        val view = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
            .window.decorView.rootView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        write(name, bmp)
    }

    private fun write(name: String, bmp: Bitmap) {
        val dir = File("build/outputs/repo").apply { mkdirs() }
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("REPOSHOT $name ${bmp.width}x${bmp.height}")
    }

    private fun screen(theme: ThemeMode, block: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(theme) { block() }
            }
        }
        rule.waitForIdle()
    }

    @Test fun homeLight() {
        screen(ThemeMode.LIGHT) { HomeScreen(settings, {}, {}, {}, {}, {}) }
        save("home-light.png")
    }

    @Test fun homeDark() {
        screen(ThemeMode.DARK) { HomeScreen(settings.copy(theme = ThemeMode.DARK), {}, {}, {}, {}, {}) }
        save("home-dark.png")
    }

    @Test fun notifications() {
        val vm = MainViewModel(ctx)
        screen(ThemeMode.LIGHT) { NotificationsScreen(vm, settings, {}) }
        rule.onNode(androidx.compose.ui.test.hasText("تشغيل الإقامة لكل الصلوات", substring = true)).performScrollTo()
        rule.waitForIdle()
        save("notifications.png")
    }

    @Test fun settings() {
        val vm = MainViewModel(ctx)
        screen(ThemeMode.LIGHT) {
            SettingsScreen(vm, settings, onBack = {}, onLocation = {}, onPermissions = {}, onAlerts = {},
                onLibrary = {}, onFajr = {}, onAbout = {})
        }
        save("settings.png")
    }

    @Test fun qibla() {
        screen(ThemeMode.LIGHT) {
            QiblaScreen(settings, CompassState(heading = 100f,
                accuracy = android.hardware.SensorManager.SENSOR_STATUS_ACCURACY_HIGH))
        }
        save("qibla.png")
    }

    @Test fun location() {
        val vm = MainViewModel(ctx)
        screen(ThemeMode.LIGHT) { LocationScreen(vm, settings) {} }
        repeat(40) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(50) }
        save("location.png")
    }

    /** The home-screen widget: the real card the app builds, drawn at the size it is tuned for. */
    @Test fun widget() {
        val s = settings.copy(widgetTheme = ThemeMode.DARK)
        val now = ZonedDateTime.of(2026, 12, 13, 18, 2, 30, 0, zone)
        val data = WidgetDataFactory.compute(s, now)
        val v = WidgetRender.render(ctx, WidgetRender.Kind.H, s, data, 7).apply(ctx, null)
        val d = ctx.resources.displayMetrics.density
        val w = (325 * d).toInt()
        val h = (240 * d).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        write("widget.png", bmp)
    }

    /**
     * The permanent notification: the real layout the app puts in the notification, filled the way the app fills it and
     * drawn by the framework. The phone's own shade frame is not part of it.
     */
    @Test fun permanentNotification() {
        val root = LayoutInflater.from(ctx).inflate(R.layout.notif_status, null)
        root.findViewById<ImageView>(R.id.notif_word).setImageResource(R.drawable.notif_word)
        root.findViewById<Chronometer>(R.id.notif_countdown).text = "2:14:37"
        root.findViewById<TextView>(R.id.notif_prayer).text = "العشاء"
        root.findViewById<TextView>(R.id.notif_hijri).text = "٣ رجب ١٤٤٨"
        val widthPx = (360 * ctx.resources.displayMetrics.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val pad = (8 * ctx.resources.displayMetrics.density).toInt()
        val bmp = Bitmap.createBitmap(root.measuredWidth + pad * 2, root.measuredHeight + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        // The shade supplies this white card; the app's own notification layout is transparent.
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
        canvas.drawRoundRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), 28f, 28f, paint)
        canvas.translate(pad.toFloat(), pad.toFloat())
        root.draw(canvas)
        write("permanent-notification.png", bmp)
    }
}
