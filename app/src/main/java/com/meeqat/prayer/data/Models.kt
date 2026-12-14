package com.meeqat.prayer.data

import com.meeqat.prayer.domain.AsrMethod
import com.meeqat.prayer.domain.FajrMode
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.SkyStyle

enum class LocationMode { DEFAULT, MANUAL, GPS }

enum class ThemeMode(val arabicLabel: String) { SYSTEM("حسب النظام"), LIGHT("فاتح"), DARK("داكن") }

enum class AlertSound(val arabicLabel: String) {
    ADHAN("أذان كامل"),
    NOTIFICATION("إشعار فقط (نغمة الإشعارات المعتادة)"),
    SILENT("صامت (إشعار بلا صوت)")
}

/** Legacy preset list, replaced by free numeric entry (ReminderWait). Kept only as a migration note. */
val REMINDER_OPTIONS = listOf(0, 5, 10, 15, 30)

data class PrayerAlert(
    val enabled: Boolean = true,
    val reminderMinutes: Int = 0,
    val sound: AlertSound = AlertSound.NOTIFICATION,
    /** Optional audio file just for this prayer (overrides the global file). */
    val audioUri: String? = null,
    val audioName: String? = null,
    /** Iqama (independent of the adhan): on/off, wait after the prayer time, and its own sound reference. */
    val iqamaEnabled: Boolean = false,
    val iqamaWaitMinutes: Int = IqamaWait.DEFAULT,
    /**
     * True once this prayer's iqama was set for THIS prayer (including «إيقاف», which is custom with enabled = false).
     * False means the prayer follows [AppSettings.generalIqamaEnabled] and [AppSettings.generalIqamaWaitMinutes].
     */
    val iqamaIsCustom: Boolean = false,
    val iqamaSound: String = SoundRef.lib(IqamaLibrary.DEFAULT_STORED_ID),
    /** True once the type was chosen for THIS prayer explicitly; false means it follows [AppSettings.generalAlertSound]. */
    val soundIsCustom: Boolean = false,
    /**
     * This prayer's own reminder sound. Null means the prayer's own default phrase (Fajr «اقتربت صلاة الفجر», and so
     * on), which is the state of a fresh install: there is no single shared reminder sound any more.
     */
    val reminderSoundId: String? = null,
    /**
     * True once this prayer's reminder minutes were set for THIS prayer (including «إيقاف», which is custom with 0).
     * False means the prayer follows [AppSettings.generalReminderMinutes]; the two are never added together.
     */
    val reminderIsCustom: Boolean = false
) {
    companion object {
        /**
         * The iqama state of a fresh install, per prayer, as he confirmed it word for word: the general switch is off,
         * and each prayer carries its own switch already on — الفجر الصادق، الظهر، العصر، المغرب، العشاء — while the
         * plain «الفجر» stays off until he turns it on himself. Each one counts as his own choice ([iqamaIsCustom]), or
         * the general switch being off would silence them all. The wait is still [IqamaWait.DEFAULT] everywhere.
         */
        fun defaultFor(p: Prayer): PrayerAlert {
            val on = p != Prayer.FAJR_STANDARD
            return PrayerAlert(iqamaEnabled = on, iqamaIsCustom = true)
        }
    }
}

/** Free numeric entry of the wait between adhan and iqama. Any positive whole number of minutes up to one day. */
object IqamaWait {
    const val DEFAULT = 10
    /**
     * Technical limit: the alert planner looks one day back and two days ahead, and the iqama must fall before the
     * next day's cycle, so a wait longer than 24 h (1440 min) could not be scheduled reliably.
     */
    const val MAX = 1440

    /**
     * User-facing limit (user spec): an iqama wait beyond 30 minutes means missing the congregational
     * prayer, so it is rejected with that exact message, shown as a transient snackbar, never stored.
     */
    const val USER_MAX = 30

    sealed class Parsed {
        data class Ok(val minutes: Int) : Parsed()
        /** [transient] marks rejections shown only as a short snackbar, never as a field error. */
        data class Bad(val message: String, val transient: Boolean = false) : Parsed()
    }

    private fun asciiDigits(s: String): String = buildString {
        for (c in s) append(when (c) { in '\u0660'..'\u0669' -> '0' + (c - '\u0660'); in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0'); else -> c })
    }

    fun parse(input: String): Parsed {
        val t = asciiDigits(input.trim())
        if (t.isEmpty()) return Parsed.Bad("اكتب عدد الدقائق.")
        if (t.startsWith("-")) return Parsed.Bad("لا يمكن إدخال قيمة سالبة.")
        if (!t.all { it in '0'..'9' }) return Parsed.Bad("اكتب أرقامًا صحيحة فقط (بدون كسور أو رموز أو حروف).")
        val v = t.trimStart('0').ifEmpty { "0" }
        if (v.length > 9) return Parsed.Bad("الرقم كبير جدًا. الحد الأقصى ${USER_MAX} دقيقة.", transient = true)
        val n = v.toInt()
        if (n < 1) return Parsed.Bad("أقل مدة دقيقة واحدة.")
        if (n > USER_MAX) return Parsed.Bad("ستفوتك صلاة الجماعة", transient = true)
        return Parsed.Ok(n)
    }
}

/** Free numeric entry of the pre-prayer reminder. Any whole number of minutes up to two hours;
 *  zero is not typed but chosen through the «إيقاف» chip, so 1 is the minimum here. */
object ReminderWait {
    /** The reminder lead a fresh install starts with: ten minutes before the adhan, already in the field. */
    const val DEFAULT = 10
    const val MAX = 120

    sealed class Parsed { data class Ok(val minutes: Int) : Parsed(); data class Bad(val message: String) : Parsed() }

    private fun asciiDigits(s: String): String = buildString {
        for (c in s) append(when (c) { in '\u0660'..'\u0669' -> '0' + (c - '\u0660'); in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0'); else -> c })
    }

    fun parse(input: String): Parsed {
        val t = asciiDigits(input.trim())
        if (t.isEmpty()) return Parsed.Bad("اكتب عدد الدقائق، أو اختر «إيقاف».")
        if (t.startsWith("-")) return Parsed.Bad("لا يمكن إدخال قيمة سالبة.")
        if (!t.all { it in '0'..'9' }) return Parsed.Bad("اكتب أرقامًا صحيحة فقط (بدون كسور أو رموز أو حروف).")
        val v = t.trimStart('0').ifEmpty { "0" }
        if (v.length > 9) return Parsed.Bad("الرقم كبير جدًا. الحد الأقصى ${MAX} دقيقة (ساعتان).")
        val n = v.toInt()
        if (n < 1) return Parsed.Bad("أقل مدة دقيقة واحدة؛ وللإلغاء اختر «إيقاف».")
        if (n > MAX) return Parsed.Bad("الحد الأقصى ${MAX} دقيقة (ساعتان) قبل الصلاة.")
        return Parsed.Ok(n)
    }
}

data class AppSettings(
    val locationMode: LocationMode = LocationMode.DEFAULT,
    val manualLocation: SavedLocation? = null,
    val gpsLocation: SavedLocation? = null,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /**
     * The widget's own theme, independent of [theme]: the app can be dark while the card is light. It starts equal to
     * [theme] once, on the first start after the update that introduced it, and never follows it afterwards.
     */
    val widgetTheme: ThemeMode = ThemeMode.SYSTEM,
    val asr: AsrMethod = AsrMethod.SHAFII,
    val use24Hour: Boolean = false,
    val arabicDigits: Boolean = true,
    val showCountdown: Boolean = true,
    /** Which shape the home sky card draws: vertical (his default) or the horizontal arc. */
    val skyStyle: SkyStyle = SkyStyle.VERTICAL,
    /**
     * His own correction of the Hijri date in whole days (-2..+2), set by tapping the date on the home card.
     * The Umm al-Qura tables can differ by a day from the sighting he follows, and this is the only way to fix it.
     */
    val hijriOffsetDays: Int = 0,
    /**
     * General default alert type and the SINGLE control of it: every prayer follows it unless that prayer's type
     * was chosen explicitly (soundIsCustom). (Replaces the removed master adhan switch: notification-only here is
     * exactly what the old switch's OFF did.)
     */
    val generalAlertSound: AlertSound = AlertSound.ADHAN,
    /**
     * The master adhan switch of this version: when false no adhan plays and the alert falls back to a plain
     * notification. v20 replaces it with [generalAlertSound] alone; it stays here until that port.
     */
    val adhanEnabled: Boolean = true,
    /** The pre-adhan reminder's own sound: independent of the adhan and iqama sounds. */
    val reminderSoundId: String = ReminderLibrary.DEFAULT_ID,
    /** Whether the reminder makes a sound at all. On by default: the reminder is useless if it is silent. */
    val reminderSoundEnabled: Boolean = true,
    /** One reminder for every prayer: minutes before the prayer, 0 = off. A prayer's own value wins over this one. */
    val generalReminderMinutes: Int = ReminderWait.DEFAULT,
    /** One reminder phrase for every prayer. Null means every prayer plays its own phrase (the behaviour before it). */
    val generalReminderSoundId: String? = null,
    /**
     * Optional ways to stop a playing adhan. They only stop the sound, never the schedule.
     *
     * CHANGED ON PURPOSE (vc52): this one now defaults to ON. v31 shipped it off, but a fresh install then had no way
     * to stop a playing adhan except the notification, and pressing the volume button only lowered the alarm level
     * while the adhan kept playing. [stopOnFlip] stays OFF, as it was.
     */
    val stopOnVolumeKey: Boolean = true,
    /**
     * The adhan's own level: while on, the run sets the ALARM stream to [adhanVolumePercent] and puts the old one back.
     *
     * CHANGED ON PURPOSE (vc52): defaults to ON. v31 shipped it off (its synthetic default constructor loads const/4 0
     * into this field, mask bit 8192), which is why a fresh install could play a silent adhan when the alarm stream
     * happened to be at 0. The percentage default stays 80.
     */
    val adhanVolumeOn: Boolean = true,
    /** The level he picked for the adhan, 0..100 of the alarm stream's maximum. */
    val adhanVolumePercent: Int = 80,
    val stopOnFlip: Boolean = false,
    val adhanUri: String? = SoundRef.lib(AdhanLibrary.DEFAULT_ID),
    val adhanName: String? = AdhanLibrary.byId(AdhanLibrary.DEFAULT_ID)?.nameAr,
    /** General iqama sound mode. While ON, every iqama plays [iqamaGeneralSound]; while OFF each prayer plays its own kept sound. */
    /**
     * The general iqama switch: every prayer that is NOT custom follows it. OFF by default, because the iqama now starts
     * per prayer (see [PrayerAlert.defaultFor]): Dhuhr, Asr, Maghrib and Isha on, Fajr off. The minutes stay ten.
     */
    val generalIqamaEnabled: Boolean = false,
    /** The general wait between the end of the adhan and the iqama, in minutes. A prayer's own value wins. */
    val generalIqamaWaitMinutes: Int = IqamaWait.DEFAULT,
    val iqamaGeneralEnabled: Boolean = true,
    /** The one iqama sound used for every prayer while [iqamaGeneralEnabled] is on. */
    val iqamaGeneralSound: String = SoundRef.lib(IqamaLibrary.DEFAULT_ID),
    val fajrMode: FajrMode = FajrMode.BOTH,
    val alerts: Map<Prayer, PrayerAlert> = Prayer.alertables.associateWith { PrayerAlert.defaultFor(it) },
    /**
     * The persistent status notification (next prayer, its time, Hijri date, countdown). ON by default, like the
     * prayer apps the user compared with; it can be turned off from the settings or from the system.
     */
    val showStatusNotification: Boolean = true,
    /** App opens so far (counted once per process), for the permission ask cadence. */
    val permsOpenCount: Int = 0,
    /** The open number at which the permission ask shows next; «Later» sets it to the current open + 2. */
    val permsNextAskOpen: Int = 1
) {
    /** The location used for every calculation. Manual choice is never replaced by GPS automatically. */
    val activeLocation: SavedLocation
        get() = when (locationMode) {
            LocationMode.MANUAL -> manualLocation ?: EgyptLocations.DEFAULT
            LocationMode.GPS -> gpsLocation ?: manualLocation ?: EgyptLocations.DEFAULT
            LocationMode.DEFAULT -> EgyptLocations.DEFAULT
        }

    fun alertFor(p: Prayer): PrayerAlert = alerts[p] ?: PrayerAlert.defaultFor(p)

    /**
     * The reminder sound that really plays for [p]: his own choice for that prayer, else that prayer's phrase.
     * Null when the reminder is silent, which is the only case where nothing is played.
     */
    fun reminderSoundFor(p: Prayer): String? = reminderSoundFor(p, null)

    /**
     * The same, for a reminder that fires at [at]: on a Friday the default phrase for Dhuhr is the bundled
     * «صلاة الجمعة بعد قليل». A phrase he chose for that prayer, or a general phrase he chose, still wins.
     */
    fun reminderSoundFor(p: Prayer, at: java.time.ZonedDateTime?): String? =
        if (!reminderSoundEnabled) null
        // The order is the rule: the prayer's own phrase wins, then the general phrase, then the prayer's default.
        else alertFor(p).reminderSoundId ?: generalReminderSoundId ?: ReminderLibrary.defaultFor(
            p, at?.toLocalDate() ?: java.time.LocalDate.now(java.time.ZoneId.of("Africa/Cairo"))
        )

    /**
     * The ONE place that decides the reminder minutes of [p]: its own value once it was made custom, else the general
     * value. Nothing else may read [PrayerAlert.reminderMinutes] or [generalReminderMinutes] to take a decision.
     */
    fun reminderMinutesFor(p: Prayer): Int =
        alertFor(p).let { if (it.reminderIsCustom) it.reminderMinutes else generalReminderMinutes }

    /** The alert type that actually applies to [p]: its own explicit choice when set, else the general default. */
    fun alertSoundFor(p: Prayer): AlertSound = alertFor(p).let { if (it.soundIsCustom) it.sound else generalAlertSound }

    /** Audio file used for a prayer: its own file if set, else the global one. */
    fun audioUriFor(p: Prayer): String? = alertFor(p).audioUri ?: adhanUri

    /** The iqama sound that actually plays for [p]: the general one while general mode is on, else the prayer's own kept sound. */
    fun iqamaSoundFor(p: Prayer): String = if (iqamaGeneralEnabled) iqamaGeneralSound else alertFor(p).iqamaSound

    /**
     * Automatic cleanup when an imported sound is deleted from the library: every setting that referenced it
     * reverts to its default — the bundled bird tone for any iqama setting (general or per-prayer), and no
     * special file for any adhan setting (a prayer then uses the general adhan sound, exactly like a prayer
     * that never had its own file). Settings that never used the deleted sound stay exactly as they are.
     * The returned flag tells whether the sound was in use anywhere, so the caller can tell the user.
     */
    fun resetDeletedSound(ref: String): Pair<AppSettings, Boolean> {
        var used = false
        val newAlerts = alerts.mapValues { (_, a) ->
            val iqamaHit = a.iqamaSound == ref
            val adhanHit = a.audioUri == ref
            if (iqamaHit || adhanHit) used = true
            a.copy(
                iqamaSound = if (iqamaHit) SoundRef.lib(IqamaLibrary.DEFAULT_ID) else a.iqamaSound,
                audioUri = if (adhanHit) null else a.audioUri,
                audioName = if (adhanHit) null else a.audioName
            )
        }
        if (iqamaGeneralSound == ref || adhanUri == ref) used = true
        return copy(
            iqamaGeneralSound = if (iqamaGeneralSound == ref) SoundRef.lib(IqamaLibrary.DEFAULT_ID) else iqamaGeneralSound,
            adhanUri = if (adhanUri == ref) null else adhanUri,
            adhanName = if (adhanUri == ref) null else adhanName,
            alerts = newAlerts
        ) to used
    }

    /** True when an alert for [p] will actually be scheduled (prayer enabled AND allowed by the Fajr mode). */
    /** The iqama has its own switch: independent of the prayer alert switch and of the alert type; only a Fajr mode that excludes [p] stops it (its settings are kept). */
    fun iqamaActive(p: Prayer): Boolean = p.alertable && iqamaEnabledFor(p) && fajrMode.includes(p)

    /** The iqama switch that really counts for [p]: its own while custom, the general one otherwise. */
    fun iqamaEnabledFor(p: Prayer): Boolean =
        alertFor(p).let { if (it.iqamaIsCustom) it.iqamaEnabled else generalIqamaEnabled }

    /** The iqama wait that really counts for [p], on the same rule. The two are never added together. */
    fun iqamaWaitFor(p: Prayer): Int =
        alertFor(p).let { if (it.iqamaIsCustom) it.iqamaWaitMinutes else generalIqamaWaitMinutes }

    fun alertActive(p: Prayer): Boolean = p.alertable && alertFor(p).enabled && fajrMode.includes(p)
}
