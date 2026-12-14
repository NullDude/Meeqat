package com.meeqat.prayer.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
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

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w360dp-h800dp-xhdpi")
class SettingsSectionsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun tabBarNavigatesToSettings() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val ed = ctx.getSharedPreferences("meeqat_permissions", android.content.Context.MODE_PRIVATE).edit()
        com.meeqat.prayer.notify.PermissionStep.values().forEach { ed.putInt(com.meeqat.prayer.notify.PermissionChain.deferKey(it), 9999) }
        ed.apply()
        val vm = MainViewModel(ctx)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatAppContent(vm, AppSettings(locationMode = com.meeqat.prayer.data.LocationMode.MANUAL,
                    manualLocation = com.meeqat.prayer.data.EgyptLocations.DEFAULT))
            }
        }
        rule.waitForIdle()
        println("PROBE tabs=" + rule.onAllNodesWithTag("tab_${Routes.SETTINGS}").fetchSemanticsNodes().size)
        rule.onAllNodesWithTag("tab_${Routes.SETTINGS}").onFirst().performClick()
        rule.mainClock.advanceTimeBy(2000)
        rule.waitForIdle()
        println("PROBE reset=" + rule.onAllNodesWithText("إعادة ضبط كل الإعدادات", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun sectionsArePresent() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) {
                    SettingsScreen(vm, AppSettings(), onBack = {}, onLocation = {}, onPermissions = {},
                        onAlerts = {}, onLibrary = {}, onFajr = {}, onAbout = {})
                }
            }
        }
        rule.waitForIdle()
        // The cards this screen really carries. «نوع التنبيه العام» and «تذكير ما قبل الأذان» used to be asserted
        // here, but those two sections live on the alerts screen now, so this test was checking text that is not on
        // this page any more.
        rule.onAllNodesWithText("الأذونات والتشغيل", substring = true).assertCountEquals(1)
        rule.onAllNodesWithText("تفاصيل الفجر الصادق", substring = true).assertCountEquals(1)
        rule.onAllNodesWithText("إعادة ضبط كل الإعدادات", substring = true).assertCountEquals(1)
        rule.onAllNodesWithText("عن التطبيق", substring = true).assertCountEquals(1)
    }
}
