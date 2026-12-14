package com.meeqat.prayer.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.domain.Qibla
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Qibla tab on the JVM: no sensor and no device. Each compass state is handed in, so the four lines the screen can
 * show are all reachable without hardware, and the tab bar is checked for its four tabs and their order.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h2400dp")
class QiblaScreenTest {

    @get:Rule val rule = createComposeRule()

    private fun show(compass: CompassState) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { QiblaScreen(AppSettings(), compass) }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun aPhoneWithNoDirectionSensorSaysSo() {
        show(CompassState(hasSensor = false))
        rule.onNodeWithText("لا يوجد حساس اتجاه في هذا الهاتف؛ الاتجاه أعلاه محسوب من موقعك فقط").assertExists()
    }

    @Test
    fun beforeTheFirstReadingItSaysItIsReading() {
        show(CompassState(heading = null))
        rule.onNodeWithText("جارٍ قراءة البوصلة…").assertExists()
    }

    @Test
    fun aWeakCompassAsksForTheFigureEight() {
        show(CompassState(heading = 90f, accuracy = android.hardware.SensorManager.SENSOR_STATUS_ACCURACY_LOW))
        rule.onNodeWithText("دقة البوصلة ضعيفة: حرّك الهاتف على شكل ٨ لمعايرتها").assertExists()
    }

    @Test
    fun aWorkingCompassShowsItsLine() {
        show(CompassState(heading = 90f, accuracy = android.hardware.SensorManager.SENSOR_STATUS_ACCURACY_HIGH))
        rule.onNodeWithText("البوصلة تعمل: أدِر الهاتف والسهم يتبع القبلة").assertExists()
    }

    @Test
    fun theBearingAndTheDialWordsAreOnScreen() {
        show(CompassState(hasSensor = false))
        val loc = AppSettings().activeLocation
        val bearing = Qibla.bearing(loc.latitude, loc.longitude)
        rule.onNodeWithText(qiblaDegreesText(bearing)).assertExists()
        rule.onNodeWithText("من الشمال الحقيقي").assertExists()
        rule.onNodeWithText("القبلة").assertExists()
        // The dial's four words are painted on the canvas rather than laid out as text nodes, so they cannot be found
        // by text here; the bearing above and the words themselves are covered by the pure test instead.
    }

    @Test
    fun theBarCarriesTheFourTabsWithQiblaSecond() {
        // «الرئيسية», not «الصفحة الرئيسية»: the longer wording did not fit a quarter of a 320dp bar and wrapped and
        // was cut on his 32-bit phone. The order and the qibla tab in second place are what this test guards.
        assertEquals(
            listOf("الرئيسية", "القبلة", "التنبيهات", "الإعدادات"),
            BarItems.map { it.label }
        )
        assertEquals(Routes.QIBLA, BarItems[1].route)
    }

    @Test
    fun tappingTheQiblaTabAsksForTheQiblaRoute() {
        var picked: String? = null
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { HomeBottomBar(Routes.HOME, onSelect = { picked = it }) }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("القبلة").performClick()
        rule.waitForIdle()
        assertEquals(Routes.QIBLA, picked)
    }
}
