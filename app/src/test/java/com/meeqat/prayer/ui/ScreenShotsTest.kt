package com.meeqat.prayer.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the screens he actually opens at his phone's size (realme C11 2021: 720x1600 at density 320, which is
 * w360dp-h800dp-xhdpi) and saves one PNG per screen under app/build/outputs/screens/. These are JVM renders of the real
 * Compose tree: they show layout, spacing, sizes and wording, not the phone's exact fonts.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenShotsTest {
    @get:Rule val rule = createComposeRule()

    private fun save(name: String) {
        rule.waitForIdle()
        val view = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
            .window.decorView.rootView
        val bmp = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        val dir = File("build/outputs/screens").apply { mkdirs() }
        File(dir, name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun content(block: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { block() }
            }
        }
    }

    @Test fun home() {
        content {
            HomeScreen(AppSettings(), {}, {}, {}, {}, {})
        }
        save("home.png")
    }

    @Test fun qibla() {
        content { QiblaScreen(AppSettings(), CompassState(hasSensor = false)) }
        save("qibla.png")
    }

    @Test fun alerts() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        content { NotificationsScreen(vm, AppSettings(), {}) }
        save("alerts.png")
    }

    @Test fun settings() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        content { SettingsScreen(vm, AppSettings(), onBack = {}, onLocation = {}, onPermissions = {}, onAlerts = {}, onLibrary = {}, onFajr = {}, onAbout = {}) }
        save("settings.png")
    }

    @Test fun bar() {
        content { HomeBottomBar(Routes.QIBLA, onSelect = {}) }
        save("bar.png")
    }
}
