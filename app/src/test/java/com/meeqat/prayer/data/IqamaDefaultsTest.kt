package com.meeqat.prayer.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.domain.Prayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The iqama shape a fresh install starts with, after his change: the general switch is OFF, and each prayer carries its
 * own switch already on — Dhuhr, Asr, Maghrib, Isha — while Fajr stays off until he turns it on himself. The wait is ten
 * minutes everywhere. An install that already has stored values keeps them.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class IqamaDefaultsTest {

    // His confirmed shape: الفجر الصادق on with the four daytime prayers; only the plain «الفجر» off.
    private val onByDefault = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)
    private val offByDefault = listOf(Prayer.FAJR_STANDARD)

    @Test
    fun theGeneralSwitchStartsOffAndTheWaitStaysTen() {
        val s = AppSettings()
        assertFalse("the general iqama switch must start off", s.generalIqamaEnabled)
        assertEquals("the general wait is still ten minutes", 10, s.generalIqamaWaitMinutes)
    }

    @Test
    fun everyPrayerExceptThePlainFajrStartsWithItsOwnIqamaOn() {
        val s = AppSettings()
        for (p in onByDefault) {
            assertTrue("${p.arabicName}: its own iqama must start on", s.iqamaEnabledFor(p))
            assertTrue("${p.arabicName}: it must count as his own choice, or the general switch would silence it",
                s.alertFor(p).iqamaIsCustom)
            assertEquals("${p.arabicName}: the wait is still ten minutes", 10, s.alertFor(p).iqamaWaitMinutes)
        }
        for (p in offByDefault) {
            assertFalse("${p.arabicName}: the plain Fajr's own iqama must start off", s.iqamaEnabledFor(p))
            assertTrue("${p.arabicName}: and it must be a real choice, so turning it on is one tap",
                s.alertFor(p).iqamaIsCustom)
        }
    }

    @Test
    fun aFreshInstallReadFromTheStoreHasTheSameShape() {
        // The store is what the app actually reads at start-up, so the defaults have to survive the round trip.
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val repo = SettingsRepository(app)
        runBlocking { repo.reset() }
        val s = runBlocking { repo.current() }
        assertFalse("the general switch is off after a reset", s.generalIqamaEnabled)
        for (p in onByDefault) assertTrue("${p.arabicName}: on after a reset", s.iqamaEnabledFor(p))
        for (p in offByDefault) assertFalse("${p.arabicName}: off after a reset", s.iqamaEnabledFor(p))
    }

    @Test
    fun aStoredChoiceIsNeverOverwrittenByTheNewDefaults() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val repo = SettingsRepository(app)
        runBlocking { repo.reset() }
        // He turned Dhuhr's iqama off before this build: that stored value must still win.
        runBlocking { repo.update { it.copy(alerts = it.alerts + (Prayer.DHUHR to it.alertFor(Prayer.DHUHR).copy(iqamaEnabled = false, iqamaIsCustom = true))) } }
        val s = runBlocking { repo.current() }
        assertFalse("a stored off stays off", s.iqamaEnabledFor(Prayer.DHUHR))
    }
}
