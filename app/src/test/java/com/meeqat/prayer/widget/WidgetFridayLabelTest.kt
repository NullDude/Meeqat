package com.meeqat.prayer.widget

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.SavedLocation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The widget says «الجمعة» on a Friday and «الظهر» on any other day, in both of his layouts, and it says it because the
 * card is built from that day's date every time it is drawn — so the label turns over with the day instead of staying as
 * it was when the widget was placed.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp-xhdpi")
class WidgetFridayLabelTest {

    private val ctx: Application get() = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("Africa/Cairo")
    private val friday = ZonedDateTime.of(LocalDate.of(2026, 12, 18), LocalTime.of(11, 40), zone)
    private val monday = ZonedDateTime.of(LocalDate.of(2026, 12, 14), LocalTime.of(11, 40), zone)
    private val settings = AppSettings(
        locationMode = LocationMode.MANUAL,
        manualLocation = SavedLocation("ديرب نجم، الشرقية", "", 30.7530, 31.4570, LocationSource.CUSTOM)
    )

    private fun textsOf(kind: WidgetRender.Kind, at: ZonedDateTime): List<String> {
        val data = WidgetDataFactory.compute(settings, at)
        val v = WidgetRender.render(ctx, kind, settings, data, 7).apply(ctx, null)
        val out = mutableListOf<String>()
        fun walk(view: View) {
            if (view is TextView) view.text?.toString()?.let { out += it }
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(v)
        return out
    }

    @Test
    fun theHorizontalCardSaysFridayOnFridayAndDhuhrOtherwise() {
        val fridayTexts = textsOf(WidgetRender.Kind.H, friday)
        assertTrue("the Friday card must carry «الجمعة»: $fridayTexts", fridayTexts.contains("الجمعة"))
        assertFalse("and must not call it «الظهر»: $fridayTexts", fridayTexts.contains("الظهر"))

        val mondayTexts = textsOf(WidgetRender.Kind.H, monday)
        assertTrue("the Monday card must carry «الظهر»: $mondayTexts", mondayTexts.contains("الظهر"))
        assertFalse("and must not call it «الجمعة»: $mondayTexts", mondayTexts.contains("الجمعة"))
    }

    @Test
    fun theVerticalCardSaysTheSame() {
        val fridayTexts = textsOf(WidgetRender.Kind.V, friday)
        assertTrue("the Friday card must carry «الجمعة»: $fridayTexts", fridayTexts.contains("الجمعة"))
        val mondayTexts = textsOf(WidgetRender.Kind.V, monday)
        assertTrue("the Monday card must carry «الظهر»: $mondayTexts", mondayTexts.contains("الظهر"))
    }

    @Test
    fun theLabelIsRebuiltFromTheDateEachTimeTheCardIsDrawn() {
        // The same settings, two days: the card is not carrying a stored name, it is reading the day it is drawn for.
        assertTrue(textsOf(WidgetRender.Kind.H, friday).contains("الجمعة"))
        assertTrue(textsOf(WidgetRender.Kind.H, monday).contains("الظهر"))
        assertTrue(textsOf(WidgetRender.Kind.H, friday.plusWeeks(1)).contains("الجمعة"))
    }
}
