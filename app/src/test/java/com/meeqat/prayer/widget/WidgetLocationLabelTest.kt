package com.meeqat.prayer.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.PlacesDb
import com.meeqat.prayer.data.SavedLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The place label on the horizontal card. vc50 printed «ضمن حدود ضمن حدود أنشاص الرمل» on his phone: a fix that fell
 * inside a boundary is already saved with «ضمن حدود » in its name (PlacesDb.describeFix), and the card added the
 * prefix again. The prefix belongs on the label exactly once, whatever the saved name already says.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class WidgetLocationLabelTest {

    private val now = ZonedDateTime.of(2026, 12, 5, 5, 36, 45, 0, ZoneId.of("Africa/Cairo"))

    private fun label(s: AppSettings) = WidgetDataFactory.compute(s, now).locationName

    private fun gps(name: String) = SavedLocation(name, "الشرقية", 30.20, 31.60, LocationSource.GPS)

    private fun occurrences(hay: String, needle: String): Int {
        var i = hay.indexOf(needle)
        var n = 0
        while (i >= 0) {
            n++
            i = hay.indexOf(needle, i + needle.length)
        }
        return n
    }

    /** His case: the saved GPS name already carries the prefix. */
    @Test
    fun aNameThatAlreadySaysItIsInsideABoundaryIsNotPrefixedTwice() {
        val s = AppSettings(locationMode = LocationMode.GPS, gpsLocation = gps("ضمن حدود أنشاص الرمل"))
        assertEquals("ضمن حدود أنشاص الرمل", label(s))
    }

    /** The other branch: a fix outside every boundary, saved as «قرب …», still gets v31's prefix once. */
    @Test
    fun aNameWithoutThePrefixStillGetsItOnce() {
        val s = AppSettings(locationMode = LocationMode.GPS, gpsLocation = gps("أنشاص الرمل"))
        assertEquals("ضمن حدود أنشاص الرمل", label(s))
    }

    @Test
    fun thePrefixAppearsOnceOnTheCard() {
        val s = AppSettings(locationMode = LocationMode.GPS, gpsLocation = gps("ضمن حدود أنشاص الرمل"))
        assertEquals(1, occurrences(label(s), PlacesDb.INSIDE_PREFIX.trim()))
    }

    @Test
    fun aHandPickedPlaceKeepsItsPlainName() {
        val manual = SavedLocation("أنشاص الرمل، الشرقية", "", 30.5965, 31.5021, LocationSource.CUSTOM)
        val s = AppSettings(
            locationMode = LocationMode.MANUAL,
            manualLocation = manual,
            gpsLocation = gps("ضمن حدود أنشاص الرمل")
        )
        assertEquals("أنشاص الرمل، الشرقية", label(s))
    }

    /** The string the card actually draws: the horizontal card's location line, built by the real renderer. */
    @Test
    fun theHorizontalCardDrawsTheSinglePrefix() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val s = AppSettings(locationMode = LocationMode.GPS, gpsLocation = gps("ضمن حدود أنشاص الرمل"))
        val data = WidgetDataFactory.compute(s, now)
        val rv = WidgetRender.render(ctx, WidgetRender.Kind.H, s, data, 7)
        val v = rv.apply(ctx, null)
        val shown = v.findViewById<android.widget.TextView>(R.id.wLocation).text.toString()
        println("CARD location=\"$shown\"")
        assertEquals("ضمن حدود أنشاص الرمل", shown)
        assertTrue("the card shows the prefix twice: $shown", occurrences(shown, PlacesDb.INSIDE_PREFIX.trim()) == 1)
    }
}
