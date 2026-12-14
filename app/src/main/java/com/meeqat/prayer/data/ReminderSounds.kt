package com.meeqat.prayer.data

import android.content.Context
import com.meeqat.prayer.domain.Prayer

/**
 * One bundled pre-adhan reminder sound. [temporary] is an internal marker only: it says this file may still be
 * replaced by a better recording. It is never shown in the interface; the entry is labelled with [title] alone.
 */
data class ReminderSound(
    val id: String, val title: String, val rawName: String,
    val isDefault: Boolean = false, val temporary: Boolean = false
)

/**
 * The reminder sounds that ship inside the app (res/raw). The stored setting is always the stable [ReminderSound.id],
 * never a resource number, so a choice survives an app update that renumbers resources, and the list is one place
 * instead of names scattered across screens and services.
 */
object ReminderLibrary {
    /** His own recording of «اقتربت الصلاة»: no longer the single shared choice, but still an option for one prayer. */
    const val DEFAULT_ID = "reminder_approaching_prayer"

    /**
     * Each prayer's own phrase, which is what plays when he has not picked another sound for that prayer. There is no
     * single shared reminder sound any more: Fajr says «اقتربت صلاة الفجر», Dhuhr «اقتربت صلاة الظهر», and so on.
     * The two Fajr moments share the Fajr phrase, because both are Fajr to the listener.
     */
    /**
     * The phrase a prayer's reminder falls back to on [date]. Friday is the one day the app speaks differently: the
     * bundle carries «صلاة الجمعة بعد قليل» (pre_07), and on a Friday that is what the Dhuhr reminder says. A phrase he
     * chose for that prayer himself still wins, because this is only the default.
     */
    fun defaultFor(p: Prayer, date: java.time.LocalDate): String =
        if (p == Prayer.DHUHR && date.dayOfWeek == java.time.DayOfWeek.FRIDAY) FRIDAY_DHUHR
        else defaultFor(p)

    /** The bundled Friday reminder clip: «صلاة الجمعة بعد قليل». */
    const val FRIDAY_DHUHR = "pre_07"

    fun defaultFor(p: Prayer): String = when (p) {
        Prayer.FAJR_STANDARD, Prayer.FAJR -> "pre_02"
        Prayer.DHUHR -> "pre_03"
        Prayer.ASR -> "pre_01"
        Prayer.MAGHRIB -> "pre_04"
        Prayer.ISHA -> "pre_05"
        Prayer.SUNRISE -> DEFAULT_ID
    }

    /**
     * His own recording first, then the bundled reminder clips: the five «اقتربت صلاة …» phrases in prayer order,
     * then the six «صلاة … بعد قليل» phrases. الجمعة has no row of its own in the prayer table, so its clip stays a
     * choice for whoever wants it rather than a slot the app fills by itself.
     */
    val ALL: List<ReminderSound> = listOf(
        ReminderSound(DEFAULT_ID, "اقتربت الصلاة", "reminder_approaching_prayer", isDefault = true),

        ReminderSound("pre_02", "اقتربت صلاة الفجر", "pre_02"),
        ReminderSound("pre_03", "اقتربت صلاة الظهر", "pre_03"),
        ReminderSound("pre_01", "اقتربت صلاة العصر", "pre_01"),
        ReminderSound("pre_04", "اقتربت صلاة المغرب", "pre_04"),
        ReminderSound("pre_05", "اقتربت صلاة العشاء", "pre_05"),

        ReminderSound("pre_09", "صلاة الفجر بعد قليل", "pre_09"),
        ReminderSound("pre_06", "صلاة الظهر بعد قليل", "pre_06"),
        ReminderSound("pre_10", "صلاة العصر بعد قليل", "pre_10"),
        ReminderSound("pre_08", "صلاة المغرب بعد قليل", "pre_08"),
        ReminderSound("pre_11", "صلاة العشاء بعد قليل", "pre_11"),
        ReminderSound("pre_07", "صلاة الجمعة بعد قليل", "pre_07"),
    )

    /** The chosen sound, or the default when nothing was chosen yet or the stored id is unknown. */
    fun byId(id: String?): ReminderSound = ALL.firstOrNull { it.id == id } ?: ALL.first()

    /** The raw resource for a sound, or 0 when this build does not carry the file. */
    fun rawId(ctx: Context, id: String?): Int =
        runCatching { ctx.resources.getIdentifier(byId(id).rawName, "raw", ctx.packageName) }.getOrDefault(0)

    /**
     * The bundled bytes decide a channel's identity, not just the sound id: a channel's sound cannot be changed after
     * it is created, so a NEW recording under the same id must reach a NEW channel or the phone keeps playing the old
     * file forever. The raw length is enough to tell one recording from another.
     */
    fun bundleVersion(ctx: Context, id: String?): Int =
        runCatching { ctx.resources.openRawResource(rawId(ctx, id)).use { it.available() } }.getOrDefault(0)

    /** The sounds this build can actually play. A missing file is left out instead of showing a dead entry. */
    fun available(ctx: Context): List<ReminderSound> = ALL.filter { rawId(ctx, it.id) != 0 }
}
