package com.meeqat.prayer

import android.app.Application
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Reads AppSettings through the repository's private decode, so legacy preference rows can be simulated in memory. */
private fun decodeLegacy(repo: SettingsRepository, vararg pairs: Preferences.Pair<*>): AppSettings {
    val m = SettingsRepository::class.java.getDeclaredMethod("decode", Preferences::class.java).apply { isAccessible = true }
    return m.invoke(repo, preferencesOf(*pairs)) as AppSettings
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class GeneralAlertTypeTests {
    private lateinit var app: Application
    private val zone = PrayerCalculator.CAIRO
    private val day = LocalDate.of(2026, 3, 10)

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        runBlocking { SettingsRepository(app).reset() }
    }

    // ---- resolution ----
    @Test fun freshInstallEveryPrayerFollowsTheGeneralDefault() {
        val s = AppSettings()
        assertEquals(AlertSound.ADHAN, s.generalAlertSound)
        Prayer.alertables.forEach { assertEquals(AlertSound.ADHAN, s.alertSoundFor(it)) }
    }

    @Test fun generalTypeAppliesToEveryInheritingPrayer() {
        val s = AppSettings(generalAlertSound = AlertSound.ADHAN)
        Prayer.alertables.forEach { assertEquals(AlertSound.ADHAN, s.alertSoundFor(it)) }
        val silent = s.copy(generalAlertSound = AlertSound.SILENT)
        Prayer.alertables.forEach { assertEquals(AlertSound.SILENT, silent.alertSoundFor(it)) }
    }

    @Test fun customPrayerKeepsItsOwnTypeWhenTheGeneralChanges() {
        val custom = PrayerAlert(sound = AlertSound.SILENT, soundIsCustom = true)
        val base = AppSettings(generalAlertSound = AlertSound.ADHAN,
            alerts = Prayer.alertables.associateWith { PrayerAlert() } + (Prayer.FAJR to custom))
        assertEquals(AlertSound.SILENT, base.alertSoundFor(Prayer.FAJR))
        assertEquals(AlertSound.ADHAN, base.alertSoundFor(Prayer.DHUHR))
        val changed = base.copy(generalAlertSound = AlertSound.SILENT)
        assertEquals(AlertSound.SILENT, changed.alertSoundFor(Prayer.FAJR))          // same value, still custom
        assertTrue(changed.alertFor(Prayer.FAJR).soundIsCustom)
        assertFalse(changed.alertFor(Prayer.DHUHR).soundIsCustom)
    }

    // ---- planner uses the effective type ----
    private fun planEvents(s: AppSettings) = AlertPlanner.plan(s, zone, day, 1)
    private fun prayerEvent(s: AppSettings, p: Prayer) = planEvents(s).single { it.prayer == p && !it.isReminder && !it.isIqama }
    private fun reminderEvent(s: AppSettings, p: Prayer) = planEvents(s).single { it.prayer == p && it.isReminder }

    private fun withReminder(p: Prayer, alert: PrayerAlert, general: AlertSound) = AppSettings(generalAlertSound = general,
        alerts = Prayer.alertables.associateWith { PrayerAlert(reminderIsCustom = true, reminderMinutes = 10) } + (p to alert))

    @Test fun plannerCarriesTheGeneralTypeForInheritingPrayers() {
        val adhan = withReminder(Prayer.DHUHR, PrayerAlert(reminderIsCustom = true, reminderMinutes = 10), AlertSound.ADHAN)
        assertEquals(AlertSound.ADHAN, prayerEvent(adhan, Prayer.DHUHR).sound)
        assertEquals(AlertSound.NOTIFICATION, reminderEvent(adhan, Prayer.DHUHR).sound)   // reminders never play the adhan
        val silent = withReminder(Prayer.DHUHR, PrayerAlert(reminderIsCustom = true, reminderMinutes = 10), AlertSound.SILENT)
        assertEquals(AlertSound.SILENT, prayerEvent(silent, Prayer.DHUHR).sound)
        assertEquals(AlertSound.SILENT, reminderEvent(silent, Prayer.DHUHR).sound)        // a silent prayer keeps its reminder silent
    }

    @Test fun plannerUsesTheCustomTypeOverTheGeneralOne() {
        val s = withReminder(Prayer.DHUHR, PrayerAlert(reminderIsCustom = true, reminderMinutes = 10, sound = AlertSound.SILENT, soundIsCustom = true), AlertSound.ADHAN)
        assertEquals(AlertSound.SILENT, prayerEvent(s, Prayer.DHUHR).sound)
        assertEquals(AlertSound.ADHAN, prayerEvent(s, Prayer.ASR).sound)
    }

    // ---- persistence ----
    @Test fun generalTypeAndCustomFlagSurviveARoundTrip() {
        val repo = SettingsRepository(app)
        runBlocking {
            repo.update { it.copy(generalAlertSound = AlertSound.SILENT,
                alerts = it.alerts + (Prayer.FAJR to it.alertFor(Prayer.FAJR).copy(sound = AlertSound.ADHAN, soundIsCustom = true))) }
        }
        val again = runBlocking { SettingsRepository(app).current() }
        assertEquals(AlertSound.SILENT, again.generalAlertSound)
        assertTrue(again.alertFor(Prayer.FAJR).soundIsCustom)
        assertEquals(AlertSound.ADHAN, again.alertSoundFor(Prayer.FAJR))
        assertFalse(again.alertFor(Prayer.DHUHR).soundIsCustom)
        assertEquals(AlertSound.SILENT, again.alertSoundFor(Prayer.DHUHR))
    }

    @Test fun legacyDataWithoutTheCustomFlagKeepsItsEffectiveTypes() {
        // Rows written by the previous version: a stored type per prayer, no custom flag, no general type.
        val s = decodeLegacy(SettingsRepository(app),
            stringPreferencesKey("alert_DHUHR_sound") to "ADHAN",          // a deliberate old choice
            stringPreferencesKey("alert_ASR_sound") to "NOTIFICATION")     // just the old default
        assertEquals(AlertSound.ADHAN, s.generalAlertSound)                      // no stored general type: the new default
        assertTrue(s.alertFor(Prayer.DHUHR).soundIsCustom)                       // differed from the old default: kept as an override
        assertEquals(AlertSound.ADHAN, s.alertSoundFor(Prayer.DHUHR))
        assertFalse(s.alertFor(Prayer.ASR).soundIsCustom)                        // at the old default: now follows the general type
        assertEquals(AlertSound.ADHAN, s.alertSoundFor(Prayer.ASR))
        // and a prayer that had nothing stored also follows the general type
        assertFalse(s.alertFor(Prayer.ISHA).soundIsCustom)
    }

    @Test fun removedMasterSwitchMigratesOntoTheGeneralType() {
        // old switch OFF: everything arrived as plain notifications -> general notification-only
        val off = decodeLegacy(SettingsRepository(app), booleanPreferencesKey("adhan_enabled") to false)
        assertEquals(AlertSound.NOTIFICATION, off.generalAlertSound)
        // ...and explicitly set per-prayer types are kept
        val offCustom = decodeLegacy(SettingsRepository(app),
            booleanPreferencesKey("adhan_enabled") to false, stringPreferencesKey("alert_DHUHR_sound") to "ADHAN")
        assertEquals(AlertSound.NOTIFICATION, offCustom.generalAlertSound)
        assertEquals(AlertSound.ADHAN, offCustom.alertSoundFor(Prayer.DHUHR))
        // a stored general type always wins over the old switch
        val stored = decodeLegacy(SettingsRepository(app),
            booleanPreferencesKey("adhan_enabled") to false, stringPreferencesKey("adhan_general_sound") to "SILENT")
        assertEquals(AlertSound.SILENT, stored.generalAlertSound)
        // switch ON or absent: the default general type
        val on = decodeLegacy(SettingsRepository(app), booleanPreferencesKey("adhan_enabled") to true)
        assertEquals(AlertSound.ADHAN, on.generalAlertSound)
        val absent = decodeLegacy(SettingsRepository(app))
        assertEquals(AlertSound.ADHAN, absent.generalAlertSound)
    }

    @Test fun storedFalseFlagIsNotMisreadAsLegacy() {
        // A stored flag always wins over the legacy derivation, even with a non-default stored type.
        val repo = SettingsRepository(app)
        runBlocking {
            repo.update { it.copy(generalAlertSound = AlertSound.SILENT,
                alerts = it.alerts + (Prayer.DHUHR to it.alertFor(Prayer.DHUHR).copy(sound = AlertSound.ADHAN, soundIsCustom = false))) }
        }
        val again = runBlocking { SettingsRepository(app).current() }
        assertFalse(again.alertFor(Prayer.DHUHR).soundIsCustom)
        assertEquals(AlertSound.SILENT, again.alertSoundFor(Prayer.DHUHR))       // inherits despite the stored ADHAN value
    }
}
