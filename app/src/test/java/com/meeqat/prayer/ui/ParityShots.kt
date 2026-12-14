package com.meeqat.prayer.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.SemanticsNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.ui.theme.MeeqatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders OUR screens in the JVM at his phone's grid, one PNG per screen, named after the step the
 * on-device walk uses (build__05-home.png pairs with orig__05-home.png).
 *
 * This is the comparison path that does not need an emulator: the emulator has died mid-walk three
 * times, and this side never needed a device in the first place. The renders come from the real
 * Compose tree, so layout, spacing, colours, sizes and wording are exact; only the font raster can
 * differ from the phone.
 *
 * Each capture also writes bounds__<step>.txt: every text and content-description node with its box
 * in pixels at 320 dpi, which is the same measurement the UI dump gives on the device.
 *
 * realme C11 2021 is 720x1600 at density 320, which is w360dp-h800dp-xhdpi.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ParityShots {
    @get:Rule val rule = createComposeRule()

    private val outDir = File("build/outputs/screens").apply { mkdirs() }
    private val log = StringBuilder()

    private fun note(msg: String) {
        log.append(msg).append('\n')
        println("PARITY $msg")
    }

    private fun idle() {
        try { rule.waitForIdle() } catch (e: Throwable) { note("waitForIdle: ${e.javaClass.simpleName}") }
    }

    /** Draws the window into a PNG and writes every labelled node's box beside it. */
    private fun capture(step: String) {
        idle()
        phoneInsets()
        val decor = (rule as AndroidComposeTestRule<*, *>).activity.window.decorView
        // Where the app's own window ends and the decor carries on: this is what decides whether a strip at the
        // foot of a capture is our app reserving an inset or the phone's navigation bar that the JVM does not draw.
        val content = decor.findViewById<android.view.ViewGroup>(android.R.id.content)
        note("decor ${decor.width}x${decor.height} content ${content.width}x${content.height}" +
            " child ${content.getChildAt(0)?.let { "${it.width}x${it.height}" } ?: "none"}")
        val view = decor.rootView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        File(outDir, "render__$step.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val rows = StringBuilder()
        fun walk(n: SemanticsNode) {
            val cfg = n.config
            val parts = mutableListOf<String>()
            if (SemanticsProperties.Text in cfg) cfg[SemanticsProperties.Text].forEach { parts.add(it.text.trim()) }
            if (SemanticsProperties.ContentDescription in cfg) parts.addAll(cfg[SemanticsProperties.ContentDescription])
            if (SemanticsProperties.EditableText in cfg) parts.add(cfg[SemanticsProperties.EditableText].text.trim())
            val label = parts.filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { null }
            if (label != null) {
                val r = n.boundsInRoot
                rows.append(label.replace('\t', ' ').replace('\n', ' ')).append('\t')
                    .append("${r.left.toInt()},${r.top.toInt()},${r.width.toInt()},${r.height.toInt()}")
                    .append('\n')
            }
            n.children.forEach { walk(it) }
        }
        walk(rule.onRoot().fetchSemanticsNode())
        File(outDir, "bounds__$step.txt").writeText(rows.toString())
        note("captured $step ${bmp.width}x${bmp.height} labels=${rows.lines().count { it.isNotBlank() }}")
    }

    private fun show(block: @Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) { block() }
            }
        }
        idle()
    }

    private fun ctx() = ApplicationProvider.getApplicationContext<android.app.Application>()

    /** His phone has a 48 px status bar and a navigation bar; the JVM window reports neither. */
    private var insetsDone = false
    private fun phoneInsets() {
        if (insetsDone) return
        insetsDone = true
        try {
            val activity = (rule as AndroidComposeTestRule<*, *>).activity
            val bars = androidx.core.view.WindowInsetsCompat.Builder()
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars(),
                    androidx.core.graphics.Insets.of(0, 48, 0, 48))
                .build()
            androidx.core.view.ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, bars)
            idle()
            note("phone insets dispatched")
        } catch (e: Throwable) {
            note("insets failed: ${e.javaClass.simpleName}")
        }
    }

    /** Notifications allowed, exact alarms allowed: the state his phone is in, so the pair carries no banner. */
    private fun grantNotifications() {
        try {
            org.robolectric.Shadows.shadowOf(ctx()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            note("notifications granted")
        } catch (e: Throwable) {
            note("grant failed: ${e.javaClass.simpleName}")
        }
        try {
            val am = ctx().getSystemService(android.app.AlarmManager::class.java)
            val shadow = org.robolectric.Shadows.shadowOf(am)
            shadow.javaClass.getMethod("setCanScheduleExactAlarms", Boolean::class.javaPrimitiveType)
                .invoke(shadow, true)
        } catch (e: Throwable) {
            note("exact alarm shadow failed: ${e.javaClass.simpleName}")
        }
    }

    /** Robolectric: let the main looper run, and give background work (the places database) a moment. */
    private fun pump(ms: Long = 250) {
        repeat(2) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        try { Thread.sleep(ms) } catch (e: InterruptedException) { }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    /** Waits for a copy of the label that sits below minY, so a list row is not confused with a header. */
    private fun waitForBelow(label: String, minY: Int, substring: Boolean = false, tries: Int = 80): Boolean {
        repeat(tries) {
            val all = rule.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes()
            if (all.any { it.boundsInRoot.top > minY }) return true
            pump(250)
        }
        note("never below ${minY}px: $label")
        return false
    }

    private fun waitForText(label: String, substring: Boolean = false, tries: Int = 40): Boolean {
        repeat(tries) {
            if (rule.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()) return true
            pump(200)
        }
        note("never appeared: $label")
        return false
    }

    /** Taps the copy of a label that sits lowest on the screen, so a list row is not confused with a header. */
    private fun tapBelow(label: String, minY: Int, substring: Boolean = false): Boolean {
        return try {
            val nodes = rule.onAllNodesWithText(label, substring = substring)
            val all = nodes.fetchSemanticsNodes()
            val idx = all.indexOfFirst { it.boundsInRoot.top > minY }
            if (idx < 0) { note("nothing below ${minY}px: $label"); false }
            else { nodes[idx].performClick(); pump(); note("tapped $label at y=${all[idx].boundsInRoot.top.toInt()}"); true }
        } catch (e: Throwable) {
            note("tap failed: $label ${e.javaClass.simpleName}"); false
        }
    }

    /** Puts the given steps out of the way, so the permission page opens on the one after them. */
    private fun seedDeferred(vararg steps: com.meeqat.prayer.notify.PermissionStep) {
        val editor = ctx().getSharedPreferences("meeqat_permissions", android.content.Context.MODE_PRIVATE).edit()
        steps.forEach { editor.putInt(com.meeqat.prayer.notify.PermissionChain.deferKey(it), 9999) }
        editor.apply()
    }

    private fun seedPermissionsSeen() {
        val editor = ctx().getSharedPreferences("meeqat_permissions", android.content.Context.MODE_PRIVATE).edit()
        com.meeqat.prayer.notify.PermissionStep.values().forEach {
            editor.putInt(com.meeqat.prayer.notify.PermissionChain.deferKey(it), 9999)
        }
        editor.apply()
    }


    /** The app's own home screen inside the shell, so the bottom bar is in the picture. */
    private fun homeShell() {
        // Nothing owed: the permission page is skipped the way it is on a phone that has been through it,
        // and notifications are allowed, which is the state his phone was in when he captured home.
        seedPermissionsSeen()
        grantNotifications()
        val vm = MainViewModel(ctx())
        val settings = AppSettings(
            locationMode = LocationMode.MANUAL,
            manualLocation = com.meeqat.prayer.data.EgyptLocations.DEFAULT,
            theme = ThemeMode.LIGHT
        )
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatAppContent(vm, settings)
            }
        }
        idle()
    }

    private fun tapFirst(label: String, substring: Boolean = false): Boolean {
        return try {
            val nodes = rule.onAllNodesWithText(label, substring = substring)
            if (nodes.fetchSemanticsNodes().isEmpty()) { note("not found: $label"); false } else {
                nodes[0].performClick(); rule.waitForIdle(); note("tapped $label"); true
            }
        } catch (e: Throwable) {
            note("tap failed: $label ${e.javaClass.simpleName}"); false
        }
    }

    /**
     * Drags the list up in small steps until the row sits fully inside the window. The semantics scroll action
     * reports success under Robolectric but leaves a LazyColumn where it was (the bounds came back identical to
     * the unscrolled screen), so this uses the same drag a finger would, in steps small enough that the row
     * cannot slide past the window between checks.
     */
    private fun scrollTo(label: String, tries: Int = 30): Boolean {
        repeat(tries) {
            if (rowIndex(label) >= 0) { note("row $label in the window"); return true }
            try {
                rule.onRoot().performTouchInput {
                    swipe(androidx.compose.ui.geometry.Offset(centerX, 1400f),
                        androidx.compose.ui.geometry.Offset(centerX, 1000f), 220)
                }
                idle()
            } catch (e: Throwable) {
                note("drag failed: ${e.javaClass.simpleName}"); return false
            }
        }
        note("never brought row $label into the window")
        return false
    }

    /** The copy of the label that is a list row: below the header cards and fully on screen. */
    private fun rowIndex(label: String): Int =
        rule.onAllNodesWithText(label, substring = false).fetchSemanticsNodes()
            .indexOfFirst { it.boundsInRoot.top > 1000 && it.boundsInRoot.bottom < 1580 }

    /**
     * Taps a row by touching the label's own pixels. The governorate rows keep the click on a parent that does not
     * carry the text, so matching text and click action together found nothing; a touch at the label lands on the
     * row underneath, which is what a finger does.
     */
    private fun tapRow(label: String): Boolean {
        return try {
            val pick = rowIndex(label)
            if (pick < 0) { note("no $label row in the window"); return false }
            val all = rule.onAllNodesWithText(label, substring = false)
            val y = all.fetchSemanticsNodes()[pick].boundsInRoot.top.toInt()
            all[pick].performTouchInput { click() }
            rule.waitForIdle(); pump(400); note("touched row $label at y=$y"); true
        } catch (e: Throwable) {
            note("row touch failed: $label ${e.javaClass.simpleName}"); false
        }
    }

    private fun typeSearch(q: String): Boolean {
        return try {
            rule.onNode(hasSetTextAction()).performTextInput(q)
            rule.waitForIdle(); pump(600); idle(); note("searched $q"); true
        } catch (e: Throwable) {
            note("search failed: ${e.javaClass.simpleName}"); false
        }
    }

    private fun pageUp() {
        try {
            rule.onRoot().performTouchInput { swipeUp() }
            idle()
        } catch (e: Throwable) {
            note("swipe failed ${e.javaClass.simpleName}")
        }
    }

    /** 00 onboarding (the first-launch location gate) and the three location screens. */
    @Test fun onboardingAndLocation() {
        seedPermissionsSeen()
        val vm = MainViewModel(ctx())
        val fresh = AppSettings(locationMode = LocationMode.DEFAULT, theme = ThemeMode.LIGHT)
        // His capture of this screen was taken from the first-launch gate, before any city was chosen, so the
        // card reads «موقع افتراضي (القاهرة) حتى تختار موقعك». Rendering it in MANUAL mode put a different
        // line on the card and made a difference that does not exist in the app.
        val manual = AppSettings(
            locationMode = LocationMode.DEFAULT,
            manualLocation = com.meeqat.prayer.data.EgyptLocations.DEFAULT,
            theme = ThemeMode.LIGHT
        )
        // One setContent for the whole test: the gate, the screen it leads to, then the app once a city is chosen.
        val screen = androidx.compose.runtime.mutableStateOf(0)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                when (screen.value) {
                    0 -> MeeqatAppContent(vm, fresh)
                    // LocationScreen takes its top inset from Scaffold, and the JVM window reports none, so on
                    // this screen alone the content sat 48 px above his. The other screens carry their own top
                    // padding and already match his pixel for pixel, so the inset goes here and nowhere else.
                    1 -> MeeqatTheme(ThemeMode.LIGHT) {
                        Box(Modifier.padding(top = 24.dp)) {
                            LocationScreen(vm, manual, onBack = { screen.value = 2 })
                        }
                    }
                    else -> {
                        val live by vm.settings.collectAsState()
                        MeeqatAppContent(vm, live)
                    }
                }
            }
        }
        idle()
        capture("00-onboarding")

        screen.value = 1
        idle()
        // the places database loads on a background thread: wait for the governorate list, not the spinner
        // the governorate list starts at أسوان, so القاهرة has to be scrolled to before it can be tapped
        if (!waitForBelow("أسوان", 700, substring = true)) { capture("01-location"); return }
        capture("01-location")

        // The governorate rows are the clickable nodes; clicking the label inside one does nothing, and the
        // search box picks a place outright instead of opening the governorate. So drag the list to القاهرة
        // and touch the row itself.
        if (scrollTo("القاهرة") && tapRow("القاهرة")) {
            pump(600)
            idle()
            capture("02-governorate")
        } else {
            note("no القاهرة row")
        }
    }

    /** 04 the permission page as it looks on a fresh install: 1 of 3. */
    @Test fun permissionPage() {
        show { PermissionPage(onFinished = {}) }
        capture("04-permission-1")
    }

    /** 2 of 3, which is the page his capture 03-city-chosen actually shows (he had notifications already). */
    @Test fun permissionPageTwo() {
        grantNotifications()
        seedDeferred(com.meeqat.prayer.notify.PermissionStep.NOTIFICATIONS)
        show { PermissionPage(onFinished = {}) }
        capture("04b-permission-2")
    }

    /** 3 of 3, which is the page his capture 04-permission-1 actually shows. */
    @Test fun permissionPageThree() {
        grantNotifications()
        seedDeferred(com.meeqat.prayer.notify.PermissionStep.NOTIFICATIONS, com.meeqat.prayer.notify.PermissionStep.BATTERY)
        show { PermissionPage(onFinished = {}) }
        capture("04c-permission-3")
    }

    /** 05/06 his home screen and the same screen scrolled, with the bar. */
    @Test fun home() {
        homeShell()
        capture("05-home")
        pageUp()
        capture("06-home-scrolled")
    }

    @Test fun alerts() {
        val vm = MainViewModel(ctx())
        show { NotificationsScreen(vm, AppSettings(theme = ThemeMode.LIGHT), {}) }
        capture("07-alerts")
    }

    /** His long alerts capture was taken in the dark theme: page #0B2743 under a #06192A bar. */
    @Test fun alertsDark() {
        val vm = MainViewModel(ctx())
        // show() pins the light theme, so the dark render sets its own theme or it comes out cream.
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.DARK) { NotificationsScreen(vm, AppSettings(theme = ThemeMode.DARK), {}) }
            }
        }
        idle()
        capture("07b-alerts-dark")
    }

    @Test fun settings() {
        val vm = MainViewModel(ctx())
        show {
            SettingsScreen(vm, AppSettings(theme = ThemeMode.LIGHT), onBack = {}, onLocation = {},
                onPermissions = {}, onAlerts = {}, onLibrary = {}, onFajr = {}, onAbout = {})
        }
        capture("08-settings")
        pageUp()
        capture("09-settings-scrolled")
    }

    @Test fun sound() {
        val vm = MainViewModel(ctx())
        show {
            IqamaSoundScreen(vm, AppSettings(theme = ThemeMode.LIGHT), onBack = {}, onLibrary = {})
        }
        capture("10-sound")
        pageUp()
        capture("11-sound-scrolled")
    }

    @org.junit.After
    fun writeLog() {
        File(outDir, "render-log.txt").appendText(log.toString())
    }
}
