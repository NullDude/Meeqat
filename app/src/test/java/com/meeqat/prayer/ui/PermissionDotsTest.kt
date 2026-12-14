package com.meeqat.prayer.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.notify.PermissionChain
import com.meeqat.prayer.notify.PermissionStep
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The chain is always the same three permissions: three dots, and the counter is the place of the step being asked
 * among them. On his phone the row drew four dots while the counter said «1 من 1», because the counter counted only
 * the permissions still owed.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h900dp")
class PermissionDotsTest {
    @get:Rule val rule = createComposeRule()

    private fun freshPage() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        ctx.getSharedPreferences("meeqat_permissions", android.content.Context.MODE_PRIVATE).edit().clear().apply()
        rule.setContent { MeeqatTheme(ThemeMode.DARK) { PermissionPage(onFinished = {}) } }
        rule.waitForIdle()
    }

    @Test fun thereIsOneDotPerPermissionAndTheCounterFollowsTheStep() {
        freshPage()
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val step = PermissionChain.nextDue(ctx)!!
        rule.onAllNodesWithTag("perm_dot_0").assertCountEquals(1)
        // three steps, so three dots and no fourth: the vendor background step is gone
        rule.onAllNodesWithTag("perm_dot_2").assertCountEquals(1)
        rule.onAllNodesWithTag("perm_dot_3").assertCountEquals(0)
        rule.onNodeWithText("${step.ordinal + 1} من ${PermissionStep.values().size}").assertExists()
        // the current step is the bigger dot and sits at its own index; every other dot is the same small size
        val bounds = PermissionStep.values().indices.map { rule.onNodeWithTag("perm_dot_$it").getUnclippedBoundsInRoot() }
        val currentWidth = bounds[step.ordinal].right - bounds[step.ordinal].left
        bounds.forEachIndexed { i, b ->
            if (i != step.ordinal) assertTrue("dot $i is not smaller than the current one", (b.right - b.left) < currentWidth)
        }
    }

    /**
     * The defect he hit: opening the settings screen and coming back moved the chain on even when nothing was granted.
     * Tapping the button must not advance by itself; the page stays on the same permission while it is ungranted.
     */
    @Test fun anUngrantedPermissionKeepsThePageOnTheSameStep() {
        freshPage()
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val step = PermissionChain.nextDue(ctx)!!
        if (PermissionChain.isGranted(ctx, step)) return
        rule.onNodeWithText(step.title).assertExists()
        rule.onNodeWithText(step.action).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(step.title).assertExists()
        rule.onNodeWithText("${step.ordinal + 1} من ${PermissionStep.values().size}").assertExists()
    }

    /** «لاحقًا» still defers this one permission and moves on, as before. */
    @Test fun laterStillDefersAndMovesOn() {
        freshPage()
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val step = PermissionChain.nextDue(ctx)!!
        rule.onNodeWithText("لاحقًا").performClick()
        rule.waitForIdle()
        assert(PermissionChain.deferredUntil(ctx, step) > PermissionChain.opens(ctx)) { "not deferred" }
    }
}
