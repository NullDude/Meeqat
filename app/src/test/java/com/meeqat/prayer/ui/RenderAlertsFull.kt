package com.meeqat.prayer.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Full-height capture of the alerts screen, tall enough that every per-prayer card is in one image. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h14000dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RenderAlertsFull {
    @get:Rule val rule = createComposeRule()

    private fun save(name: String) {
        val view = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
            .window.decorView.rootView
        rule.waitForIdle()
        val bmp = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        val dir = File("build/outputs/alerts-full").apply { mkdirs() }
        File(dir, name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun alertsScreenFullHeight() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(com.meeqat.prayer.data.ThemeMode.DARK) {
                    NotificationsScreen(vm, AppSettings(), {})
                }
            }
        }
        rule.waitForIdle()
        save("alerts-full.png")
    }
}
