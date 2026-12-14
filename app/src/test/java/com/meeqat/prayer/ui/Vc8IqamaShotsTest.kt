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

/**
 * The per-prayer iqama switches on a fresh install, photographed prayer by prayer: the point is which ones start on, and
 * a single screen cannot hold six cards. Each picture is the real alerts screen scrolled to that prayer's own card.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Vc8IqamaShotsTest {

    @get:Rule val rule = createComposeRule()

    private val settings = AppSettings(
        locationMode = LocationMode.MANUAL,
        manualLocation = SavedLocation("ديرب نجم، الشرقية", "", 30.7530, 31.4570, LocationSource.CUSTOM)
    )

    private fun showAndScrollTo(prayerName: String, name: String) {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { NotificationsScreen(vm, settings, {}) }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(prayerName).performScrollTo()
        rule.waitForIdle()
        val activity = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
        val view = activity.window.decorView.rootView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        val dir = File("build/outputs/vc8").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("VC8SHOT $name ${bmp.width}x${bmp.height}")
    }

    @Test fun fajrCardShowsItsIqamaOff() = showAndScrollTo("الفجر", "iqama-fajr")
}
