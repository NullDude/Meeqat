package com.meeqat.prayer.widget

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.domain.NextTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The card through the real RemoteViews path: built by [WidgetRender.render] and then inflated by the framework, the
 * way the launcher inflates it.
 *
 * The widget rendered as an empty rectangle on his home screen. Nothing in the app could see that, because the card is
 * inflated outside the app's process and every failure on the way to it was swallowed. This test inflates the card
 * here, so a layout that cannot be inflated, a view that is missing, or a card left empty fails in the suite instead of
 * on a phone.
 */
@RunWith(AndroidJUnit4::class)
// A plain Application, not MeeqatApplication: its onCreate starts WorkManager, which has no place in a unit test and
// would stop this one before it ever reaches the inflation it exists to check.
@Config(sdk = [34], application = android.app.Application::class)
class WidgetInflationTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private val zone = ZoneId.of("Africa/Cairo")
    private val loc = SavedLocation("أنشاص الرمل، الشرقية", "", 30.5965, 31.5021, LocationSource.CUSTOM)
    private val settings = AppSettings(locationMode = LocationMode.MANUAL, manualLocation = loc)

    /** The moment in the screenshot: after العشاء, counting to tomorrow's الفجر. */
    private val now = ZonedDateTime.of(2026, 12, 4, 23, 19, 53, 0, zone)

    private fun data() = WidgetDataFactory.compute(settings, now)

    private fun inflate(kind: WidgetRender.Kind, s: AppSettings = settings) =
        WidgetRender.render(ctx, kind, s, data(), 7).apply(ctx, null)

    @Test
    fun the_horizontal_card_inflates_with_its_texts_in_place() {
        val d = data()
        val v = inflate(WidgetRender.Kind.H)

        assertNotNull("the horizontal card did not inflate", v)
        assertNotNull(v.findViewById<ImageView>(R.id.wBg).drawable)
        assertEquals("باقي على فجر الغد", v.findViewById<TextView>(R.id.wTargetLabel).text.toString())
        assertEquals(d.targetCountdown, v.findViewById<TextView>(R.id.wChrono).text.toString())
        assertEquals(d.hijri, v.findViewById<TextView>(R.id.wHijri).text.toString())
        // All seven rows carry the name the data carries: an empty card is exactly the fault this test is for. The name
        // itself follows the day (Dhuhr reads «الجمعة» on a Friday), which WidgetFridayLabelTest checks on its own.
        NextTarget.ORDER.take(7).forEachIndexed { i, p ->
            val name = v.findViewById<TextView>(NAME_IDS[i]).text.toString()
            assertEquals("row $i must show ${d.seven[i].name}", d.seven[i].name, name)
            assertTrue("row $i is empty", name.isNotEmpty())
        }
    }

    @Test
    fun the_vertical_card_inflates_with_its_texts_in_place() {
        val d = data()
        val v = inflate(WidgetRender.Kind.V)

        assertNotNull("the vertical card did not inflate", v)
        assertNotNull(v.findViewById<ImageView>(R.id.wBg).drawable)
        assertEquals(d.targetCountdown, v.findViewById<TextView>(R.id.wChrono).text.toString())
        assertEquals(d.weekday, v.findViewById<TextView>(R.id.wWeekday).text.toString())
        assertEquals(d.gregorian, v.findViewById<TextView>(R.id.wGreg).text.toString())
        // The name follows the day (this fixture is a Friday, so Dhuhr reads «الجمعة»): compare with the data the card
        // was built from, not with a fixed prayer name.
        NextTarget.ORDER.take(7).forEachIndexed { i, p ->
            assertEquals(d.seven[i].name, v.findViewById<TextView>(NAME_IDS[i]).text.toString())
        }
    }

    @Test
    fun both_themes_build_both_cards() {
        listOf(ThemeMode.DARK, ThemeMode.LIGHT, ThemeMode.SYSTEM).forEach { mode ->
            listOf(WidgetRender.Kind.H, WidgetRender.Kind.V).forEach { kind ->
                val v = inflate(kind, settings.copy(widgetTheme = mode))
                assertNotNull("$kind did not inflate in $mode", v)
                assertNotNull(v.findViewById<ImageView>(R.id.wBg).drawable)
            }
        }
    }

    @Test
    fun the_card_shape_is_the_widgets_own_theme() {
        assertEquals(R.drawable.widget_bg_dark, WidgetPalette.of(ctx, ThemeMode.DARK).card)
        assertEquals(R.drawable.widget_bg_light, WidgetPalette.of(ctx, ThemeMode.LIGHT).card)
    }

    @Test
    fun the_fallback_card_is_readable_and_never_blank() {
        listOf(WidgetRender.Kind.H, WidgetRender.Kind.V).forEach { kind ->
            val v = WidgetRender.bare(ctx, kind, 7).apply(ctx, null)
            assertNotNull("the fallback card did not inflate for $kind", v)
            assertEquals("ميقات", v.findViewById<TextView>(R.id.wTargetLabel).text.toString())
            assertNotNull(v.findViewById<ImageView>(R.id.wBg).drawable)
        }
    }

    /**
     * The date line has to stay inside the card at the height a launcher really gives, not only at the height the
     * widget asks for. It was sliced in half at the card's bottom edge on his phone, so the row is measured here at the
     * declared minimum and at a smaller size a launcher can hand us, and it must be inside the card at both.
     */
    @Test
    fun the_date_line_is_inside_the_card_at_the_sizes_a_launcher_gives() {
        val density = ctx.resources.displayMetrics.density
        listOf(250 to 128, 250 to 112, 250 to 96).forEach { (wDp, hDp) ->
            val v = inflate(WidgetRender.Kind.H)
            val w = Math.round(wDp * density)
            val h = Math.round(hDp * density)
            v.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            v.layout(0, 0, w, h)

            val hijri = v.findViewById<TextView>(R.id.wHijri)
            val location = v.findViewById<TextView>(R.id.wLocation)
            assertTrue("the card at ${wDp}x$hDp is shorter than the date line", v.height >= hijri.measuredHeight)
            assertTrue(
                "the Hijri date is clipped at ${wDp}x$hDp: bottom=${hijri.bottom}, card=${v.height}",
                hijri.bottom <= v.height
            )
            assertTrue("the Hijri date has no height at ${wDp}x$hDp", hijri.height > 0)
            assertTrue("the location line is clipped at ${wDp}x$hDp", location.bottom <= v.height)
            assertEquals("the two dates are not on one line", hijri.bottom, location.bottom)
        }
    }

    /** The tall card's last row, for the same reason. */
    @Test
    fun the_last_row_of_the_tall_card_is_inside_the_card() {
        val density = ctx.resources.displayMetrics.density
        listOf(200 to 320, 200 to 260).forEach { (wDp, hDp) ->
            val v = inflate(WidgetRender.Kind.V)
            val w = Math.round(wDp * density)
            val h = Math.round(hDp * density)
            v.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            v.layout(0, 0, w, h)
            val last = v.findViewById<TextView>(R.id.wN6)
            assertTrue("the last row is clipped at ${wDp}x$hDp: bottom=${last.bottom}, card=${v.height}", last.bottom <= v.height)
            assertTrue("the last row has no height at ${wDp}x$hDp", last.height > 0)
        }
    }

    /**
     * No dead band inside the card. The three blocks share the height by weight and each block's contents share their
     * block the same way, so the space between the last prayer and the dates, and between the countdown and the prayer
     * row, has to stay at a few dp at any height the launcher gives.
     */
    @Test
    fun the_blocks_fill_the_card_with_no_empty_band() {
        val density = ctx.resources.displayMetrics.density
        val maxGap = Math.round(6 * density)
        listOf(250 to 160, 250 to 128, 250 to 112).forEach { (wDp, hDp) ->
            val v = inflate(WidgetRender.Kind.H)
            val w = Math.round(wDp * density)
            val h = Math.round(hDp * density)
            v.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            v.layout(0, 0, w, h)

            val symbol = v.findViewById<ImageView>(R.id.wSymbol)
            val firstIcon = v.findViewById<ImageView>(R.id.wI0)
            val lastStar = v.findViewById<ImageView>(R.id.wS6)
            val hijri = v.findViewById<TextView>(R.id.wHijri)

            val gapTop = firstIcon.top - symbol.bottom
            val gapBottom = hijri.top - lastStar.bottom
            assertTrue(
                "empty band of ${gapTop}px between the countdown and the prayer row at ${wDp}x$hDp",
                gapTop <= maxGap
            )
            assertTrue(
                "empty band of ${gapBottom}px between the prayer row and the dates at ${wDp}x$hDp",
                gapBottom <= maxGap
            )
            // And the blocks really did grow into the card instead of hugging one edge.
            // The row grows into the card, but how much of it depends on the fixed 10dp countdown track: at 128dp
            // the weighted shares leave the prayer row at 31% of the height (40 of 128px), just under a third. The
            // real question is whether it grows at all and leaves no empty band, which the two checks above answer.
            val share = (lastStar.bottom - firstIcon.top).toFloat() / h
            assertTrue("the prayer row did not grow at ${wDp}x$hDp (share=$share)", share > 0.25f)
            if (hDp >= 160) assertTrue("the prayer row is thin at ${wDp}x$hDp (share=$share)", share > 1f / 3f)
        }
    }

    private companion object {
        val NAME_IDS = intArrayOf(R.id.wN0, R.id.wN1, R.id.wN2, R.id.wN3, R.id.wN4, R.id.wN5, R.id.wN6)
    }
}
