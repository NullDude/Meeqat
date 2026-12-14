package com.meeqat.prayer.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
 * The picker preview is static XML drawn by the launcher, with no app running to substitute names or shrink type, so its
 * text has to fit the width it is actually drawn at. The launcher draws it around 250–270dp wide; this measures the
 * inflated layout at the narrow end and checks that no text is wider than the box it sits in.
 *
 * Real font metrics, hence native graphics: the legacy shadows answer every string with a made-up width. The same mode
 * draws the card to a PNG, so the layout can be looked at instead of guessed at.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xhdpi")
class PreviewFitTest {

    /** The smallest gap between a word and the box around it that reads as a gap and not as a collision. */
    private val GAP_DP = 1.5f

    /** The seven columns' texts: the ones that share the width and can collide with each other. */
    private val columnIds = intArrayOf(
        R.id.wN0, R.id.wN1, R.id.wN2, R.id.wN3, R.id.wN4, R.id.wN5, R.id.wN6,
        R.id.wT0, R.id.wT1, R.id.wT2, R.id.wT3, R.id.wT4, R.id.wT5, R.id.wT6,
        R.id.wP0, R.id.wP1, R.id.wP2, R.id.wP3, R.id.wP4, R.id.wP5, R.id.wP6
    )

    private fun measureAt(widthDp: Int, heightDp: Int): Pair<View, Context> {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val root = LayoutInflater.from(ctx).inflate(R.layout.widget_h_preview, null)
        val d = ctx.resources.displayMetrics.density
        val w = (widthDp * d).toInt()
        val h = (heightDp * d).toInt()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, w, h)
        return root to ctx
    }

    @Test
    fun everyColumnTextFitsAt250dp() {
        val (root, ctx) = measureAt(250, 260)
        val d = ctx.resources.displayMetrics.density
        val over = StringBuilder()
        for (id in columnIds) {
            val t = root.findViewById<TextView>(id) ?: continue
            val text = t.text?.toString().orEmpty()
            if (text.isEmpty()) continue
            val need = t.paint.measureText(text) / d
            val have = (t.width - t.compoundPaddingLeft - t.compoundPaddingRight) / d
            println("FIT ${t.resources.getResourceEntryName(id)} \"$text\" size=${t.textSize / d}dp need=${"%.1f".format(need)}dp have=${"%.1f".format(have)}dp")
            if (need > have - GAP_DP) over.append("\n  ${t.resources.getResourceEntryName(id)} \"$text\" needs ${"%.1f".format(need)}dp in ${"%.1f".format(have)}dp")
        }
        assertTrue("text with no clean gap at 250dp:$over", over.isEmpty())
    }

    /** The rows that size themselves: the countdown block and the date line have to fit the card's inner width. */
    @Test
    fun theSelfSizedRowsFitTheCard() {
        val (root, ctx) = measureAt(250, 260)
        val d = ctx.resources.displayMetrics.density
        val chrono = root.findViewById<TextView>(R.id.wChrono)
        val label = root.findViewById<TextView>(R.id.wTargetLabel)
        val symbol = root.findViewById<View>(R.id.wSymbol)
        val hijri = root.findViewById<TextView>(R.id.wHijri)
        val inner = (root.width - 20 * d) / d
        val top = symbol.width / d + maxOf(chrono.width / d, label.width / d)
        println("FIT top row ${"%.1f".format(top)}dp of ${"%.1f".format(inner)}dp, hijri ${"%.1f".format(hijri.width / d)}dp")
        assertTrue("the countdown block does not fit at 250dp: ${"%.1f".format(top)}dp in ${"%.1f".format(inner)}dp", top <= inner - GAP_DP)
        assertTrue("the Hijri date does not fit at 250dp: ${"%.1f".format(hijri.width / d)}dp in ${"%.1f".format(inner)}dp", hijri.width / d <= inner - GAP_DP)
    }

    /** The picker preview carries no location, at his request; the real card still writes one. */
    @Test
    fun thePreviewHasNoLocation() {
        val (root, _) = measureAt(250, 260)
        assertTrue("the preview must not show a location", root.findViewById<View>(R.id.wLocation) == null)
    }

    @Test
    fun noTextIsEllipsizedAt250dp() {
        val (root, _) = measureAt(250, 260)
        val clipped = StringBuilder()
        for (id in columnIds) {
            val t = root.findViewById<TextView>(id) ?: continue
            val layout = t.layout ?: continue
            for (line in 0 until layout.lineCount) {
                if (layout.getEllipsisCount(line) > 0) {
                    clipped.append("\n  ${t.resources.getResourceEntryName(id)} is ellipsized")
                }
            }
        }
        assertTrue("truncated text at 250dp:$clipped", clipped.isEmpty())
    }

    @Test
    fun contentFitsTheHeight() {
        val (root, ctx) = measureAt(250, 260)
        val d = ctx.resources.displayMetrics.density
        var bottom = 0f
        fun walk(v: View, top: Float) {
            if (v is TextView && v.visibility == View.VISIBLE) {
                val b = top + v.bottom
                if (b > bottom) bottom = b
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), top + v.top)
        }
        walk(root, 0f)
        val h = root.height / d
        println("FIT content bottom=${"%.1f".format(bottom / d)}dp of ${"%.1f".format(h)}dp")
        assertTrue("content runs past the card bottom", bottom / d <= h + 0.5f)
    }

    /** Draws the card at the size the launcher gives it, so the layout can be looked at rather than trusted. */
    @Test
    fun drawThePreview() {
        val (root, ctx) = measureAt(250, 260)
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val out = File("/tmp/preview250.png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("FIT drew ${bmp.width}x${bmp.height} to ${out.absolutePath}")
        assertTrue(out.length() > 0)
    }
}
