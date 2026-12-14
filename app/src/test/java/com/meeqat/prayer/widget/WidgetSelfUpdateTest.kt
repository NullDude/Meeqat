package com.meeqat.prayer.widget

import android.app.AlarmManager
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowAppWidgetManager
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The card has to move on by itself: at every prayer and at midnight, with the phone asleep, without a resize.
 *
 * He found the opposite on his phone. The only thing that repainted the widget was the launcher's resize callback, so
 * «الظهر» stayed on the card until he shrank and grew it, and the next day he had to do it again. The card itself was
 * never wrong — it is rebuilt from the moment it is drawn — so the defect was that nothing asked for it to be drawn.
 * These tests ask the app for that schedule and then fire it, and not one of them touches
 * [MeeqatWidgetProvider.onAppWidgetOptionsChanged].
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp-xhdpi")
class WidgetSelfUpdateTest {

    private val ctx: Application get() = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("Africa/Cairo")

    private val settings = AppSettings(
        locationMode = LocationMode.MANUAL,
        manualLocation = SavedLocation("ديرب نجم، الشرقية", "", 30.7530, 31.4570, LocationSource.CUSTOM)
    )

    private val thursdayNight = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(23, 50), zone)
    private val fridayJustAfterMidnight = ZonedDateTime.of(LocalDate.of(2026, 12, 18), LocalTime.of(0, 0, 3), zone)

    private var savedClock: () -> ZonedDateTime = { ZonedDateTime.now() }

    @Before
    fun setUp() {
        savedClock = WidgetScheduler.clock
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        WidgetRender.lastCard.clear()
        runBlocking { SettingsRepository(ctx).update { settings } }
    }

    @After
    fun tearDown() {
        WidgetScheduler.clock = savedClock
        WidgetScheduler.cancel(ctx)
        WidgetClock.stopAll()
    }

    private val manager: AppWidgetManager get() = AppWidgetManager.getInstance(ctx)
    private val widgetShadow: ShadowAppWidgetManager get() = Shadows.shadowOf(manager) as ShadowAppWidgetManager
    private val alarmShadow: ShadowAlarmManager
        get() = Shadows.shadowOf(ctx.getSystemService(AlarmManager::class.java) as AlarmManager)

    private fun actionOf(a: ShadowAlarmManager.ScheduledAlarm): String? =
        a.operation?.let { Shadows.shadowOf(it).savedIntent?.action }

    /** The widget's own boundary alarm: the one that has to exist without anybody resizing anything. */
    private fun boundaryAlarm(): ShadowAlarmManager.ScheduledAlarm? =
        alarmShadow.scheduledAlarms.filter { actionOf(it) == WidgetScheduler.ACTION_BOUNDARY }
            .maxByOrNull { it.triggerAtTime }

    private fun minuteAlarm(): ShadowAlarmManager.ScheduledAlarm? =
        alarmShadow.scheduledAlarms.filter { actionOf(it) == WidgetScheduler.ACTION_MINUTE }
            .maxByOrNull { it.triggerAtTime }

    private fun settle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(50)
    }

    /**
     * The texts of the card the app handed to the launcher for [id], inflated here the way the launcher inflates it.
     * Read from [WidgetRender.lastCard] rather than from the shadow's widget view: the launcher's own copy of the card is
     * updated a second at a time for the countdown, and a half-applied copy is not what he sees.
     */
    private fun texts(id: Int): List<String> {
        val v = WidgetRender.lastCard[id]?.apply(ctx, null) ?: return emptyList()
        val out = mutableListOf<String>()
        fun walk(view: View) {
            if (view is TextView) view.text?.toString()?.let { out += it }
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(v)
        return out
    }

    /** Polls the drawn card until [want] appears, the way the launcher would see it a moment later. */
    private fun awaitText(id: Int, want: String): List<String> {
        repeat(120) {
            val t = texts(id)
            if (t.contains(want)) return t
            settle()
        }
        val t = texts(id)
        assertTrue("the card never showed «$want»; it showed $t", t.contains(want))
        return t
    }

    /**
     * Waits until the real card is in place. The provider sends a readable fallback first and the computed card as soon
     * as the settings are read, and a test that fires the alarm between the two would race the first repaint's own
     * re-arm.
     */
    private fun awaitRealCard(id: Int): List<String> {
        repeat(120) {
            val t = texts(id)
            if (t.any { it.contains("هـ") }) return t
            settle()
        }
        val t = texts(id)
        assertTrue("the computed card never arrived; it showed $t", t.any { it.contains("هـ") })
        return t
    }

    private fun alarmDump(): String =
        alarmShadow.scheduledAlarms.joinToString(", ") { (actionOf(it) ?: "?") + "@" + it.triggerAtTime } +
            " now=" + WidgetScheduler.clock() + " present=" + WidgetRender.anyWidgetPresent(ctx)

    private fun awaitBoundary(): ShadowAlarmManager.ScheduledAlarm {
        repeat(120) {
            boundaryAlarm()?.let { return it }
            settle()
        }
        val found = alarmShadow.scheduledAlarms.map { actionOf(it) to it.triggerAtTime }
        throw AssertionError("no widget boundary alarm was armed; the scheduled alarms were $found")
    }

    private fun fire(action: String) {
        WidgetRefreshReceiver().onReceive(ctx, Intent(ctx, WidgetRefreshReceiver::class.java).setAction(action))
    }

    private fun place(kind: WidgetRender.Kind): Int {
        val (cls, layout) = if (kind == WidgetRender.Kind.H) {
            HorizontalWidget::class.java to R.layout.widget_h
        } else {
            VerticalWidget::class.java to R.layout.widget_v
        }
        val id = widgetShadow.createWidget(cls, layout)
        (if (kind == WidgetRender.Kind.H) HorizontalWidget() else VerticalWidget())
            .onUpdate(ctx, manager, intArrayOf(id))
        // The provider repaints and arms from two background coroutines of its own. Both have to be done before a test
        // moves the clock, or the later of them arms the alarm from the moment before the move and the test reads a
        // schedule nobody in the app would ever produce.
        repeat(20) { settle() }
        return id
    }

    private fun timesOf(date: LocalDate) = PrayerCalculator.calculate(
        settings.activeLocation.latitude, settings.activeLocation.longitude, date, zone, settings.asr
    )

    // ---- the defect ---------------------------------------------------------------------------------------------

    @Test
    fun aPlacedCardArmsItsOwnAlarmAtTheComingMidnight() {
        WidgetScheduler.clock = { thursdayNight }
        place(WidgetRender.Kind.H)

        val alarm = awaitBoundary()
        val midnight = ZonedDateTime.of(LocalDate.of(2026, 12, 18), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli()
        assertEquals("the boundary must sit on the coming midnight", midnight + 2_000L, alarm.triggerAtTime)
        assertEquals("and it must be able to wake the phone for it", AlarmManager.RTC_WAKEUP, alarm.type)
    }

    @Test
    fun theAlarmAloneTurnsDhuhrIntoFridayAndBackWithoutAResize() {
        WidgetScheduler.clock = { thursdayNight }
        val id = place(WidgetRender.Kind.H)
        val thursday = awaitRealCard(id)
        assertTrue("Thursday's card must say «الظهر»: $thursday", thursday.contains("الظهر"))
        assertFalse("Thursday must not say «الجمعة»: $thursday", thursday.contains("الجمعة"))
        awaitBoundary()

        // The alarm the card armed itself fires. Nothing resizes the widget, nothing calls the options-changed callback.
        WidgetScheduler.clock = { fridayJustAfterMidnight }
        fire(WidgetScheduler.ACTION_BOUNDARY)
        val friday = awaitText(id, "الجمعة")
        assertFalse("after midnight the card must not still say «الظهر»: $friday", friday.contains("الظهر"))
        assertTrue(
            "and the countdown must have moved on to today's الفجر with it: $friday",
            friday.any { it == "باقي على الفجر" }
        )

        // And back again at the next midnight, still without a resize.
        WidgetScheduler.clock = { ZonedDateTime.of(LocalDate.of(2026, 12, 19), LocalTime.of(0, 0, 3), zone) }
        fire(WidgetScheduler.ACTION_BOUNDARY)
        val saturday = awaitText(id, "الظهر")
        assertFalse("Saturday must be «الظهر» again: $saturday", saturday.contains("الجمعة"))
    }

    @Test
    fun theChainRearmsItselfOnTheNextChange() {
        WidgetScheduler.clock = { thursdayNight }
        val id = place(WidgetRender.Kind.H)
        awaitRealCard(id)
        awaitBoundary()

        WidgetScheduler.clock = { fridayJustAfterMidnight }
        fire(WidgetScheduler.ACTION_BOUNDARY)
        // Just after midnight on a Friday the next change is that morning's الفجر, not midnight again.
        val fridayFajr = timesOf(LocalDate.of(2026, 12, 18))[Prayer.FAJR_STANDARD].toInstant().toEpochMilli()
        assertEquals(
            "Friday's next change is its الفجر",
            fridayFajr, WidgetScheduler.nextChange(settings, fridayJustAfterMidnight).toInstant().toEpochMilli()
        )
        repeat(120) {
            if (boundaryAlarm()?.triggerAtTime == fridayFajr + 2_000L) return
            settle()
        }
        assertEquals(
            "the chain must re-arm on the next change, not stop after one fire; alarms were " + alarmDump(),
            fridayFajr + 2_000L, awaitBoundary().triggerAtTime
        )
    }

    @Test
    fun theDayRollsOverWhileThePhoneIsAsleepAndTheCardIsDrawnAfterTheFact() {
        // Midnight came and went with the phone asleep; the boundary alarm was only delivered when it woke at 09:00.
        WidgetScheduler.clock = { thursdayNight }
        val id = place(WidgetRender.Kind.H)
        awaitRealCard(id)
        awaitBoundary()

        val fridayMorning = ZonedDateTime.of(LocalDate.of(2026, 12, 18), LocalTime.of(9, 0), zone)
        WidgetScheduler.clock = { fridayMorning }
        fire(WidgetScheduler.ACTION_BOUNDARY)
        val card = awaitText(id, "الجمعة")
        assertFalse("the late alarm must still draw the right day: $card", card.contains("الظهر"))

        val armed = awaitBoundary()
        assertTrue(
            "a boundary that already passed must not be armed in the past: ${armed.triggerAtTime} vs " +
                fridayMorning.toInstant().toEpochMilli(),
            armed.triggerAtTime > fridayMorning.toInstant().toEpochMilli()
        )
    }

    @Test
    fun nothingIsArmedWhileNoCardIsPlaced() {
        WidgetScheduler.clock = { thursdayNight }
        WidgetScheduler.arm(ctx, settings, thursdayNight)
        assertNull("no card, no alarm", boundaryAlarm())
        assertNull("no card, no minute", minuteAlarm())
    }

    // ---- the seconds --------------------------------------------------------------------------------------------

    @Test
    fun theMinuteThatKeepsTheSecondsMovingAsksForNoWakeUpAndRearmsItself() {
        WidgetScheduler.clock = { thursdayNight }
        val id = place(WidgetRender.Kind.H)
        awaitRealCard(id)
        awaitBoundary()

        val first = minuteAlarm()
        assertNotNull("the seconds need their own tick while the phone is awake", first)
        assertEquals("it must not wake a sleeping phone", AlarmManager.RTC, first!!.type)
        assertTrue(
            "it must be about a minute out",
            first.triggerAtTime <= thursdayNight.toInstant().toEpochMilli() + 61_000L
        )

        // A minute later, the alarm fires and puts the next one a minute after that.
        WidgetScheduler.clock = { thursdayNight.plusMinutes(1) }
        fire(WidgetScheduler.ACTION_MINUTE)
        repeat(120) {
            val again = minuteAlarm()
            if (again != null && again.triggerAtTime > first.triggerAtTime) return
            settle()
        }
        val again = minuteAlarm()
        assertNotNull("the minute must put itself back", again)
        assertTrue(
            "each fire must arm the next one; first=" + first.triggerAtTime + " alarms were " + alarmDump(),
            again!!.triggerAtTime > first.triggerAtTime
        )
    }

    // ---- the schedule itself ------------------------------------------------------------------------------------

    @Test
    fun theBoundaryIsTheNextPrayerOrTheNextMidnightWhicheverComesFirst() {
        fun changeAt(h: Int, m: Int, s: Int = 0, date: LocalDate = LocalDate.of(2026, 12, 18)) =
            WidgetScheduler.nextChange(settings, ZonedDateTime.of(date, LocalTime.of(h, m, s), zone))

        val times = timesOf(LocalDate.of(2026, 12, 18))

        // Just before a prayer, the boundary is that prayer; just after one, it is the next.
        assertEquals("just after midnight the boundary is الفجر الصادق", times[Prayer.FAJR_STANDARD], changeAt(0, 1))
        assertEquals("before الظهر the boundary is الظهر", times[Prayer.DHUHR], changeAt(11, 0))
        assertEquals("just after الظهر the boundary is العصر", times[Prayer.ASR], changeAt(11, 55))
        // After العشاء nothing is left of today, so the boundary is midnight and not tomorrow's الفجر.
        assertEquals(
            "after العشاء the boundary is midnight",
            ZonedDateTime.of(LocalDate.of(2026, 12, 19), LocalTime.MIDNIGHT, zone),
            changeAt(23, 30)
        )
        assertEquals(
            "the last second of the day is still midnight",
            ZonedDateTime.of(LocalDate.of(2026, 12, 19), LocalTime.MIDNIGHT, zone),
            changeAt(23, 59, 59)
        )
    }

    @Test
    fun theVerticalCardIsOnTheSameSchedule() {
        WidgetScheduler.clock = { thursdayNight }
        val id = place(WidgetRender.Kind.V)
        val thursday = awaitRealCard(id)
        assertTrue("the tall card carries the weekday: $thursday", thursday.contains("الخميس"))
        awaitBoundary()

        WidgetScheduler.clock = { fridayJustAfterMidnight }
        fire(WidgetScheduler.ACTION_BOUNDARY)
        val friday = awaitText(id, "الجمعة")
        assertFalse("the tall card turns over with the same alarm: $friday", thursday.contains("الجمعة"))
    }
}
