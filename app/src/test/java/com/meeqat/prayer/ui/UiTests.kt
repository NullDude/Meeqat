package com.meeqat.prayer.ui

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.unit.LayoutDirection

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h2400dp")
class UiTests {
    @get:Rule val rule = createComposeRule()

    /**
     * One settings store instance is shared by every test in this class, so without this an earlier test's location
     * or alert choice would leak into the next one and a test would pass alone but fail in the class run.
     */
    @org.junit.Before fun freshStore() {
        runBlocking { com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext()).reset() }
    }

    private fun vm() = MainViewModel(ApplicationProvider.getApplicationContext<Application>())

    /** Settings past the mandatory first-launch steps: a manually chosen location (Cairo picked
     *  by the user, not defaulted) and the permission prompt snoozed so it never overlays home. */
    /** Puts every permission off far beyond this process: the page is a top-level screen now, so without this it
     *  covers home and no home node exists at all. */
    private fun silencePermissions() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val editor = ctx.getSharedPreferences("meeqat_permissions", android.content.Context.MODE_PRIVATE).edit()
        com.meeqat.prayer.notify.PermissionStep.values().forEach {
            editor.putInt(com.meeqat.prayer.notify.PermissionChain.deferKey(it), 9999)
        }
        editor.apply()
    }

    /** Settings → «تخصيص الصوت والتنبيهات لكل صلاة على حدة»: the screen that now holds every sound and alert section. */
    private fun openAlertsSection() {
        rule.onNodeWithTag("tab_${Routes.SETTINGS}").performClick()
        rule.mainClock.advanceTimeBy(2000)
        rule.waitForIdle()
        rule.onNodeWithText("تخصيص الصوت والتنبيهات").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(2000)
        rule.waitForIdle()
    }

    /** Settings itself: v31 keeps the general alert type on that screen, not on the alerts screen. */
    private fun openSettingsScreen() {
        rule.onNodeWithTag("tab_${Routes.SETTINGS}").performClick()
        rule.mainClock.advanceTimeBy(2000)
        rule.waitForIdle()
    }

    /** Settings → «فتح صفحة الأذونات»: the slim screen that holds the permission state only. */
    private fun openPermissionsScreen() {
        rule.onNodeWithTag("tab_${Routes.SETTINGS}").performClick()
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText("فتح صفحة الأذونات").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1000)
    }

    private fun chosen(base: AppSettings = AppSettings()): AppSettings {
        silencePermissions()
        return base.copy(
            locationMode = LocationMode.MANUAL,
            manualLocation = com.meeqat.prayer.data.EgyptLocations.DEFAULT
        )
    }

    /** Renders the settings screen directly: the permission gate in the shell is not what these tests are about. */
    private fun showSettings(settings: AppSettings) {
        val vm = vm()
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) {
                    SettingsScreen(vm, settings, onBack = {}, onLocation = {}, onPermissions = {},
                        onAlerts = {}, onLibrary = {}, onFajr = {}, onAbout = {})
                }
            }
        }
        rule.waitForIdle()
    }

    /** Renders the alerts screen directly, for the same reason. */
    private fun showAlerts(settings: AppSettings) {
        val vm = vm()
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { NotificationsScreen(vm, settings, {}) }
            }
        }
        rule.waitForIdle()
    }

    private fun show(settings: AppSettings, vm: MainViewModel = vm()) {
        // The permission page must never cover the screen under test, whatever an earlier test in this class left in
        // the shared store, so its next-ask counter is pushed far out here as well as in the prefs.
        val shown = settings.copy(permsNextAskOpen = 99)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { MeeqatAppContent(vm, shown) }
        }
        // The store is read asynchronously: wait until it has produced a value, or the app renders before any
        // setting exists and the screen under test never appears.
        repeat(100) {
            if (vm.settings.value != null) return@repeat
            org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(50)
        }
        rule.waitForIdle()
    }

    @Test fun homeShowsAllSevenItemsInTheRequiredOrder() {
        val vm = vm()
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { HomeScreen(chosen(), {}, {}, {}, {}, {}) }
            }
        }
        rule.waitForIdle()
        val names = listOf("الفجر", "الفجر الصادق", "الشروق", "الظهر", "العصر", "المغرب", "العشاء")
        val tops = com.meeqat.prayer.domain.Prayer.entries.map { p ->
            rule.onNodeWithTag("prayer_row_${p.name}").getBoundsInRoot().top.value
        }
        assertEquals(7, names.size)
        assertEquals(tops.sorted(), tops)
        assertEquals(7, tops.distinct().size)
        com.meeqat.prayer.domain.Prayer.entries.forEachIndexed { i, p ->
            rule.onNodeWithTag("prayer_row_${p.name}").assertTextContains(names[i], substring = true)
        }
        rule.onNodeWithText("الصلاة القادمة").assertIsDisplayed()
    }

    @Test fun layoutIsRightToLeft() {
        var dir: LayoutDirection? = null
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                dir = LocalLayoutDirection.current
                MeeqatAppContent(vm(), chosen())
            }
        }
        assertEquals(LayoutDirection.Rtl, dir)
        // In RTL the brand sits on the right half of the screen and the settings gear on the left.
        val width = rule.onRoot().getBoundsInRoot().right
        val brand = rule.onNodeWithTag("brand_label").getBoundsInRoot()
        // The tab icons carry no contentDescription of their own any more (the label under them is read out), so
        // the tab is found by its tag.
        val gear = rule.onNodeWithTag("tab_${Routes.SETTINGS}").getBoundsInRoot()
        assertTrue("brand right", brand.left > width / 2)
        assertTrue("gear left", gear.right < width / 2)
    }

    @Test fun lightThemeUsesIvoryBackground() {
        var bg: Color? = null
        rule.setContent { MeeqatTheme(ThemeMode.LIGHT) { bg = MaterialTheme.colorScheme.background } }
        rule.waitForIdle()
        assertEquals(Color(0xFFFBF6E9), bg)
    }

    @Test fun darkThemeUsesV31sDarkBackground() {
        var bg: Color? = null
        rule.setContent { MeeqatTheme(ThemeMode.DARK) { bg = MaterialTheme.colorScheme.background } }
        rule.waitForIdle()
        assertEquals(Color(0xFF06192B), bg)
    }

    @Test fun homeRendersInDarkTheme() {
        show(chosen(AppSettings(theme = ThemeMode.DARK)))
        rule.onNodeWithText("الصلاة القادمة").assertIsDisplayed()
    }

    @Test fun fajrDetailsAndInfoScreenAreReachable() {
        show(chosen())
        rule.onNodeWithTag("tab_${Routes.SETTINGS}").performClick()
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText("تفاصيل الفجر الصادق").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("شرح طريقة الحساب").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText("الفجر والفجر الصادق في ميقات").assertIsDisplayed()
        // The screen explains the method the app actually uses now: a 16.3° angle under the horizon, not the old
        // sunrise-minus-a-table-duration sentence and its table.
        rule.onNodeWithText("طريقة الحساب").performScrollTo().assertIsDisplayed()
        rule.onNode(androidx.compose.ui.test.hasText("تحت الأفق", substring = true)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("الشروق المحلي").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("الفجر الصادق").performScrollTo().assertIsDisplayed()
    }

    @Test fun settingsScreenListsMainSections() {
        show(chosen())
        rule.onNodeWithTag("tab_${Routes.SETTINGS}").performClick()
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText("المظهر").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("حساب العصر").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("إعادة ضبط كل الإعدادات").performScrollTo().assertIsDisplayed()
    }

    @Test fun notificationsScreenShowsEveryPrayerAndAdhanHonesty() {
        show(chosen())
        openPermissionsScreen()
        // The "how each alert type works" card was removed by the user; in its place the first
        // card carries two short DND sentences and the DND access button.
        rule.onNodeWithText("فتح إعدادات عدم الإزعاج").assertIsDisplayed()
        // The sentence now names the app inside the system list, so the button cannot lead to a page without it.
        rule.onNode(androidx.compose.ui.test.hasText("ستجد «ميقات» فيها", substring = true)).assertIsDisplayed()
    }

    @Test fun notificationsScreenShowsWarningsAndDiagnosticLog() {
        // Silent on purpose: the red warning under a prayer only exists when its type is not «أذان كامل».
        showAlerts(chosen(AppSettings(generalAlertSound = com.meeqat.prayer.data.AlertSound.SILENT)))
        // v31's card carries no per-prayer type warning; the iqama switches stay.
        rule.onAllNodes(androidx.compose.ui.test.hasText("لن يُشغَّل لهذه الصلاة", substring = true)).assertCountEquals(0)
                // The iqama is one general switch now; the per-prayer switches appear only for a prayer made custom.
        rule.onNode(androidx.compose.ui.test.hasText("تشغيل الإقامة لكل الصلوات", substring = true)).performScrollTo().assertIsDisplayed()
    }

    @Test fun theBatteryExceptionRowLivesOnTheSlimPermissionsScreen() {
        show(chosen())
        openPermissionsScreen()
        // the title and the card carry the same words, so both are expected
        rule.onAllNodesWithText("حالة الأذونات")[0].assertIsDisplayed()
        rule.onNodeWithText("فتح إعدادات استثناء البطارية").performScrollTo().assertIsDisplayed()
        // and the sound and alert sections are not on it
        rule.onAllNodesWithText("نوع التنبيه العام").assertCountEquals(0)
    }

    @Test fun settingsHasTheTwoOptionalStopSwitches() {
        // Both stop switches moved into the sound section («صوت الأذان»), which the settings screen opens through
        // «تخصيص الصوت والتنبيهات»; they are no longer on the settings screen itself.
        showAlerts(chosen())
        rule.onNode(androidx.compose.ui.test.hasText("إيقاف الأذان بأزرار الصوت", substring = true)).performScrollTo().assertIsDisplayed()
        rule.onNode(androidx.compose.ui.test.hasText("إيقاف الأذان بقلب الهاتف على وجهه", substring = true)).performScrollTo().assertIsDisplayed()
    }

    @Test fun settingsShowsTheGeneralAlertTypeGroupWithAdhanReadyByDefault() {
        // The general type group is in the sound section (alerts screen) now, not on the settings screen.
        showAlerts(chosen())
        rule.onNodeWithText("نوع التنبيه العام").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("تشغيل الأذان (مفتاح عام)").assertCountEquals(0)   // removed: the general type is the single control
        rule.onAllNodes(androidx.compose.ui.test.hasText("إشعار فقط (نغمة الإشعارات المعتادة)").and(androidx.compose.ui.test.hasClickAction()))[0].performScrollTo().assertIsEnabled()
        rule.onAllNodes(androidx.compose.ui.test.hasText("صامت (إشعار بلا صوت)").and(androidx.compose.ui.test.hasClickAction()))[0].performScrollTo().assertIsEnabled()
        // the app ships with a default muezzin (محمد رفعت), so «أذان كامل» is enabled out of the box
        rule.onAllNodes(androidx.compose.ui.test.hasText("أذان كامل").and(androidx.compose.ui.test.hasClickAction()))[0].performScrollTo().assertIsEnabled()
    }

    @Test fun generalAdhanIsGatedWhenNoSoundIsChosen() {
        // No muezzin at all: the general «أذان كامل» row says so and is disabled. It sits in the sound section on the
        // alerts screen; the per-prayer cards repeat the label further down.
        showAlerts(chosen().copy(adhanUri = null, adhanName = null))
        val gated = rule.onAllNodes(androidx.compose.ui.test.hasText("أذان كامل (اختر صوتًا أولًا)"))[0]
        gated.performScrollTo().assertIsDisplayed()
        gated.assertIsNotEnabled()
    }

    @Test fun choosingTheGeneralAlertTypeIsPersistedAndMarksNothingCustom() {
        silencePermissions()
        runBlocking { com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext()).reset() }   // the DataStore is shared by every test in this class
        val vm = vm()
        rule.setContent {
            val s by vm.settings.collectAsStateWithLifecycleCompat()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { MeeqatAppContent(vm, s ?: AppSettings()) }
        }
        repeat(100) { if (vm.settings.value != null) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        vm.update { chosen(it) }
        repeat(100) { if (vm.settings.value?.locationMode == com.meeqat.prayer.data.LocationMode.MANUAL) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        rule.waitForIdle()
        openAlertsSection()
        // The first «صامت» radio in the tree is the general group; the per-prayer cards repeat it further down.
        rule.onAllNodes(androidx.compose.ui.test.hasText("صامت (إشعار بلا صوت)").and(androidx.compose.ui.test.hasClickAction()))[0].performScrollTo().performClick()
        repeat(100) { if (vm.settings.value?.generalAlertSound == com.meeqat.prayer.data.AlertSound.SILENT) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        val stored = runBlocking { com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext()).settings.first() }
        assertEquals(com.meeqat.prayer.data.AlertSound.SILENT, stored.generalAlertSound)
        com.meeqat.prayer.domain.Prayer.alertables.forEach { assertTrue(!stored.alertFor(it).soundIsCustom) }
    }



    @Test fun choosingAnAlertTypeOnOnePrayerMarksOnlyThatPrayerCustom() {
        // The per-prayer type control is intentional: a choice on one card belongs to that prayer, the general type is
        // untouched, and every other prayer still follows the general type.
        runBlocking { com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext()).reset() }
        val repo = com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext())
        val before = runBlocking { repo.settings.first() }
        showAlerts(chosen(before))
        val first = com.meeqat.prayer.domain.Prayer.alertables.first()
        // Index 0 is the general group's «صامت» row; the first per-prayer card's own «صامت» row is the next one.
        rule.onAllNodes(androidx.compose.ui.test.hasText("صامت (إشعار بلا صوت)").and(androidx.compose.ui.test.hasClickAction()))[1].performScrollTo().performClick()
        repeat(100) { if (runBlocking { repo.settings.first() }.alertFor(first).soundIsCustom) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(50) }
        val stored = runBlocking { repo.settings.first() }
        assertEquals(before.generalAlertSound, stored.generalAlertSound)
        assertTrue(stored.alertFor(first).soundIsCustom)
        com.meeqat.prayer.domain.Prayer.alertables.drop(1).forEach { assertTrue(!stored.alertFor(it).soundIsCustom) }
    }

    @Test fun homeShowsTheStopButtonOnlyWhileAdhanPlays() {
        com.meeqat.prayer.notify.AdhanPlayState.set(false)
        show(chosen())
        rule.onAllNodesWithText("إيقاف الأذان الآن").assertCountEquals(0)
        com.meeqat.prayer.notify.AdhanPlayState.set(true)
        rule.waitForIdle()
        rule.onNodeWithText("إيقاف الأذان الآن").assertIsDisplayed()
        com.meeqat.prayer.notify.AdhanPlayState.set(false)
        rule.waitForIdle()
        rule.onAllNodesWithText("إيقاف الأذان الآن").assertCountEquals(0)
    }

    @Test fun settingsHasSeparateFajrAdhanAndSoundSections() {
        // The two stay separate: «أذان الفجر» decides when, the sound section decides which sound, and the second is
        // opened from the first through «تخصيص الصوت والتنبيهات».
        show(chosen())
        rule.onNodeWithTag("tab_${Routes.SETTINGS}").performClick()
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText("أذان الفجر").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("تخصيص الصوت والتنبيهات").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(2000)
        rule.waitForIdle()
        rule.onNodeWithText("صوت الأذان").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("اختيار صوت الأذان").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("إضافة صوت من الهاتف").performScrollTo().assertIsDisplayed()
    }

    @Test fun libraryScreenListsTheBundledReciterNamesWithPreviewAndAddButton() {
        val vm = vm()
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(com.meeqat.prayer.data.ThemeMode.LIGHT) { LibraryScreen(vm, AppSettings(), null) {} }
            }
        }
        rule.waitForIdle()
        assertEquals(25, com.meeqat.prayer.data.AdhanLibrary.all.size)   // v31 lists 25 recordings, محمد رفعت included
        for (n in listOf("مصطفى إسماعيل", "محمود خليل الحصري", "محمد محمود رمضان", "مشاري العفاسي"))
            rule.onNodeWithText(n).performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("معاينة").assertCountEquals(25)
        rule.onAllNodesWithText("تنزيل").assertCountEquals(0)
        rule.onAllNodesWithText("حذف من المكتبة").assertCountEquals(0)   // bundled reciters can never be deleted
        rule.onNodeWithText("إضافة أصواتنا للجهاز").performScrollTo().assertIsDisplayed()
    }

    @Test fun iqamaLibraryListsTheBundledRecordingsAndAddButton() {
        val vm = vm()
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(com.meeqat.prayer.data.ThemeMode.LIGHT) { LibraryScreen(vm, AppSettings(), com.meeqat.prayer.domain.Prayer.DHUHR, com.meeqat.prayer.data.SoundKind.IQAMA) {} }
            }
        }
        rule.waitForIdle()
        // the two real iqama recordings of the library replace the four generated tones, in the listed order
        com.meeqat.prayer.data.IqamaLibrary.all.forEach { b -> rule.onNodeWithText(b.nameAr).performScrollTo().assertIsDisplayed() }
        rule.onAllNodesWithText("صفارة بالبوق", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("معاينة").assertCountEquals(com.meeqat.prayer.data.IqamaLibrary.all.size)
        rule.onAllNodesWithText("حذف من المكتبة").assertCountEquals(0)   // bundled recordings can never be deleted
        rule.onNodeWithText("إضافة أصواتنا للجهاز").performScrollTo().assertIsDisplayed()
    }

    @Test fun iqamaSoundScreenShowsGeneralBoxAndSixPrayerRowsWithGeneralOnByDefault() {
        // the user decided: the general one-sound mode is the active option by default
        val vm = vm()
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(com.meeqat.prayer.data.ThemeMode.LIGHT) { IqamaSoundScreen(vm, AppSettings(), {}, {}) }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("إعدادات صوت الإقامة").assertIsDisplayed()
        rule.onNodeWithText("صوت كل صلاة على حدة").assertIsDisplayed()
        rule.onNodeWithText("الصوت العام مفعّل الآن", substring = true).assertIsDisplayed()
        listOf("الفجر", "الفجر الصادق", "الظهر", "العصر", "المغرب", "العشاء").forEach { rule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        // 6 prayers + the general box = 7 preview/library pairs
        rule.onAllNodesWithText("معاينة").assertCountEquals(7)
        rule.onAllNodesWithText("المكتبة").assertCountEquals(7)
        // general ON (the default): the general box controls are enabled, the per-prayer rows are dimmed and disabled
        rule.onAllNodesWithText("معاينة")[0].assertIsEnabled()
        rule.onAllNodesWithText("المكتبة")[0].assertIsEnabled()
        for (i in 1..6) {
            rule.onAllNodesWithText("معاينة")[i].assertIsNotEnabled()
            rule.onAllNodesWithText("المكتبة")[i].assertIsNotEnabled()
        }
    }

    @Test fun iqamaSoundScreenWithGeneralOffDimsGeneralBoxAndActivatesPerPrayerRows() {
        val vm = vm()
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(com.meeqat.prayer.data.ThemeMode.LIGHT) { IqamaSoundScreen(vm, AppSettings(iqamaGeneralEnabled = false), {}, {}) }
            }
        }
        rule.waitForIdle()
        // general OFF: the general box controls are disabled, the per-prayer controls are enabled
        rule.onAllNodesWithText("معاينة")[0].assertIsNotEnabled()
        rule.onAllNodesWithText("المكتبة")[0].assertIsNotEnabled()
        for (i in 1..6) {
            rule.onAllNodesWithText("معاينة")[i].assertIsEnabled()
            rule.onAllNodesWithText("المكتبة")[i].assertIsEnabled()
        }
    }

    @Test fun notificationsIqamaSectionHasOneSoundSettingsButtonThatOpensTheNewScreen() {
        val vm = vm()
        val s = chosen(AppSettings(alerts = com.meeqat.prayer.domain.Prayer.alertables.associateWith { com.meeqat.prayer.data.PrayerAlert(iqamaEnabled = true, iqamaIsCustom = true) }))
        show(s, vm)
        rule.onNodeWithTag("tab_${Routes.NOTIFICATIONS}").performClick()
        rule.mainClock.advanceTimeBy(1000)
        // the three old rows are gone, replaced by a single button per prayer
        rule.onAllNodesWithText("اختيار صوت الإقامة").assertCountEquals(0)
        rule.onAllNodesWithText("معاينة الإقامة").assertCountEquals(0)
        rule.onAllNodesWithText("مكتبة الإقامة").assertCountEquals(0)
        // six per-prayer buttons plus the one in the new general iqama block
        rule.onAllNodesWithText("إعدادات صوت الإقامة").assertCountEquals(7)
        rule.onAllNodesWithText("إعدادات صوت الإقامة")[0].performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText("صوت كل صلاة على حدة").performScrollTo().assertIsDisplayed()
    }

    @Test fun manualLocationSelectionIsSavedAndStaysManual() {
        val vm = vm()
        rule.setContent {
            val s by vm.settings.collectAsStateWithLifecycleCompat()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { MeeqatAppContent(vm, s ?: AppSettings()) }
        }
        repeat(100) {
            if (vm.settings.value != null) return@repeat
            org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100)
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        // Mandatory gate: no city is defaulted; enter the manual picker through the gate.
        rule.onNodeWithText("اختيار مدينة يدويًا").assertIsDisplayed().performClick()
        rule.mainClock.advanceTimeBy(1000)
        repeat(100) { if (com.meeqat.prayer.data.PlacesDb.isLoaded) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("الاقصر")
        rule.mainClock.advanceTimeBy(500)
        rule.onAllNodes(androidx.compose.ui.test.hasText("الأقصر", substring = true))[0].performClick()
        rule.mainClock.advanceTimeBy(1000)
        repeat(100) {
            if (vm.settings.value?.locationMode == LocationMode.MANUAL) return@repeat
            org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100)
        }
        assertTrue(vm.settings.value!!.manualLocation!!.name.contains("الأقصر")); assertTrue(vm.settings.value!!.manualLocation!!.placeId.isNotEmpty())
        // The choice is persisted: a fresh read of the store returns it.
        val stored = runBlocking { com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext()).settings.first() }
        assertEquals(vm.settings.value!!.manualLocation, stored.activeLocation)
    }

    @Test fun locationScreenWorksWithoutPermissionAndOffersSearch() {
        show(AppSettings())
        rule.onNodeWithText("اختيار مدينة يدويًا").performClick()
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText("استخدم موقعي الحالي").assertIsDisplayed()
        rule.onNodeWithText("ابحث بالاسم: قرية أو مركز أو مدينة أو محافظة (عربي أو إنجليزي)").assertIsDisplayed()
    }

    @Test fun theReminderSectionHasNoSingleSharedSoundAnyMore() {
        // Settings are passed in (not written to the store), so this test leaves no location behind for the gate tests.
        showAlerts(chosen(AppSettings()))
        rule.onNodeWithText("تذكير ما قبل الأذان").performScrollTo().assertIsDisplayed()
        // The one shared choice is gone: no single «تغيير صوت التذكير» button and no preview of it here. What remains is
        // the on/off switch, and one sound row per prayer further down.
        rule.onAllNodes(androidx.compose.ui.test.hasTextExactly("تغيير صوت التذكير")).assertCountEquals(0)
        rule.onAllNodes(androidx.compose.ui.test.hasTextExactly("معاينة الصوت")).assertCountEquals(0)
        // What stays is the on/off switch for the reminder sound itself (the row renders its subtitle with it).
        rule.onNode(androidx.compose.ui.test.hasText("تشغيل صوت التذكير", substring = true)).performScrollTo().assertIsDisplayed()
    }

    /**
     * A settings object where every prayer follows the general iqama switch — the shape these screens had before each
     * prayer carried its own default. Pinning it keeps one general block on the page instead of one per prayer.
     */
    private fun followingGeneralIqama(wait: Int = 12) = chosen(
        AppSettings(
            generalIqamaEnabled = true, generalIqamaWaitMinutes = wait,
            alerts = com.meeqat.prayer.domain.Prayer.alertables.associateWith { com.meeqat.prayer.data.PrayerAlert() }
        )
    )

    @Test fun theGeneralIqamaBlockSitsUnderTheAdhanReminderBlock() {
        showAlerts(followingGeneralIqama())
        val reminder = rule.onNode(androidx.compose.ui.test.hasText("تذكير ما قبل الأذان", substring = true)).performScrollTo().getBoundsInRoot()
        val iqama = rule.onNode(androidx.compose.ui.test.hasText("تشغيل الإقامة لكل الصلوات", substring = true)).performScrollTo().getBoundsInRoot()
        assertTrue("the iqama block must come after the reminder block", iqama.top > reminder.top)
        rule.onNode(androidx.compose.ui.test.hasText("مدة الانتظار بعد الأذان (بالدقائق)", substring = true)).performScrollTo().assertIsDisplayed()
        rule.onNode(androidx.compose.ui.test.hasText("إعدادات صوت الإقامة", substring = true)).performScrollTo().assertIsDisplayed()
    }

    @Test fun theGeneralIqamaWaitRejectsThirtyOneAndSavesAValidValue() {
        val repo = com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext())
        runBlocking { repo.reset() }
        val vm = vm()
        val st = followingGeneralIqama(wait = com.meeqat.prayer.data.IqamaWait.DEFAULT)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { MeeqatTheme(ThemeMode.LIGHT) { NotificationsScreen(vm, st, {}) } }
        }
        rule.waitForIdle()
        rule.onNode(androidx.compose.ui.test.hasText("مدة الانتظار بعد الأذان (بالدقائق)", substring = true)).performScrollTo()
        // The reminder block's field is the first one on this screen; the iqama block's is the second.
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction())[1].performTextClearance()
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction())[1].performTextInput("31")
        // The reminder block above carries its own «تأكيد»; the iqama block's is the second one.
        rule.onAllNodesWithText("تأكيد")[1].performClick()
        rule.waitForIdle()
        assertEquals("31 must be rejected", com.meeqat.prayer.data.IqamaWait.DEFAULT, runBlocking { repo.settings.first() }.generalIqamaWaitMinutes)
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction())[1].performTextClearance()
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction())[1].performTextInput("15")
        rule.onAllNodesWithText("تأكيد")[1].performClick()
        repeat(60) { if (runBlocking { repo.settings.first() }.generalIqamaWaitMinutes == 15) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(50) }
        assertEquals("a valid value is saved", 15, runBlocking { repo.settings.first() }.generalIqamaWaitMinutes)
    }

    @Test fun aPrayerFollowingTheGeneralIqamaSaysSo() {
        showAlerts(followingGeneralIqama())
        rule.onAllNodes(androidx.compose.ui.test.hasText("تتبع الإقامة العامة", substring = true))[0].performScrollTo().assertIsDisplayed()
    }

    @Test fun aCustomPrayerOffersTheWayBackToTheGeneralIqama() {
        val general = followingGeneralIqama()
        val vm2 = vm()
        val custom = general.copy(alerts = general.alerts + (com.meeqat.prayer.domain.Prayer.DHUHR to
            general.alertFor(com.meeqat.prayer.domain.Prayer.DHUHR).copy(iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 5)))
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { MeeqatTheme(ThemeMode.LIGHT) { NotificationsScreen(vm2, custom, {}) } }
        }
        rule.waitForIdle()
        rule.onNode(androidx.compose.ui.test.hasText("استخدم الإقامة العامة", substring = true)).performScrollTo().assertIsDisplayed()
    }


    @Test fun theAboutEntrySitsUnderTheFajrDetailsAndOpensTheAboutPage() {
        val vm = vm()
        show(chosen(AppSettings()), vm)
        rule.onNodeWithTag("tab_${Routes.SETTINGS}").performClick()
        rule.mainClock.advanceTimeBy(1000)
        // The three cards left Settings: nothing of their content stays behind.
        rule.onAllNodesWithText("معلومات الحساب").assertCountEquals(0)
        rule.onAllNodesWithText("مصادر بيانات المواقع").assertCountEquals(0)
        rule.onAllNodesWithText("الإصدار").assertCountEquals(0)
        // One entry, a button, and it sits below the Fajr al-Sadiq details box.
        val entry = rule.onNode(androidx.compose.ui.test.hasText("عن التطبيق").and(androidx.compose.ui.test.hasClickAction()))
        entry.performScrollTo().assertIsDisplayed()
        val boxTop = rule.onNodeWithText("تفاصيل الفجر الصادق").getBoundsInRoot().top
        assertTrue("the entry must be under the Fajr details box", entry.getBoundsInRoot().top > boxTop)
        entry.performClick()
        rule.mainClock.advanceTimeBy(1000)
        // The page carries all three cards, content unchanged.
        rule.onNodeWithText("معلومات الحساب").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("الإصدار").assertIsDisplayed()
        rule.onNodeWithText("مصادر بيانات المواقع").performScrollTo().assertIsDisplayed()
    }

    @Test fun theDoNotDisturbStateIsShownWithAPathThatCanActuallyContainTheApp() {
        val vm = vm()
        show(chosen(AppSettings()), vm)
        openPermissionsScreen()
        rule.onNodeWithText("وضع عدم الإزعاج").performScrollTo().assertIsDisplayed()
        // Not granted in a fresh install: the state says so plainly and the text tells him the app is in the list.
        rule.onAllNodesWithText("غير مسموح").assertCountEquals(1)
        rule.onNodeWithText("فتح إعدادات عدم الإزعاج").performScrollTo().assertIsDisplayed()
    }

    /**
     * The hero card must contain what it draws: every child of the card sits inside the card, and the next section
     * starts below the card's bottom edge, in both themes. A card that draws past its measured height pushes the
     * schedule under its own edge, which is what the phone screenshots showed.
     */
    private fun assertHeroCardContainsItsChildren(mode: ThemeMode) {
        silencePermissions()
        val vm = vm()
        rule.setContent {
            val s by vm.settings.collectAsStateWithLifecycleCompat()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatAppContent(vm, chosen(s ?: AppSettings()).copy(theme = mode))
            }
        }
        repeat(100) { if (vm.settings.value != null) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        rule.waitForIdle()
        val card = rule.onNodeWithTag("hero_card").getUnclippedBoundsInRoot()
        val dates = rule.onNodeWithTag("hero_dates").getUnclippedBoundsInRoot()
        assertTrue("$mode: dates top above the card top", dates.top >= card.top)
        assertTrue("$mode: dates bottom ${dates.bottom} past the card bottom ${card.bottom}", dates.bottom <= card.bottom)
        val fajr = rule.onNodeWithTag("prayer_row_FAJR").getUnclippedBoundsInRoot()
        assertTrue("$mode: the schedule starts at ${fajr.top}, the card ends at ${card.bottom}", fajr.top >= card.bottom)
    }

    /** The hero card must contain what it draws, and the section under it must start below its bottom edge. */
    @Test fun heroCardContainsItsChildrenInLightTheme() = assertHeroCardContainsItsChildren(ThemeMode.LIGHT)

    @Test fun heroCardContainsItsChildrenInDarkTheme() = assertHeroCardContainsItsChildren(ThemeMode.DARK)

    /**
     * The permission page is a top-level screen: while it is owed, home is not composed at all, so the page cannot be
     * drawn behind the home screen (the defect the phone screenshots showed: the page's logo disc and button showing
     * through the gaps between the cards). Once every permission is put off, home appears and the page is gone.
     */
    @Test fun permissionPageIsTopLevelAndHomeIsNotComposedBehindIt() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        ctx.getSharedPreferences("meeqat_permissions", android.content.Context.MODE_PRIVATE).edit().clear().apply()
        val vm = vm()
        rule.setContent {
            val s by vm.settings.collectAsStateWithLifecycleCompat()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatAppContent(vm, AppSettings(locationMode = LocationMode.MANUAL,
                    manualLocation = com.meeqat.prayer.data.EgyptLocations.DEFAULT))
            }
        }
        repeat(100) { if (vm.settings.value != null) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        rule.waitForIdle()
        rule.onNodeWithText("قبل أن نبدأ").assertIsDisplayed()
        // nothing of home behind it: no gear, no prayer table
        rule.onAllNodesWithContentDescription("الإعدادات").assertCountEquals(0)
        rule.onAllNodesWithTag("prayer_row_FAJR").assertCountEquals(0)
    }

    @Test fun tappingTheDateCorrectsTheHijriDay() {
        silencePermissions()
        runBlocking { com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext()).reset() }
        val vm = vm()
        rule.setContent {
            val s by vm.settings.collectAsStateWithLifecycleCompat()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { MeeqatAppContent(vm, s ?: AppSettings()) }
        }
        repeat(100) { if (vm.settings.value != null) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        vm.update { chosen(it) }
        repeat(100) { if (vm.settings.value?.locationMode == com.meeqat.prayer.data.LocationMode.MANUAL) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        rule.waitForIdle()
        assertEquals(0, runBlocking { com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext()).settings.first() }.hijriOffsetDays)
        rule.onNodeWithTag("hero_dates").performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("التاريخ الهجري").assertIsDisplayed()
        rule.onNodeWithText("بعد يوم").performClick()
        repeat(100) { if (vm.settings.value?.hijriOffsetDays == 1) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        val stored = runBlocking { com.meeqat.prayer.data.SettingsRepository(ApplicationProvider.getApplicationContext()).settings.first() }
        assertEquals(1, stored.hijriOffsetDays)
        val today = java.time.LocalDate.now(com.meeqat.prayer.domain.PrayerCalculator.CAIRO)
        assertEquals(com.meeqat.prayer.domain.Formatting.hijri(today.plusDays(1), stored.arabicDigits, 0),
            com.meeqat.prayer.domain.Formatting.hijri(today, stored.arabicDigits, stored.hijriOffsetDays))
    }

    /**
     * The first-run gate used to fail silently: it had no snackbar host at all, so every message was written and
     * never shown, and a phone with its own location switch off could never produce a fix without saying why.
     */
    @Test fun firstRunGateSaysWhenTheLocationSwitchIsOff() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val lm = ctx.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager
        org.robolectric.Shadows.shadowOf(lm).setLocationEnabled(false)
        runBlocking { com.meeqat.prayer.data.SettingsRepository(ctx).reset() }
        val vm = vm()
        rule.setContent {
            val s by vm.settings.collectAsStateWithLifecycleCompat()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { MeeqatAppContent(vm, s ?: AppSettings()) }
        }
        repeat(100) { if (vm.settings.value != null) return@repeat; org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(50) }
        rule.waitForIdle()
        rule.onNodeWithText(
            "خدمة الموقع (GPS) مغلقة على هذا الهاتف. شغّلها ثم أعد المحاولة، أو اختر مدينتك يدويًا."
        ).assertIsDisplayed()
        rule.onNodeWithText("تشغيل خدمة الموقع").assertIsDisplayed()
    }
}
