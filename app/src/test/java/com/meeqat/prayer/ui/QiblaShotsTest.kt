package com.meeqat.prayer.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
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
 * Renders the Qibla tab with Robolectric native graphics and saves real PNGs (app/build/outputs/qibla/) so the dial,
 * the needle and the four words can be looked at without a device. These are JVM-rendered captures: they show layout
 * and wording, not the phone's exact fonts and metrics.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h2400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QiblaShotsTest {
    @get:Rule val rule = createComposeRule()

    private fun save(name: String) {
        val view = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
            .window.decorView.rootView
        rule.waitForIdle()
        val bmp = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        val dir = File("build/outputs/qibla").apply { mkdirs() }
        File(dir, name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(state: CompassState) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { QiblaScreen(AppSettings(), state) }
            }
        }
        rule.waitForIdle()
    }

    @Test fun noSensorFallback() {
        show(CompassState(hasSensor = false))
        save("qibla-no-sensor.png")
    }

    @Test fun liveCompassFacingEast() {
        // Facing 100 degrees: the dial turns so north sits left of the top, and the needle holds the qibla.
        show(CompassState(heading = 100f, accuracy = android.hardware.SensorManager.SENSOR_STATUS_ACCURACY_HIGH))
        save("qibla-live.png")
    }
}
