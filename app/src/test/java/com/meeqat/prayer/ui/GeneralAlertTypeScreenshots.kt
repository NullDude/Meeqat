package com.meeqat.prayer.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the general alert-type UI with Robolectric native graphics and saves real PNGs (app/build/outputs/
 * general-alert-type/) so the change can be reviewed visually without a device. These are JVM-rendered captures:
 * they show layout and wording, not the phone's exact fonts and metrics.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h2400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GeneralAlertTypeScreenshots {
    @get:Rule val rule = createComposeRule()

    private fun save(name: String) {
        // captureToImage's forceRedraw waits on a vsync Robolectric never delivers, so draw the window directly.
        val view = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
            .window.decorView.rootView
        rule.waitForIdle()
        val bmp = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        val dir = File("build/outputs/general-alert-type").apply { mkdirs() }
        File(dir, name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun settingsSoundSectionWithGeneralAlertType() {
        // v31 keeps the general alert type on the notifications settings screen behind «تخصيص الصوت والتنبيهات»,
        // not on the settings screen itself, so that is the screen this shot is of.
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(com.meeqat.prayer.data.ThemeMode.LIGHT) {
                    NotificationsScreen(vm, AppSettings(), {})
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("نوع التنبيه العام").performScrollTo()
        rule.waitForIdle()
        save("settings-general-alert-type.png")
    }

    @Test fun notificationsFirstPrayerCardInheritingSilent() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(com.meeqat.prayer.data.ThemeMode.LIGHT) {
                    NotificationsScreen(vm, AppSettings(generalAlertSound = AlertSound.SILENT), {})
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("الفجر الصادق").performScrollTo()
        rule.waitForIdle()
        save("notifications-per-prayer-inherit.png")
    }
}
