package com.meeqat.prayer.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The shell photographed at four phone widths, in both themes, with the status bar and the on-screen navigation
 * buttons taking real space. Each width is the window's own width, so the picture is the phone's screen and nothing is
 * cropped by hand: 320dp is his 32-bit phone, 360dp the common small Android, 411dp a Pixel, 480dp a wide phone.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ResponsiveShotsTest {

    @get:Rule val rule = createComposeRule()

    private var theme by mutableStateOf(ThemeMode.LIGHT)

    private fun render(name: String) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(theme) {
                    // The app draws every screen on this surface; without it the dark render shows the bar in its dark
                    // surface over the window's own light background, which is not what the phone shows.
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    MeeqatShell(
                        currentRoute = Routes.HOME,
                        onSelect = {},
                        insets = WindowInsets(0.dp, 24.dp, 0.dp, 48.dp)
                    ) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                            repeat(40) { i ->
                                Text("سطر $i من صفحة طويلة على شاشة صغيرة", Modifier.fillMaxWidth())
                            }
                        }
                    }
                    }
                }
            }
        }
        rule.waitForIdle()
        for (t in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            theme = t
            rule.waitForIdle()
            save("$name-${t.name.lowercase()}")
        }
    }

    private fun save(name: String) {
        val activity = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
        val view = activity.window.decorView.rootView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        val dir = File("build/outputs/responsive").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("RESPONSIVE $name ${bmp.width}x${bmp.height}")
    }

    @Test @Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w320dp-h640dp-xhdpi")
    fun at320dp() = render("shell-320dp")

    @Test @Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w360dp-h740dp-xhdpi")
    fun at360dp() = render("shell-360dp")

    @Test @Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp-xhdpi")
    fun at411dp() = render("shell-411dp")

    @Test @Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w480dp-h853dp-xhdpi")
    fun at480dp() = render("shell-480dp")
}
