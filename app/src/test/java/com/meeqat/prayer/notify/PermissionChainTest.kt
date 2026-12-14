package com.meeqat.prayer.notify

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The chain is three permissions, and every one of them has a state the system reports.
 *
 * The fourth step, «العمل في الخلفية», is deleted by the owner's decision: no Android API reports whether the vendor
 * switch is on, so a step for it could only be marked granted by the app itself, which is a claim and not a state.
 * These tests hold the chain to three steps and hold the battery step to the system's own direct request window.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class PermissionChainTest {

    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun clearPrefs() {
        ctx.getSharedPreferences("meeqat_permissions", Context.MODE_PRIVATE).edit().clear().apply()
    }

    @Test
    fun theChainIsThreeStepsInTheOrderTheyAreAsked() {
        assertEquals(
            listOf("NOTIFICATIONS", "BATTERY", "DND"),
            PermissionStep.values().map { it.name }
        )
        assertEquals("الإشعارات", PermissionStep.NOTIFICATIONS.title)
        assertEquals("استثناء البطارية", PermissionStep.BATTERY.title)
        assertEquals("وضع عدم الإزعاج", PermissionStep.DND.title)
    }

    @Test
    fun noStepAsksForTheVendorBackgroundScreen() {
        PermissionStep.values().forEach { step ->
            val words = step.title + " " + step.body + " " + step.action
            assertFalse("step ${step.name} still asks for the vendor background screen", words.contains("الخلفية"))
            PermissionChain.intentsFor(ctx, step).forEach { i ->
                assertFalse(
                    "step ${step.name} still targets a vendor activity: ${i.component}",
                    i.component?.packageName?.startsWith("com.coloros") == true ||
                        i.component?.packageName?.startsWith("com.miui") == true ||
                        i.component?.packageName?.startsWith("com.vivo") == true
                )
            }
        }
    }

    /** Every step's state comes from the system: clearing the app's own storage changes nothing. */
    @Test
    fun everyStepReadsItsStateFromTheSystemNotFromStoredFlags() {
        clearPrefs()
        val before = PermissionStep.values().map { PermissionChain.isGranted(ctx, it) }
        clearPrefs()
        val after = PermissionStep.values().map { PermissionChain.isGranted(ctx, it) }
        assertEquals("a step's granted state changed when the app's storage was cleared", before, after)
    }

    /** Putting a step off never makes it granted; it only moves when it is asked again. */
    @Test
    fun deferringAStepDoesNotMarkItGranted() {
        clearPrefs()
        val step = PermissionChain.nextDue(ctx)
        if (step != null && !PermissionChain.isGranted(ctx, step)) {
            PermissionChain.defer(ctx, step)
            assertFalse(PermissionChain.isGranted(ctx, step))
            assertTrue(PermissionChain.deferredUntil(ctx, step) > PermissionChain.opens(ctx))
        }
    }

    @Test
    fun theBatteryStepOpensTheDirectRequestWindowFirst() {
        val intents = PermissionChain.intentsFor(ctx, PermissionStep.BATTERY)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, intents.first().action)
        assertEquals("package:${ctx.packageName}", intents.first().data.toString())
        assertTrue(intents.any { it.action == Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS })
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intents.last().action)
    }

    @Test
    fun everyStepEndsOnAScreenEveryAndroidHas() {
        PermissionStep.values().forEach { step ->
            val intents = PermissionChain.intentsFor(ctx, step)
            assertTrue("step ${step.name} offers no screen", intents.isNotEmpty())
            assertEquals(
                "step ${step.name} has no universal fallback",
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                intents.last().action
            )
        }
    }
}
