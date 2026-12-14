package com.meeqat.prayer.domain

import java.time.ZonedDateTime

/** The six timed items shown on the home screen, in display order. */
enum class Prayer(val arabicName: String, val alertable: Boolean) {
    /** Fajr by the conventional Egyptian method (sun 19.5 degrees below the horizon). Shown as "الفجر". */
    FAJR_STANDARD("الفجر", true),
    /** ميقات's custom Fajr: local sunrise minus the approved schedule. Shown as "الفجر الصادق". */
    FAJR("الفجر الصادق", true),
    SUNRISE("الشروق", false),
    DHUHR("الظهر", true),
    ASR("العصر", true),
    MAGHRIB("المغرب", true),
    ISHA("العشاء", true);

    /**
     * What the prayer is called on [date]. Dhuhr reads «الجمعة» on a Friday, the way the prayer apps he compared with
     * do it, and «الظهر» on every other day. The day is always the one the caller is showing, never a stored one.
     */
    fun displayName(date: java.time.LocalDate): String =
        if (this == DHUHR && date.dayOfWeek == java.time.DayOfWeek.FRIDAY) "الجمعة" else arabicName

    /** The same, for a moment in time: the label follows that moment's own date in its own zone. */
    fun displayName(at: ZonedDateTime): String = displayName(at.toLocalDate())

    companion object {
        val alertables: List<Prayer> = entries.filter { it.alertable }
    }
}

/** Calculated times for one civil date at one location. */
data class DayTimes(
    val date: java.time.LocalDate,
    val sunrise: ZonedDateTime,
    val fajrStandard: ZonedDateTime,
    val fajr: ZonedDateTime,
    val dhuhr: ZonedDateTime,
    val asr: ZonedDateTime,
    val maghrib: ZonedDateTime,
    val isha: ZonedDateTime
) {
    operator fun get(prayer: Prayer): ZonedDateTime = when (prayer) {
        Prayer.FAJR_STANDARD -> fajrStandard
        Prayer.FAJR -> fajr
        Prayer.SUNRISE -> sunrise
        Prayer.DHUHR -> dhuhr
        Prayer.ASR -> asr
        Prayer.MAGHRIB -> maghrib
        Prayer.ISHA -> isha
    }
}

/** Which Fajr moments produce an alert/adhan. Display of the schedule never depends on this. */
enum class FajrMode(val arabicLabel: String, val arabicHelp: String) {
    STANDARD_ONLY("الفجر فقط", "أذان وتنبيه عند الفجر فقط. لا أذان ولا تنبيه عند الفجر الصادق."),
    BOTH("الفجر والفجر الصادق", "أذان وتنبيه عند الفجر، ثم أذان وتنبيه مستقل عند الفجر الصادق."),
    SADIQ_ONLY("الفجر الصادق فقط", "أذان وتنبيه عند الفجر الصادق فقط. لا أذان ولا تنبيه عند الفجر.");

    fun includes(p: Prayer): Boolean = when (p) {
        Prayer.FAJR_STANDARD -> this != SADIQ_ONLY
        Prayer.FAJR -> this != STANDARD_ONLY
        else -> true
    }
}

enum class AsrMethod(val shadowFactor: Int, val arabicName: String) {
    SHAFII(1, "الجمهور (الشافعي) - ظل مثل الشيء"),
    HANAFI(2, "الحنفي - ظل مثلا الشيء")
}
