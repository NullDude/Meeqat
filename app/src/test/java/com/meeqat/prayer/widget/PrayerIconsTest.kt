package com.meeqat.prayer.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * His complaint was that الفجر and العشاء showed the same crescent. The two are now different pictures, and الفجر is
 * different from the icons it sits between in the row, measured at the 20dp the tall card draws them at.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w360dp-h800dp-xhdpi")
class PrayerIconsTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun draw(res: Int): Bitmap {
        val d = requireNotNull(ctx.getDrawable(res))
        val px = Math.round(20 * ctx.resources.displayMetrics.density)
        d.setBounds(0, 0, px, px)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        d.draw(Canvas(bmp))
        return bmp
    }

    /** Share of the painted pixels that only one of the two pictures covers. */
    private fun difference(a: Int, b: Int): Double {
        val x = draw(a)
        val y = draw(b)
        var only = 0
        var painted = 0
        for (px in 0 until x.width) for (py in 0 until y.height) {
            val p = x.getPixel(px, py) ushr 24 > 0
            val q = y.getPixel(px, py) ushr 24 > 0
            if (p || q) painted++
            if (p != q) only++
        }
        return if (painted == 0) 0.0 else only.toDouble() / painted
    }

    @Test
    fun fajrAndIshaAreDifferentPictures() {
        val d = difference(R.drawable.ic_p_fajr, R.drawable.ic_p_isha)
        println("ICONS fajr vs isha: ${"%.2f".format(d)} of the painted pixels differ")
        assertTrue("الفجر and العشاء are still nearly the same picture: ${"%.2f".format(d)}", d > 0.20)
    }

    @Test
    fun fajrStandsApartFromTheIconsBesideIt() {
        for ((name, res) in listOf("sadiq" to R.drawable.ic_p_sadiq, "shuruq" to R.drawable.ic_p_shuruq, "maghrib" to R.drawable.ic_p_maghrib)) {
            val d = difference(R.drawable.ic_p_fajr, res)
            println("ICONS fajr vs $name: ${"%.2f".format(d)} of the painted pixels differ")
            assertTrue("الفجر looks like $name: ${"%.2f".format(d)}", d > 0.20)
        }
    }

    @Test
    fun thePreviewCopiesCarryTheSameShape() {
        for ((a, b) in listOf(R.drawable.ic_p_fajr to R.drawable.ic_w_fajr, R.drawable.ic_p_isha to R.drawable.ic_w_isha)) {
            val d = difference(a, b)
            println("ICONS preview copy: ${"%.2f".format(d)} of the painted pixels differ")
            assertTrue("the preview copy of an icon has a different shape: ${"%.2f".format(d)}", d < 0.05)
        }
    }
}
