package com.meeqat.prayer.domain

import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.chrono.HijrahDate

object Formatting {
    private val ARABIC_DIGITS = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')

    fun digits(s: String, arabic: Boolean): String =
        if (!arabic) s else buildString { for (c in s) append(if (c in '0'..'9') ARABIC_DIGITS[c - '0'] else c) }

    fun time(t: ZonedDateTime, use24: Boolean, arabic: Boolean): String {
        val h = t.hour
        val m = t.minute.toString().padStart(2, '0')
        val s = if (use24) "${h.toString().padStart(2, '0')}:$m" else {
            val h12 = if (h % 12 == 0) 12 else h % 12
            "$h12:$m ${if (h < 12) "ص" else "م"}"
        }
        return digits(s, arabic)
    }

    fun countdown(d: Duration, arabic: Boolean): String {
        val total = d.seconds.coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return digits("%02d:%02d:%02d".format(h, m, s), arabic)
    }

    private val GREGORIAN_MONTHS = listOf(
        "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
        "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
    )
    private val HIJRI_MONTHS = listOf(
        "محرم", "صفر", "ربيع الأول", "ربيع الآخر", "جمادى الأولى", "جمادى الآخرة",
        "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة"
    )
    private val DAYS = mapOf(
        java.time.DayOfWeek.SATURDAY to "السبت", java.time.DayOfWeek.SUNDAY to "الأحد",
        java.time.DayOfWeek.MONDAY to "الاثنين", java.time.DayOfWeek.TUESDAY to "الثلاثاء",
        java.time.DayOfWeek.WEDNESDAY to "الأربعاء", java.time.DayOfWeek.THURSDAY to "الخميس",
        java.time.DayOfWeek.FRIDAY to "الجمعة"
    )

    fun monthName(month: Int) = GREGORIAN_MONTHS[month - 1]

    /** «الجمعة» alone, for the widget header. */
    fun weekday(date: LocalDate, arabic: Boolean): String = digits(DAYS.getValue(date.dayOfWeek), arabic)

    /** «٤ ديسمبر»: the Gregorian day and month without the year, for the widget header. */
    fun gregorianDayMonth(date: LocalDate, arabic: Boolean): String =
        digits("${date.dayOfMonth} ${monthName(date.monthValue)}", arabic)

    /** «٢٤ جمادى الآخرة»: the Hijri day and month without the year, for the widget header. */
    fun hijriDayMonth(date: LocalDate, arabic: Boolean, offsetDays: Int = 0): String? = runCatching {
        val h = HijrahDate.from(date.plusDays(offsetDays.toLong()))
        digits("${h.get(java.time.temporal.ChronoField.DAY_OF_MONTH)} " +
            HIJRI_MONTHS[h.get(java.time.temporal.ChronoField.MONTH_OF_YEAR) - 1], arabic)
    }.getOrNull()


    fun gregorian(date: LocalDate, arabic: Boolean): String =
        digits("${DAYS.getValue(date.dayOfWeek)} ${date.dayOfMonth} ${monthName(date.monthValue)} ${date.year}", arabic)

    /**
     * Hijri date computed locally (Umm al-Qura tables). May differ by a day from local moon sighting, so
     * [offsetDays] is the user's own correction (-2..+2), applied to the date before conversion.
     */
    fun hijri(date: LocalDate, arabic: Boolean, offsetDays: Int = 0): String? = runCatching {
        val h = HijrahDate.from(date.plusDays(offsetDays.toLong()))
        digits("${h.get(java.time.temporal.ChronoField.DAY_OF_MONTH)} " +
            "${HIJRI_MONTHS[h.get(java.time.temporal.ChronoField.MONTH_OF_YEAR) - 1]} " +
            "${h.get(java.time.temporal.ChronoField.YEAR)} هـ", arabic)
    }.getOrNull()
}
