package com.meeqat.prayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The bar on its own, on his 32-bit phone: 320dp wide, so each of the four cells has 80dp. Every label has to fit
 * inside its own cell on one line, with nothing clipped, in both themes and at the default and a large system font.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w320dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BottomBarFitsTest {

    @get:Rule val rule = createComposeRule()

    private var theme by mutableStateOf(ThemeMode.LIGHT)
    private var fontScale by mutableStateOf(1f)
    private var bottomInset by mutableStateOf(0.dp)

    private fun mount() {
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(base.density, fontScale)
            ) {
                MeeqatTheme(theme) {
                    Box(Modifier.width(320.dp)) { HomeBottomBar(Routes.HOME, onSelect = {}, bottomInset = bottomInset) }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun everyLabelFitsInsideItsOwnCellAt320dp() {
        mount()
        for (t in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) for (fs in listOf(1f, 1.3f)) {
            theme = t
            fontScale = fs
            rule.waitForIdle()
            for (item in BarItems) {
                val node = rule.onNodeWithText(item.label)
                node.assertIsDisplayed()
                // One cell is a quarter of 320dp; a wider label, or one that wrapped or was cut, fails here.
                node.assertSingleUnclippedLine()
                val b = node.getUnclippedBoundsInRoot()
                org.junit.Assert.assertTrue(
                    "«${item.label}» is ${b.right.value - b.left.value}dp wide, its cell is 80dp",
                    b.right.value - b.left.value <= 80.5f
                )
            }
        }
    }

    @Test
    fun theBarStandsAboveTheSystemNavigationArea() {
        // 48dp is what a phone with on-screen back/home buttons reports. The bar has to grow by that much and keep its
        // own row above it, so no label can end up under those buttons.
        bottomInset = 48.dp
        mount()
        rule.onNodeWithTag("bottom_bar").assertHeightIsAtLeast(120.dp)
        rule.onNodeWithText("الإعدادات").assertIsDisplayed()
    }
}
