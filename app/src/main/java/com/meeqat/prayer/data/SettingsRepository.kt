package com.meeqat.prayer.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meeqat.prayer.domain.AsrMethod
import com.meeqat.prayer.domain.FajrMode
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.SkyStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "meeqat_settings")

class SettingsRepository(private val context: Context) {

    private object K {
        val mode = stringPreferencesKey("location_mode")
        val theme = stringPreferencesKey("theme")
        /** The widget's own theme: separate from [theme] so the card and the screens can differ. */
        val widgetTheme = stringPreferencesKey("widget_theme")
        val asr = stringPreferencesKey("asr")
        val h24 = booleanPreferencesKey("use24h")
        val digits = booleanPreferencesKey("arabic_digits")
        val countdown = booleanPreferencesKey("show_countdown")
        val skyStyle = stringPreferencesKey("sky_style")
        val hijriOffset = intPreferencesKey("hijri_offset_days")
        val statusNotif = booleanPreferencesKey("status_notification")
        val permsOpenCount = intPreferencesKey("perms_open_count")
        val permsNextAsk = intPreferencesKey("perms_next_ask_open")
        val adhanOn = booleanPreferencesKey("adhan_enabled")
        val reminderSound = stringPreferencesKey("reminder_sound")
        val reminderSoundOn = booleanPreferencesKey("reminder_sound_on")
        val stopVol = booleanPreferencesKey("stop_on_volume")
        val adhanVolOn = booleanPreferencesKey("adhan_volume_on")
        val adhanVolPct = intPreferencesKey("adhan_volume_percent")
        val stopFlip = booleanPreferencesKey("stop_on_flip")
        val adhanUri = stringPreferencesKey("adhan_uri")
        val adhanName = stringPreferencesKey("adhan_name")
        val generalSound = stringPreferencesKey("adhan_general_sound")
        fun locDistrict(prefix: String) = stringPreferencesKey("loc_${prefix}_district")
        fun locPlaceId(prefix: String) = stringPreferencesKey("loc_${prefix}_place_id")
        fun enabled(p: Prayer) = booleanPreferencesKey("alert_${p.name}_enabled")
        fun reminder(p: Prayer) = intPreferencesKey("alert_${p.name}_reminder")
        fun reminderCustom(p: Prayer) = booleanPreferencesKey("alert_${p.name}_reminder_custom")
        /** This prayer's own reminder sound. Absent means null: the prayer's own default phrase. */
        fun reminderSound(p: Prayer) = stringPreferencesKey("alert_${p.name}_reminder_sound")
        val generalReminder = intPreferencesKey("general_reminder_minutes")
        val generalReminderSound = stringPreferencesKey("general_reminder_sound")
        fun sound(p: Prayer) = stringPreferencesKey("alert_${p.name}_sound")
        fun soundCustom(p: Prayer) = booleanPreferencesKey("alert_${p.name}_sound_custom")
        fun audioUri(p: Prayer) = stringPreferencesKey("alert_${p.name}_audio_uri")
        fun audioName(p: Prayer) = stringPreferencesKey("alert_${p.name}_audio_name")
        val fajrMode = stringPreferencesKey("fajr_mode")
        /** Marker of the one-time move to the new defaults (full adhan, and both Fajr times). */
        val defaultsV18 = booleanPreferencesKey("defaults_v18")
        /** Marker of the one-time move to this build's iqama shape (general off, per prayer on except «الفجر»). */
        val iqamaShapeV19 = booleanPreferencesKey("iqama_shape_v19")
        fun iqamaOn(p: Prayer) = booleanPreferencesKey("iqama_${p.name}_enabled")
        fun iqamaWait(p: Prayer) = intPreferencesKey("iqama_${p.name}_wait")
        fun iqamaSound(p: Prayer) = stringPreferencesKey("iqama_${p.name}_sound")
        val iqamaGeneralOn = booleanPreferencesKey("iqama_general_enabled")
        fun iqamaCustom(p: Prayer) = booleanPreferencesKey("alert_${p.name}_iqama_custom")
        val generalIqamaOn = booleanPreferencesKey("general_iqama_enabled")
        val generalIqamaWait = intPreferencesKey("general_iqama_wait")
        val iqamaGeneralSound = stringPreferencesKey("iqama_general_sound")
        fun locName(prefix: String) = stringPreferencesKey("${prefix}_name")
        fun locGov(prefix: String) = stringPreferencesKey("${prefix}_gov")
        fun locLat(prefix: String) = doublePreferencesKey("${prefix}_lat")
        fun locLon(prefix: String) = doublePreferencesKey("${prefix}_lon")
        fun locSrc(prefix: String) = stringPreferencesKey("${prefix}_src")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { decode(it) }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        var written: AppSettings? = null
        context.dataStore.edit { prefs ->
            val before = decode(prefs)
            val next = transform(before)
            encode(prefs, next, before.widgetTheme)
            written = next
        }
        // The launch window's background is painted before this store can be read, so the mirror follows every write.
        written?.let { ThemeMirror.write(context, it.theme) }
        // Everything the widgets show comes from these settings: repaint them as soon as one changes.
        runCatching { com.meeqat.prayer.widget.WidgetRender.refreshAll(context) }
    }

    suspend fun reset() {
        context.dataStore.edit { it.clear() }
        ThemeMirror.write(context, ThemeMode.SYSTEM)
    }

    /**
     * One-time, on the first start of the build that gave the widget its own theme: the card takes the app's theme as
     * it stands, then the two settings are independent. Written only when the key is missing, so a later app-theme
     * change never reaches the widget.
     */
    /**
     * One-time, on the first start of this build: an install that already has settings is moved to the new iqama shape —
     * the general switch off, الفجر الصادق والظهر والعصر والمغرب والعشاء on with ten minutes, the plain «الفجر» off —
     * because he asked not to uninstall to get it. Only those flags are written: the city, theme, sounds, reminder
     * minutes, alert types and display toggles are read back exactly as stored. The marker makes it final, so a second
     * start never touches a choice he made after the move.
     */
    suspend fun applyIqamaShapeV19() {
        val prefs = context.dataStore.data.first()
        if (prefs[K.iqamaShapeV19] == true) return
        // A fresh install stores nothing: its defaults already are this shape, so only the marker is written.
        val existingInstall = prefs.asMap().isNotEmpty()
        context.dataStore.edit { p ->
            if (existingInstall) {
                p[K.generalIqamaOn] = false
                for (pr in Prayer.alertables) {
                    val shape = PrayerAlert.defaultFor(pr)
                    p[K.iqamaOn(pr)] = shape.iqamaEnabled
                    p[K.iqamaCustom(pr)] = true
                    p[K.iqamaWait(pr)] = IqamaWait.DEFAULT
                }
            }
            p[K.iqamaShapeV19] = true
        }
    }

    suspend fun adoptWidgetThemeFromAppTheme() {
        // Read first: this runs on every start, and a value already written must not be written again on each launch.
        if (context.dataStore.data.first()[K.widgetTheme] != null) return
        context.dataStore.edit { prefs ->
            if (prefs[K.widgetTheme] == null) prefs[K.widgetTheme] = enumOf(prefs[K.theme], ThemeMode.SYSTEM).name
        }
    }

    private fun readLoc(p: Preferences, prefix: String): SavedLocation? {
        val lat = p[K.locLat(prefix)] ?: return null
        val lon = p[K.locLon(prefix)] ?: return null
        return SavedLocation(
            p[K.locName(prefix)] ?: "", p[K.locGov(prefix)] ?: "", lat, lon,
            runCatching { LocationSource.valueOf(p[K.locSrc(prefix)] ?: "") }.getOrDefault(LocationSource.CATALOG),
            p[K.locDistrict(prefix)] ?: "", p[K.locPlaceId(prefix)] ?: ""
        )
    }

    private fun writeLoc(p: androidx.datastore.preferences.core.MutablePreferences, prefix: String, l: SavedLocation?) {
        if (l == null) {
            p.remove(K.locName(prefix)); p.remove(K.locGov(prefix)); p.remove(K.locLat(prefix))
            p.remove(K.locLon(prefix)); p.remove(K.locSrc(prefix)); p.remove(K.locDistrict(prefix)); p.remove(K.locPlaceId(prefix))
        } else {
            p[K.locName(prefix)] = l.name; p[K.locGov(prefix)] = l.governorate
            p[K.locLat(prefix)] = l.latitude; p[K.locLon(prefix)] = l.longitude; p[K.locSrc(prefix)] = l.source.name
            p[K.locDistrict(prefix)] = l.district; p[K.locPlaceId(prefix)] = l.placeId
        }
    }

    private inline fun <reified E : Enum<E>> enumOf(s: String?, default: E): E =
        runCatching { enumValueOf<E>(s ?: "") }.getOrDefault(default)

    private fun decode(p: Preferences): AppSettings {
        val d = AppSettings()
        // A stored name from the old seven-recording library now points at the recording that replaced it, so the
        // choice keeps working and the screen shows the name of the file that will really play.
        val adhanRef = SoundStore.canonical(
            (p[K.adhanUri] ?: SoundRef.lib(AdhanLibrary.DEFAULT_ID)).takeUnless { SoundStore.isLegacyRef(it) }
        )
        // Iqama can never be empty, so the stored reference or the library default is canonicalised and the
        // canonical form is always non-null; SoundStore.canonical() is nullable because its input may be null.
        val iqamaDefault = SoundRef.lib(IqamaLibrary.DEFAULT_STORED_ID)
        return AppSettings(
            locationMode = enumOf(p[K.mode], LocationMode.DEFAULT),
            manualLocation = readLoc(p, "manual"),
            gpsLocation = readLoc(p, "gps"),
            theme = enumOf(p[K.theme], ThemeMode.SYSTEM),
            // Until the one-time migration writes it, the card inherits the app's theme: a widget repaint that lands
            // before the app is opened after the update must not jump to a different look.
            widgetTheme = enumOf(p[K.widgetTheme] ?: p[K.theme], ThemeMode.SYSTEM),
            asr = enumOf(p[K.asr], AsrMethod.SHAFII),
            use24Hour = p[K.h24] ?: d.use24Hour,
            arabicDigits = p[K.digits] ?: d.arabicDigits,
            showCountdown = p[K.countdown] ?: d.showCountdown,
            skyStyle = enumOf(p[K.skyStyle], SkyStyle.VERTICAL),
            hijriOffsetDays = (p[K.hijriOffset] ?: d.hijriOffsetDays).coerceIn(-2, 2),
            showStatusNotification = p[K.statusNotif] ?: d.showStatusNotification,
            permsOpenCount = p[K.permsOpenCount] ?: d.permsOpenCount,
            permsNextAskOpen = p[K.permsNextAsk] ?: d.permsNextAskOpen,
            reminderSoundId = ReminderLibrary.byId(p[K.reminderSound]).id,
            generalReminderMinutes = (p[K.generalReminder] ?: d.generalReminderMinutes).let { if (it in 0..ReminderWait.MAX) it else 0 },
            generalReminderSoundId = p[K.generalReminderSound]?.takeIf { it.isNotBlank() },
            reminderSoundEnabled = p[K.reminderSoundOn] ?: d.reminderSoundEnabled,
            stopOnVolumeKey = p[K.stopVol] ?: d.stopOnVolumeKey,
            adhanVolumeOn = p[K.adhanVolOn] ?: d.adhanVolumeOn,
            adhanVolumePercent = (p[K.adhanVolPct] ?: d.adhanVolumePercent).coerceIn(0, 100),
            stopOnFlip = p[K.stopFlip] ?: d.stopOnFlip,
            adhanUri = adhanRef,
            adhanName = SoundStore.displayName(null, adhanRef, p[K.adhanName]).takeUnless { SoundStore.isLegacyRef(p[K.adhanUri]) },
            generalIqamaEnabled = p[K.generalIqamaOn] ?: d.generalIqamaEnabled,
            generalIqamaWaitMinutes = (p[K.generalIqamaWait] ?: d.generalIqamaWaitMinutes).coerceIn(1, IqamaWait.USER_MAX),
            iqamaGeneralEnabled = p[K.iqamaGeneralOn] ?: d.iqamaGeneralEnabled,
            iqamaGeneralSound = SoundStore.canonical(p[K.iqamaGeneralSound] ?: iqamaDefault) ?: iqamaDefault,
            // One-time move to the new default «الفجر والفجر الصادق» (v18): whatever the store still holds from before
            // the move is the old default or a value chosen when the old default was the only one offered, so it is
            // moved once. After the marker is written, a scope he picks is never touched again.
            fajrMode = when {
                p[K.defaultsV18] != true -> FajrMode.BOTH
                else -> enumOf(p[K.fajrMode], FajrMode.BOTH)
            },
            // The removed master adhan switch migrates onto the general type: a stored OFF meant "everything arrives
            // as plain notifications" (= NOTIFICATION, and explicitly set per-prayer types are kept); otherwise the
            // stored general type — always wins when present — or the default applies.
            generalAlertSound = when {
                // A stored type is a real choice; only the OLD default («إشعار فقط») moves, and only once, to the new
                // default «أذان كامل». The marker written below makes that move final.
                p[K.generalSound] != null -> {
                    val stored = enumOf(p[K.generalSound], AlertSound.NOTIFICATION)
                    if (p[K.defaultsV18] != true && stored == AlertSound.NOTIFICATION) AlertSound.ADHAN else stored
                }
                // The removed master switch's OFF meant plain notifications: an explicit choice, kept.
                p[K.adhanOn] == false -> AlertSound.NOTIFICATION
                else -> AlertSound.ADHAN
            },
            alerts = Prayer.alertables.associateWith { pr ->
                val storedSound = p[K.sound(pr)]
                val decodedSound = enumOf(storedSound, AlertSound.NOTIFICATION)
                PrayerAlert(
                    enabled = p[K.enabled(pr)] ?: true,
                    reminderMinutes = (p[K.reminder(pr)] ?: 0).let { if (it in 0..ReminderWait.MAX) it else 0 },
                    // Migration: the flag is missing in everything written before this update, and then a stored value
                    // above zero was that prayer's own choice, so an existing user's reminders do not change at all.
                    reminderIsCustom = migrateReminderIsCustom(p[K.reminderCustom(pr)], p[K.reminder(pr)] ?: 0),
                    // A missing key is null, which is the fresh-install state and what every prayer written before this
                    // key existed loads as: the prayer keeps its own default phrase.
                    reminderSoundId = p[K.reminderSound(pr)],
                    sound = decodedSound,
                    // Migration for data written before the custom flag existed: every type was stored, so a stored
                    // type that differs from the old default (NOTIFICATION) was a deliberate choice and stays in force
                    // as a custom override; rows at the old default now follow the general type. The effective type is
                    // unchanged either way because the general default is NOTIFICATION.
                    soundIsCustom = p[K.soundCustom(pr)] ?: (storedSound != null && decodedSound != AlertSound.NOTIFICATION),
                    audioUri = SoundStore.canonical(p[K.audioUri(pr)].takeUnless { SoundStore.isLegacyRef(it) }),
                    audioName = p[K.audioName(pr)].takeUnless { SoundStore.isLegacyRef(p[K.audioUri(pr)]) },
                    // A missing key is a fresh install and gets that prayer's new default (Dhuhr..Isha on, Fajr off,
                    // already custom). A key that exists is an upgrade and is read exactly as it was stored, so nobody's
                    // iqama changes under them.
                    iqamaEnabled = p[K.iqamaOn(pr)] ?: PrayerAlert.defaultFor(pr).iqamaEnabled,
                    iqamaIsCustom = p[K.iqamaCustom(pr)] ?: (p[K.iqamaOn(pr)]?.let { migrateIqamaIsCustom(it) }
                        ?: PrayerAlert.defaultFor(pr).iqamaIsCustom),
                    iqamaWaitMinutes = (p[K.iqamaWait(pr)] ?: IqamaWait.DEFAULT).let { if (it in 1..IqamaWait.MAX) it else IqamaWait.DEFAULT },
                    iqamaSound = SoundStore.canonical(p[K.iqamaSound(pr)] ?: iqamaDefault) ?: iqamaDefault
                )
            }
        )
    }

    companion object {
        /**
         * The migration rule for a prayer's reminder flag. A missing flag belongs to a build that had no general
         * reminder, so a stored value above zero was that prayer's own choice and stays custom; a stored zero was
         * «off», which is exactly what following a general value of zero gives, so the visible result is the same.
         */
        internal fun migrateReminderIsCustom(storedFlag: Boolean?, storedMinutes: Int): Boolean =
            storedFlag ?: (storedMinutes > 0)

        /**
         * The migration rule for a prayer's iqama flag. A missing flag belongs to a build that had no general iqama, so
         * a stored per-prayer «on» was that prayer's own choice and stays custom; a stored «off» follows the general
         * value, which is off by default, so an existing user's iqama behaves exactly as it did before the update.
         */
        internal fun migrateIqamaIsCustom(storedEnabled: Boolean): Boolean = storedEnabled
    }

    /**
     * [inheritedWidgetTheme] is the widget theme the store resolved before this write. The widget's own key is written
     * only when the value really changed, because while the key is absent the card inherits the app's theme: writing
     * the inherited value on every unrelated settings change would freeze the card on the first write after the update
     * and the one-time migration could never run. An explicit choice always differs from the inherited value, so a
     * choice is always written.
     */
    private fun encode(
        p: androidx.datastore.preferences.core.MutablePreferences,
        s: AppSettings,
        inheritedWidgetTheme: ThemeMode
    ) {
        p[K.mode] = s.locationMode.name
        writeLoc(p, "manual", s.manualLocation)
        writeLoc(p, "gps", s.gpsLocation)
        p[K.theme] = s.theme.name
        if (s.widgetTheme != inheritedWidgetTheme) p[K.widgetTheme] = s.widgetTheme.name
        p[K.asr] = s.asr.name
        p[K.fajrMode] = s.fajrMode.name
        p[K.h24] = s.use24Hour
        p[K.digits] = s.arabicDigits
        p[K.countdown] = s.showCountdown
        p[K.skyStyle] = s.skyStyle.name
        p[K.hijriOffset] = s.hijriOffsetDays.coerceIn(-2, 2)
        p[K.statusNotif] = s.showStatusNotification
        p[K.permsOpenCount] = s.permsOpenCount
        p[K.permsNextAsk] = s.permsNextAskOpen
        p.remove(K.adhanOn)          // the removed master switch: read for migration, never written again
        p[K.reminderSound] = ReminderLibrary.byId(s.reminderSoundId).id
        p[K.reminderSoundOn] = s.reminderSoundEnabled
        p[K.generalReminder] = s.generalReminderMinutes
        val generalReminderSound = s.generalReminderSoundId
        if (generalReminderSound == null) p.remove(K.generalReminderSound) else p[K.generalReminderSound] = generalReminderSound
        p[K.stopVol] = s.stopOnVolumeKey
        p[K.adhanVolOn] = s.adhanVolumeOn
        p[K.adhanVolPct] = s.adhanVolumePercent
        p[K.stopFlip] = s.stopOnFlip
        if (s.adhanUri == null) { p.remove(K.adhanUri); p.remove(K.adhanName) }
        else { p[K.adhanUri] = s.adhanUri; p[K.adhanName] = s.adhanName ?: "" }
        p[K.generalIqamaOn] = s.generalIqamaEnabled
        p[K.generalIqamaWait] = s.generalIqamaWaitMinutes
        p[K.iqamaGeneralOn] = s.iqamaGeneralEnabled
        p[K.iqamaGeneralSound] = s.iqamaGeneralSound
        p[K.generalSound] = s.generalAlertSound.name
        // The move above has run by the time anything is written back, so it never runs a second time.
        p[K.defaultsV18] = true
        for (pr in Prayer.alertables) {
            val a = s.alertFor(pr)
            p[K.enabled(pr)] = a.enabled
            p[K.reminder(pr)] = a.reminderMinutes
            p[K.reminderCustom(pr)] = a.reminderIsCustom
            // Stored when chosen, removed when cleared, so a prayer that was never given a sound carries no key at all.
            val ownReminderSound = a.reminderSoundId
            if (ownReminderSound == null) p.remove(K.reminderSound(pr)) else p[K.reminderSound(pr)] = ownReminderSound
            p[K.sound(pr)] = a.sound.name
            p[K.soundCustom(pr)] = a.soundIsCustom
            if (a.audioUri == null) { p.remove(K.audioUri(pr)); p.remove(K.audioName(pr)) }
            else { p[K.audioUri(pr)] = a.audioUri; p[K.audioName(pr)] = a.audioName ?: "" }
            p[K.iqamaOn(pr)] = a.iqamaEnabled
            p[K.iqamaCustom(pr)] = a.iqamaIsCustom
            p[K.iqamaWait(pr)] = a.iqamaWaitMinutes
            p[K.iqamaSound(pr)] = a.iqamaSound
        }
    }
}
