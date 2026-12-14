package com.meeqat.prayer

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.notify.DiagLog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented UI checks of the alerts page on a real Android runtime (emulator or device).
 * They run on the debug variant (applicationId com.meeqat.prayer, debug-signed) and change only the app's own settings.
 */
@RunWith(AndroidJUnit4::class)
class AlertsInstrumentedTest {
    @get:Rule val rule = createEmptyComposeRule()
    private lateinit var ctx: Context
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().targetContext
        runBlocking { SettingsRepository(ctx).reset() }
        DiagLog.clear(ctx)
    }
    @After fun tearDown() { scenario?.close(); runBlocking { SettingsRepository(ctx).reset() } }

    private fun seed(f: (AppSettings) -> AppSettings) = runBlocking { SettingsRepository(ctx).update(f) }

    private fun launchAlerts() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("التنبيهات").performClick()
        rule.waitForIdle()
    }

    @Test fun alertsPageShowsPermissionStateWarnings() {
        launchAlerts()
        rule.onNodeWithText("حالة الأذونات").assertIsDisplayed()
        rule.onAllNodes(hasText("لن يُشغَّل لهذه الصلاة", substring = true))[0].performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("فتح إعدادات استثناء البطارية").performScrollTo().assertIsDisplayed()
    }

    @Test fun iqamaSectionIsAvailableWhenNoAdhanPlays() {
        seed { it.copy(generalAlertSound = com.meeqat.prayer.data.AlertSound.SILENT, alerts = it.alerts + (Prayer.DHUHR to it.alertFor(Prayer.DHUHR).copy(iqamaEnabled = true))) }
        launchAlerts()
        assertTrue(rule.onAllNodes(hasTextExactly("تشغيل الإقامة")).fetchSemanticsNodes().size >= 5)
        rule.onNodeWithText("إعدادات صوت الإقامة").performScrollTo().assertIsDisplayed()
    }

    @Test fun iqamaLibraryFromTheSoundSettingsListsTheTemporaryTones() {
        seed { it.copy(alerts = it.alerts + (Prayer.DHUHR to it.alertFor(Prayer.DHUHR).copy(iqamaEnabled = true))) }
        launchAlerts()
        rule.onNodeWithText("إعدادات صوت الإقامة").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("صوت إقامة واحد لكل الصلوات").assertIsDisplayed()
        // the general mode is on by default (the user's decision), so the general box's library button is the active one
        rule.onAllNodesWithText("المكتبة")[0].performScrollTo().performClick()
        rule.waitForIdle()
        val names = com.meeqat.prayer.data.IqamaLibrary.all.map { it.nameAr }
        assertEquals(2, names.size)
        names.forEach { n ->
            assertFalse(n, n.contains("نغمة تجريبية"))
            assertTrue("missing: $n", rule.onAllNodes(hasText(n, substring = true)).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test fun iqamaWaitIsSavedAndSurvivesRestart() {
        seed { it.copy(alerts = it.alerts + (Prayer.DHUHR to it.alertFor(Prayer.DHUHR).copy(iqamaEnabled = true, iqamaWaitMinutes = 7))) }
        launchAlerts()
        val field = rule.onNode(hasSetTextAction())
        field.performScrollTo(); field.performTextClearance(); field.performTextInput("13")
        rule.onNodeWithText("حفظ المدة").performScrollTo().performClick()
        rule.waitUntil(5_000) { runBlocking { SettingsRepository(ctx).current() }.alertFor(Prayer.DHUHR).iqamaWaitMinutes == 13 }
        scenario?.close()
        launchAlerts()
        assertEquals(13, runBlocking { SettingsRepository(ctx).current() }.alertFor(Prayer.DHUHR).iqamaWaitMinutes)
        rule.onNode(hasSetTextAction()).performScrollTo().assertIsDisplayed()
    }

    @Test fun fivePrayerIqamaSettingsAreIndependent() {
        seed { it.copy(alerts = it.alerts +
            (Prayer.DHUHR to it.alertFor(Prayer.DHUHR).copy(iqamaEnabled = true, iqamaWaitMinutes = 7)) +
            (Prayer.ASR to it.alertFor(Prayer.ASR).copy(iqamaEnabled = true, iqamaWaitMinutes = 21))) }
        launchAlerts()
        val s = runBlocking { SettingsRepository(ctx).current() }
        assertEquals(7, s.alertFor(Prayer.DHUHR).iqamaWaitMinutes); assertEquals(21, s.alertFor(Prayer.ASR).iqamaWaitMinutes)
        assertEquals(false, s.alertFor(Prayer.MAGHRIB).iqamaEnabled)
        assertEquals(2, rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
    }
}
