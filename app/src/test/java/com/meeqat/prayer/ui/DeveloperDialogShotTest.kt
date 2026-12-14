package com.meeqat.prayer.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the real settings screen with the developer dialog open, at phone size, and writes it to
 * build/outputs/devdialog/developer-dialog.png. Nothing here is a mockup: it is the composable itself.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeveloperDialogShotTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun shotOfTheDeveloperDialog() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = MainViewModel(ctx)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatTheme(ThemeMode.LIGHT) {
                    SettingsScreen(vm, AppSettings(), {}, {}, {}, {}, {}, {}, {})
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("تم تطويره بواسطة NullDude").performScrollTo().performClick()
        rule.waitForIdle()
        // Two real renders, composited: the settings screen as the activity draws it, then the dialog's own window
        // as the system draws it, over the standard dialog scrim. Nothing here is hand-drawn.
        val activity = (rule as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>).activity
        val base = activity.window.decorView.rootView
        val bmp = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        base.draw(canvas)
        canvas.drawColor(android.graphics.Color.argb(140, 0, 0, 0))
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val dv = dialog?.window?.decorView
        if (dv != null) {
            // Alert-style dialogs sit inset from the screen edges; measuring to the full width would stretch it.
            val maxW = (base.width * 0.90f).toInt()
            dv.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(maxW, android.view.View.MeasureSpec.AT_MOST),
                android.view.View.MeasureSpec.makeMeasureSpec(base.height, android.view.View.MeasureSpec.AT_MOST)
            )
            dv.layout(0, 0, dv.measuredWidth, dv.measuredHeight)
            canvas.save()
            canvas.translate((base.width - dv.measuredWidth) / 2f, (base.height - dv.measuredHeight) / 2f)
            dv.draw(canvas)
            canvas.restore()
        }
        val dir = File("build/outputs/devdialog").apply { mkdirs() }
        File(dir, "developer-dialog.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
