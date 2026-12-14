package com.meeqat.prayer.widget

import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.PlacesDb
import com.meeqat.prayer.domain.Formatting
import com.meeqat.prayer.domain.NextTarget
import com.meeqat.prayer.domain.PrayerCalculator
import java.time.Duration
import java.time.ZonedDateTime

/**
 * Everything the two home-screen widgets show at one moment, computed from the same engine as the app so a widget can
 * never disagree with the screen. Pure: no Android types, so the wording and the arithmetic are unit-tested directly.
 *
 * Both widgets show the seven times in Latin digits, so the widget strings never follow the app's Arabic-digit setting.
 */
data class WidgetData(
    val locationName: String,
    /** «الجمعة» */
    val weekday: String,
    /** «4 ديسمبر 2026» */
    val gregorian: String,
    /** «24 جمادى الآخرة» */
    val hijri: String,
    /** What the countdown points at: «العشاء»، «الشروق»، or «فجر الغد» after العشاء. */
    val targetName: String,
    /** «8:25:00»: hours, minutes and seconds left, as the fallback text before the Chronometer ticks. */
    val targetCountdown: String,
    /** The same remaining time in milliseconds, for the Chronometer's base. */
    val targetRemainingMillis: Long,
    /** The seven times of the card, in the card's order, with the star and the gold already resolved. */
    val seven: List<Row>,
    /** Where the star sits in [seven]: the last time that has already passed. */
    val currentRow: Int,
    /**
     * The prayer the countdown points at, as its place in [seven]. The card's one big icon is that prayer's icon, so
     * the icon follows the prayer and not the sky: a crescent for Fajr, the dome for Fajr Sadiq, the rising sun for
     * Shuruq and so on. After Isha the target is tomorrow's Fajr, which is 0.
     */
    val targetIndex: Int,
    /** Epoch millis of the time the countdown runs from: the last time that passed. */
    val intervalStartMillis: Long,
    /** Epoch millis of the time the countdown runs to: the coming one. */
    val intervalEndMillis: Long
) {
    /** How far the countdown has travelled between those two instants, 0..1, for the track under it. */
    fun fractionAt(nowMillis: Long): Float {
        val span = intervalEndMillis - intervalStartMillis
        if (span <= 0L) return 0f
        return ((nowMillis - intervalStartMillis).toDouble() / span).coerceIn(0.0, 1.0).toFloat()
    }

    data class Row(val name: String, val time: String, val isNext: Boolean, val isCurrent: Boolean)
}

object WidgetDataFactory {

    fun compute(settings: AppSettings, now: ZonedDateTime): WidgetData {
        val loc = settings.activeLocation
        val target = NextTarget.compute(loc.latitude, loc.longitude, now, settings.asr)
        val today = PrayerCalculator.calculate(loc.latitude, loc.longitude, now.toLocalDate(), now.zone, settings.asr)
        val seven = NextTarget.ORDER.mapIndexed { i, p ->
            WidgetData.Row(
                // Friday: the Dhuhr row reads «الجمعة», the same rule the home list uses, from this moment's date.
                name = p.displayName(now),
                time = Formatting.time(today[p], settings.use24Hour, arabic = false),
                isNext = i == target.nextIndex && !target.isTomorrow,
                isCurrent = i == target.currentIndex
            )
        }
        // The interval the track measures: from the time that just passed to the one the countdown points at. Before
        // dawn the star still sits on yesterday's العشاء, so that instant belongs to yesterday.
        val from = today[NextTarget.ORDER[target.currentIndex]].let { if (it.isAfter(now)) it.minusDays(1) else it }
        return WidgetData(
            // v31 labels a place it found from coordinates «ضمن حدود » + the name (its own dex builds that string
            // with a trailing space); a place the user picked by hand is shown as the plain name. A GPS name that fell
            // inside a boundary already carries that prefix (PlacesDb.describeFix builds it), so the prefix is added
            // only when the name does not have it: vc50 printed «ضمن حدود ضمن حدود أنشاص الرمل» on his phone.
            locationName = if (
                settings.locationMode == LocationMode.GPS && settings.gpsLocation != null &&
                !loc.name.startsWith(PlacesDb.INSIDE_PREFIX.trim())
            ) {
                PlacesDb.INSIDE_PREFIX + loc.name
            } else {
                loc.name
            },
            weekday = weekday(now),
            gregorian = gregorian(now),
            hijri = Formatting.hijri(now.toLocalDate(), false, settings.hijriOffsetDays) ?: "التاريخ الهجري غير متاح",
            targetName = if (target.isTomorrow) "فجر الغد" else target.next.displayName(target.at),
            targetCountdown = clock(target.remaining),
            targetRemainingMillis = target.remaining.toMillis(),
            seven = seven,
            currentRow = target.currentIndex,
            targetIndex = if (target.isTomorrow) 0 else target.nextIndex,
            intervalStartMillis = from.toInstant().toEpochMilli(),
            intervalEndMillis = target.at.toInstant().toEpochMilli()
        )
    }

    /** «8:25:00»: whole hours, minutes and seconds left, never negative, Latin digits. */
    fun clock(d: Duration): String {
        val total = if (d.isNegative) Duration.ZERO else d
        val h = total.toHours()
        val m = total.minusHours(h).toMinutes()
        val s = total.minusHours(h).minusMinutes(m).seconds
        return "$h:" + two(m) + ":" + two(s)
    }

    private fun two(v: Long): String = if (v < 10) "0$v" else "$v"

    fun weekday(now: ZonedDateTime): String = when (now.dayOfWeek.value) {
        1 -> "الاثنين"; 2 -> "الثلاثاء"; 3 -> "الأربعاء"; 4 -> "الخميس"
        5 -> "الجمعة"; 6 -> "السبت"; else -> "الأحد"
    }

    /** «4 ديسمبر 2026» */
    fun gregorian(now: ZonedDateTime): String = "${now.dayOfMonth} ${Formatting.monthName(now.monthValue)} ${now.year}"
}
