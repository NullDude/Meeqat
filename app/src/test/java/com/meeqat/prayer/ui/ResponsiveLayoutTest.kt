package com.meeqat.prayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * His rule behind the broken bar: the layout adapts to the phone's screen instead of being built for one screen and
 * clipping on the others. This composes the real shell (MeeqatShell, the same one the activity shows) at the four
 * widths that cover the phones the app runs on, in Arabic RTL, in both themes, at the default font size and at a large
 * system font, with the status bar and the on-screen navigation buttons both taking real space.
 *
 * What each case asserts: no label is truncated or wrapped, every label stays inside its own quarter of the bar, the
 * bar never covers the content, the content never starts under the status bar, and the bar never reaches into the
 * navigation area.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w480dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ResponsiveLayoutTest {

    @get:Rule val rule = createComposeRule()

    private data class Case(val width: Int, val theme: ThemeMode, val fontScale: Float)

    private var case by mutableStateOf(Case(320, ThemeMode.LIGHT, 1f))

    /** What a phone with on-screen back/home buttons reports: a status bar on top and 48dp of buttons below. */
    private val topInset = 24.dp
    private val navInset = 48.dp
    private val screenHeight = 640.dp
    private val widths = listOf(320, 360, 411, 480)

    private fun mount() {
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(base.density, case.fontScale)
            ) {
                MeeqatTheme(case.theme) {
                    Box(Modifier.requiredSize(case.width.dp, screenHeight).testTag("screen_box")) {
                        MeeqatShell(
                            currentRoute = Routes.HOME,
                            onSelect = {},
                            insets = WindowInsets(0.dp, topInset, 0.dp, navInset)
                        ) {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("long_content")
                            ) {
                                repeat(40) { i ->
                                    Text(
                                        "سطر $i من صفحة طويلة على شاشة صغيرة",
                                        Modifier.fillMaxWidth().testTag("row_$i")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun everyWidthHoldsTogetherInBothThemes() {
        mount()
        for (w in widths) for (t in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) for (fs in listOf(1f, 1.3f)) {
            case = Case(w, t, fs)
            rule.waitForIdle()
            val tag = "${w}dp ${t.name} fontScale $fs"
            val screen = rule.onNodeWithTag("screen_box").getUnclippedBoundsInRoot()
            val content = rule.onNodeWithTag("shell_content").getUnclippedBoundsInRoot()
            val bar = rule.onNodeWithTag("bottom_bar").getUnclippedBoundsInRoot()

            // Nothing sits under the system bars.
            assertTrue(
                "$tag: content starts at ${content.top}, under the ${topInset} status bar",
                content.top.value >= topInset.value - 0.5f
            )
            assertTrue(
                "$tag: bar ends at ${bar.bottom}, inside the ${navInset} navigation area",
                bar.bottom.value <= screen.bottom.value - navInset.value + 0.5f
            )

            // The bar never covers the content.
            assertTrue("$tag: bar overlaps the content", content.bottom.value <= bar.top.value + 0.5f)

            // Every label: one line, nothing cut, inside its own quarter of the bar.
            val cell = w / 4f
            for (item in BarItems) {
                val node = rule.onNodeWithText(item.label)
                node.assertIsDisplayed()
                node.assertSingleUnclippedLine()
                val b = node.getUnclippedBoundsInRoot()
                val bw = b.right.value - b.left.value
                assertTrue("$tag: «${item.label}» is ${bw}dp wide, its cell is ${cell}dp", bw <= cell + 0.5f)
                assertTrue(
                    "$tag: «${item.label}» leaves the bar",
                    b.left.value >= bar.left.value - 0.5f && b.right.value <= bar.right.value + 0.5f
                )
            }

            // The content stays inside its own box, and the bar stays inside the screen.
            val row = rule.onNodeWithTag("row_0").getUnclippedBoundsInRoot()
            assertTrue(
                "$tag: a content row overflows its parent",
                row.left.value >= content.left.value - 0.5f && row.right.value <= content.right.value + 0.5f
            )
            assertTrue("$tag: the bar overflows the screen", bar.right.value <= screen.right.value + 0.5f)
        }
    }

    @Test
    fun longContentStillScrollsOnTheNarrowestScreen() {
        case = Case(320, ThemeMode.LIGHT, 1.3f)
        mount()
        // The last row of a long page has to be reachable on the smallest phone with the largest text.
        rule.onNodeWithTag("long_content").performScrollToNode(hasTestTag("row_39"))
        rule.onNodeWithTag("row_39").assertIsDisplayed()
        // Scrolled to the end, the bar is still where it belongs and the last row is still above it.
        val bar = rule.onNodeWithTag("bottom_bar").getUnclippedBoundsInRoot()
        val last = rule.onNodeWithTag("row_39").getUnclippedBoundsInRoot()
        assertTrue("the last row ended up under the bar", last.bottom.value <= bar.top.value + 0.5f)
    }
}
