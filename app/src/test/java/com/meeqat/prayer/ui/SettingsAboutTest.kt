package com.meeqat.prayer.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The two settings controls restored for parity with v31, plus the write path behind the reset dialog. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w360dp-h800dp-xhdpi")
class SettingsAboutTest {
    @get:Rule val rule = createComposeRule()

    private fun screen(vm: MainViewModel) = rule.setContent {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            MeeqatTheme(ThemeMode.LIGHT) {
                SettingsScreen(vm, AppSettings(), onBack = {}, onLocation = {}, onPermissions = {},
                    onAlerts = {}, onLibrary = {}, onFajr = {}, onAbout = {})
            }
        }
    }

    @Test fun resetAllShowsV31DialogAndCancelClosesIt() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        screen(vm)
        rule.onNodeWithText("إعادة ضبط كل الإعدادات").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("إعادة ضبط").onFirst().assertIsDisplayed()
        rule.onAllNodesWithText("سيعود التطبيق لإعداداته الأولى بما فيها الموقع والتنبيهات وملف الأذان المختار.").onFirst().assertIsDisplayed()
        rule.onNodeWithText("إلغاء").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("إعادة ضبط").assertCountEquals(0)
    }

    @Test fun confirmResetsStoredSettings() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val repo = SettingsRepository(ctx)
        runBlocking {
            repo.update { it.copy(use24Hour = true) }
            assertEquals(true, repo.settings.first { it != null }!!.use24Hour)
            repo.reset()
            assertEquals(AppSettings().use24Hour, repo.settings.first { it != null }!!.use24Hour)
        }
    }

    @Test fun aboutScreenShowsVersion() {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { AboutScreen {} }
            }
        }
        rule.onAllNodesWithText("عن التطبيق").onFirst().assertIsDisplayed()
        rule.onAllNodesWithText("الإصدار").onFirst().assertIsDisplayed()
        rule.onAllNodesWithText(com.meeqat.prayer.BuildConfig.VERSION_NAME).onFirst().assertIsDisplayed()
    }
}
