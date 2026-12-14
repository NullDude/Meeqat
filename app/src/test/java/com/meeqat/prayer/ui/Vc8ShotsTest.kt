package com.meeqat.prayer.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The three pictures for vc8, each a render of the real composable at phone size: the home prayer list on a Friday and on
 * an ordinary day (so the Dhuhr row can be compared), and the alerts screen on a fresh install, where the iqama switches
 * that start on are the point. Files land in app/build/outputs/vc8/ and are not part of the app.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Vc8ShotsTest {

    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("Africa/Cairo")
    private val friday = ZonedDateTime.of(2026, 12, 18, 9, 30, 0, 0, zone)
    private val monday = ZonedDateTime.of(2026, 12, 14, 9, 30, 0, 0, zone)
    private val settings = AppSettings(
        locationMode = LocationMode.MANUAL,
        manualLocation = SavedLocation("ديرب نجم، الشرقية", "", 30.7530, 31.4570, LocationSource.CUSTOM)
    )

    private fun save(name: String) {
        rule.waitForIdle()
        val activity = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
        val view = activity.window.decorView.rootView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        val dir = File("build/outputs/vc8").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("VC8SHOT $name ${bmp.width}x${bmp.height}")
    }

    private fun home(moment: ZonedDateTime, name: String) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) {
                    HomeScreen(settings, {}, {}, {}, {}, {}, nowOverride = moment)
                }
            }
        }
        rule.waitForIdle()
        save(name)
    }

    @Test fun homeOnAFriday() = home(friday, "home-friday")

    @Test fun homeOnAnOrdinaryDay() = home(monday, "home-monday")

    @Test fun theIqamaSwitchesAFreshInstallStartsWith() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { NotificationsScreen(vm, settings, {}) }
            }
        }
        rule.waitForIdle()
        // Scrolled to the general iqama switch, which now starts off, with the per-prayer switches above it.
        rule.onNodeWithText("تشغيل الإقامة لكل الصلوات").performScrollTo()
        save("alerts-iqama-defaults")
    }
}
