package com.meeqat.prayer.ui

import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The quiet line at the foot of the settings screen and the dialog it opens: the line is a real tap target, the
 * dialog carries both links as readable text, and «حسنا» closes it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsDeveloperLineTest {

    @get:Rule val rule = createComposeRule()

    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun show() {
        val vm = MainViewModel(ctx)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) {
                    SettingsScreen(vm, AppSettings(), {}, {}, {}, {}, {}, {}, {})
                }
            }
        }
        rule.waitForIdle()
    }

    private fun openDialog() {
        rule.onNodeWithText("تم تطويره بواسطة NullDude").performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test
    fun theFootLineIsABigEnoughTapTarget() {
        show()
        rule.onNodeWithText("تم تطويره بواسطة NullDude").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun aTapOnTheLineOpensTheDialogWithBothLinks() {
        show()
        rule.onNodeWithText("تم تطويره بواسطة NullDude").assertHasClickAction()
        openDialog()
        rule.onNodeWithText("تم تطوير هذا التطبيق بواسطة NullDude").assertExists()
        // The colon ends each label and is followed by a right-to-left mark (U+200F), so an RTL paragraph keeps it at
        // the end of the Arabic sentence instead of throwing it to the far left. The second label keeps his English
        // words «Source code» in the middle, as he wrote them.
        rule.onNodeWithText("رابط التطبيق:\u200F").assertExists()
        rule.onNodeWithText("https://github.com/NullDude/Meeqat").assertExists()
        rule.onNodeWithText("رابط الـSource code:\u200F").assertExists()
        rule.onNodeWithText("https://github.com/NullDude/Meeqat/tree/main/app/src/main/java/com/meeqat/prayer")
            .assertExists()
    }

    @Test
    fun theOkButtonClosesTheDialog() {
        show()
        openDialog()
        rule.onNodeWithText("حسنا").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("تم تطوير هذا التطبيق بواسطة NullDude").assertDoesNotExist()
        rule.onNodeWithText("رابط الـSource code:\u200F").assertDoesNotExist()
    }

    @Test
    fun tappingTheLinkLineStartsTheBrowser() {
        show()
        openDialog()
        rule.onNodeWithText("https://github.com/NullDude/Meeqat").performClick()
        rule.waitForIdle()
        val activity = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull("tapping the link must start an activity", started)
        assertEquals(Intent.ACTION_VIEW, started!!.action)
        assertEquals("https://github.com/NullDude/Meeqat", started.data.toString())
    }
}
