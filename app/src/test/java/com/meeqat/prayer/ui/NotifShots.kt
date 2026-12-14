package com.meeqat.prayer.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The status notification's two layouts, drawn from the app's own resources at the width a phone really gives them.
 *
 * These are renders of the real layouts on the JVM, not captures from a phone: the same XML, the same drawables, the
 * same fonts, filled with the same strings the notification fills them with. They exist to prove one thing that a
 * screenshot alone cannot: the word «ميقات» never touches the countdown, at font scale 1.0 and 1.3, in both themes.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w360dp-h800dp-xhdpi")
class NotifShots {

    private val out = File("/home/sandbox/work/shots47").apply { mkdirs() }

    private fun context(fontScale: Float, night: Boolean): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val c = Configuration(base.resources.configuration)
        c.fontScale = fontScale
        c.uiMode = (c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        return base.createConfigurationContext(c)
    }

    private fun fill(v: View, big: Boolean) {
        val word = v.findViewById<ImageView>(if (big) R.id.notif_word_big else R.id.notif_word)
        val countdown = v.findViewById<Chronometer>(if (big) R.id.notif_countdown_big else R.id.notif_countdown)
        val prayer = v.findViewById<TextView>(if (big) R.id.notif_prayer_big else R.id.notif_prayer)
        val hijri = v.findViewById<TextView>(if (big) R.id.notif_hijri_big else R.id.notif_hijri)
        countdown.text = "10:12:13"
        prayer.text = "العشاء"
        hijri.text = "٢١ رجب ١٤٤٧"
        word.setImageResource(if (big) R.drawable.notif_word_big else R.drawable.notif_word)
    }

    /** Renders one case, checks that the word and the countdown do not touch, and writes the PNG. */
    private fun render(name: String, big: Boolean, fontScale: Float, night: Boolean) {
        val ctx = context(fontScale, night)
        val layout = if (big) R.layout.notif_status_big else R.layout.notif_status
        val root = LayoutInflater.from(ctx).inflate(layout, null)
        fill(root, big)
        val widthPx = (360 * ctx.resources.displayMetrics.density).toInt()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)

        val word = root.findViewById<ImageView>(if (big) R.id.notif_word_big else R.id.notif_word)
        val countdown = root.findViewById<Chronometer>(if (big) R.id.notif_countdown_big else R.id.notif_countdown)
        val prayer = root.findViewById<TextView>(if (big) R.id.notif_prayer_big else R.id.notif_prayer)
        // Both are children of the same RelativeLayout, so their own left/right are directly comparable. This layout is
        // right to left: the mark and the word sit at the right, the countdown is aligned to the parent's end, which in
        // this direction is the left edge. The word therefore must begin at or after the countdown's right edge.
        val wordLeft = word.left
        val countRight = countdown.right
        assertTrue(
            "$name: the word must not run under the countdown, word starts at $wordLeft and the countdown ends at $countRight",
            wordLeft >= countRight
        )
        assertTrue("$name: the word must have been measured", word.width > 0 && word.height > 0)
        assertTrue("$name: the countdown must be on the same row", word.top == countdown.top || Math.abs(word.top - countdown.top) < 4)
        assertTrue("$name: the prayer name must sit below the word", prayer.top >= word.top + word.height - 2)

        val bmp = Bitmap.createBitmap(root.measuredWidth, root.measuredHeight, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        File(out, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SHOT $name ${root.measuredWidth}x${root.measuredHeight} word=${word.width}x${word.height} countdown=${countdown.width}px")
    }

    @Test
    fun collapsedAndExpandedAtBothFontScalesInBothThemes() {
        for (big in listOf(false, true)) {
            for (fs in listOf(1.0f, 1.3f)) {
                for (night in listOf(false, true)) {
                    val name = (if (big) "expanded" else "collapsed") + "-fs" + fs.toString().replace(".", "_") +
                        (if (night) "-dark" else "-light") + ".png"
                    render(name, big, fs, night)
                }
            }
        }
    }
}
