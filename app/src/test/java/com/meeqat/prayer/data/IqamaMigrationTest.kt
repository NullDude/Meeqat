package com.meeqat.prayer.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.domain.Prayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The one-time move to this build's iqama shape over an install that already has settings. He asked for it so he does not
 * have to uninstall again: the flags change, nothing else he customised does, and it can never run twice.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class IqamaMigrationTest {

    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private val onInNewShape = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)

    @Before
    fun fresh() = runBlocking { SettingsRepository(app).reset() }

    /** The shape an install carried before this build: general on, nothing custom, plus his own customisations. */
    private fun oldInstall() = runBlocking {
        val repo = SettingsRepository(app)
        repo.update {
            it.copy(
                generalIqamaEnabled = true,
                generalIqamaWaitMinutes = 25,
                theme = ThemeMode.DARK,
                use24Hour = true,
                generalReminderMinutes = 30,
                manualLocation = SavedLocation("أسوان", "", 24.09, 32.90, LocationSource.CUSTOM),
                locationMode = LocationMode.MANUAL,
                alerts = Prayer.alertables.associateWith { _ -> PrayerAlert(iqamaEnabled = false, iqamaIsCustom = false) }
            )
        }
    }

    @Test
    fun anOldInstallEndsUpInTheNewShapeAfterOneLaunch() {
        oldInstall()
        runBlocking { SettingsRepository(app).applyIqamaShapeV19() }
        val s = runBlocking { SettingsRepository(app).current() }
        assertFalse("the general switch must be off", s.generalIqamaEnabled)
        for (p in onInNewShape) {
            assertTrue("${p.arabicName}: its own iqama must be on", s.iqamaEnabledFor(p))
            assertEquals("${p.arabicName}: ten minutes", 10, s.alertFor(p).iqamaWaitMinutes)
        }
        assertFalse("the plain «الفجر» stays off", s.iqamaEnabledFor(Prayer.FAJR_STANDARD))
    }

    @Test
    fun everythingElseHeCustomisedSurvives() {
        oldInstall()
        runBlocking { SettingsRepository(app).applyIqamaShapeV19() }
        val s = runBlocking { SettingsRepository(app).current() }
        assertEquals("the theme is his", ThemeMode.DARK, s.theme)
        assertTrue("the 24-hour toggle is his", s.use24Hour)
        assertEquals("his reminder minutes are his", 30, s.generalReminderMinutes)
        assertEquals("his city is his", "أسوان", s.manualLocation?.name)
        assertEquals("the location mode is his", LocationMode.MANUAL, s.locationMode)
    }

    @Test
    fun aSecondLaunchNeverOverwritesWhatHeChangedAfterwards() {
        oldInstall()
        runBlocking { SettingsRepository(app).applyIqamaShapeV19() }
        // He turns Dhuhr's iqama off, and the general switch on, after the move.
        runBlocking {
            SettingsRepository(app).update { st ->
                st.copy(
                    generalIqamaEnabled = true,
                    alerts = st.alerts + (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(iqamaEnabled = false))
                )
            }
        }
        // The next launch runs the migration again; it must do nothing at all.
        runBlocking { SettingsRepository(app).applyIqamaShapeV19() }
        val s = runBlocking { SettingsRepository(app).current() }
        assertTrue("his general switch stays on", s.generalIqamaEnabled)
        assertFalse("his Dhuhr stays off", s.alertFor(Prayer.DHUHR).iqamaEnabled)
    }

    @Test
    fun aFreshInstallIsUnaffected() {
        // Nothing stored: the migration only marks itself, the defaults already are the new shape.
        runBlocking { SettingsRepository(app).applyIqamaShapeV19() }
        val s = runBlocking { SettingsRepository(app).current() }
        assertFalse("the general switch is off", s.generalIqamaEnabled)
        for (p in onInNewShape) assertTrue("${p.arabicName}: on by default", s.iqamaEnabledFor(p))
        assertFalse("the plain «الفجر» off by default", s.iqamaEnabledFor(Prayer.FAJR_STANDARD))
        assertEquals("ten minutes", 10, s.alertFor(Prayer.DHUHR).iqamaWaitMinutes)
    }
}
