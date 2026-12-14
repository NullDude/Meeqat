package com.meeqat.prayer.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import com.meeqat.prayer.ui.theme.MeeqatTheme
import com.meeqat.prayer.data.ThemeMode
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.domain.AsrMethod
import com.meeqat.prayer.domain.PrayerCalculator
import com.meeqat.prayer.domain.SkyScene
import com.meeqat.prayer.domain.SkyStyle
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Renders the two changed screens to PNGs so they can be looked at rather than described.
 *
 * The compose test rule's window capture does not work under Robolectric, so the content goes into a real ComposeView
 * attached to an activity and is drawn into a bitmap, the same way the widget card is drawn in its own test.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h900dp-xhdpi")
class RenderShotsTest {

    private fun shoot(name: String, widthDp: Int, heightDp: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val d = activity.resources.displayMetrics.density
        val view = ComposeView(activity)
        activity.setContentView(view)
        view.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme { content() }
            }
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val w = (widthDp * d).toInt()
        val h = (heightDp * d).toInt()
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        val out = File("/tmp/$name.png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SHOT $name ${bmp.width}x${bmp.height} bytes=${out.length()}")
        assertTrue("nothing was drawn for $name", out.length() > 2000)
    }

    /** The whole home screen, so the card is seen against the section under it, in both themes. */
    private fun homeShot(name: String, theme: ThemeMode) {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val editor = ctx.getSharedPreferences("meeqat_permissions", android.content.Context.MODE_PRIVATE).edit()
        com.meeqat.prayer.notify.PermissionStep.values().forEach {
            editor.putInt(com.meeqat.prayer.notify.PermissionChain.deferKey(it), 9999)
        }
        editor.apply()
        val vm = MainViewModel(ctx)
        val settings = com.meeqat.prayer.data.AppSettings(
            locationMode = com.meeqat.prayer.data.LocationMode.MANUAL,
            manualLocation = com.meeqat.prayer.data.EgyptLocations.DEFAULT,
            theme = theme
        )
        shoot(name, 411, 900) {
            androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatAppContent(vm, settings)
            }
        }
    }

    @Test
    fun homeLight() = homeShot("home_light", ThemeMode.LIGHT)

    @Test
    fun homeDark() = homeShot("home_dark", ThemeMode.DARK)

    /** The two screens the settings buttons now open: the slim permission one, and the alerts section. */
    private fun settingsShot(name: String, alerts: Boolean, theme: ThemeMode = ThemeMode.LIGHT) {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = MainViewModel(ctx)
        val settings = com.meeqat.prayer.data.AppSettings(
            locationMode = com.meeqat.prayer.data.LocationMode.MANUAL,
            manualLocation = com.meeqat.prayer.data.EgyptLocations.DEFAULT,
            theme = theme
        )
        shoot(name, 411, 1400) {
            androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(theme) {
                    if (alerts) NotificationsScreen(vm, settings, onBack = {}) else PermissionsScreen(vm, settings, onBack = {})
                }
            }
        }
    }

    @Test fun settingsScreen() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = MainViewModel(ctx)
        val settings = com.meeqat.prayer.data.AppSettings(
            locationMode = com.meeqat.prayer.data.LocationMode.MANUAL,
            manualLocation = com.meeqat.prayer.data.EgyptLocations.DEFAULT,
            theme = ThemeMode.LIGHT
        )
        shoot("settings_light", 411, 2700) {
            androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) {
                    SettingsScreen(vm, settings, onBack = {}, onLocation = {}, onPermissions = {}, onAlerts = {})
                }
            }
        }
    }

    @Test fun permissionsScreenOnly() = settingsShot("permissions_only", alerts = false)

    @Test fun alertsSectionScreen() = settingsShot("alerts_section", alerts = true)

    @Test
    fun permissionPage() {
        shoot("permission_page", 380, 780) {
            PermissionPage(onFinished = {})
        }
    }

    private fun fajrShot(name: String, angle: Double?) {
        com.meeqat.prayer.domain.SadiqMode.angleBelowHorizon = angle
        try {
            val settings = com.meeqat.prayer.data.AppSettings(
                locationMode = com.meeqat.prayer.data.LocationMode.MANUAL,
                manualLocation = com.meeqat.prayer.data.EgyptLocations.DEFAULT
            )
            shoot(name, 411, 1400) {
                androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    MeeqatTheme(ThemeMode.DARK) { FajrInfoScreen(settings) {} }
                }
            }
        } finally { com.meeqat.prayer.domain.SadiqMode.angleBelowHorizon = null }
    }

    @Test fun fajrTableMode() = fajrShot("fajr_table", null)

    @Test fun fajrAngleMode() = fajrShot("fajr_angle", -16.3)
}
