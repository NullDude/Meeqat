package com.meeqat.prayer.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.domain.FajrMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The owner's two new defaults: every prayer arrives as «أذان كامل», and the Fajr adhan covers «الفجر والفجر الصادق».
 *
 * The move to them happens once, on the first read after the update. After that, a type or a scope he picks is
 * stored and read back untouched, which is what the second test holds.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class SettingsDefaultsTest {

    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test
    fun aFreshInstallStartsWithFullAdhanAndBothFajrTimes() = runBlocking {
        SettingsRepository(app).reset()
        val s = SettingsRepository(app).current()
        assertEquals(AlertSound.ADHAN, s.generalAlertSound)
        assertEquals(FajrMode.BOTH, s.fajrMode)
    }

    @Test
    fun aChosenValueIsNeverMovedAgain() = runBlocking {
        SettingsRepository(app).reset()
        val repo = SettingsRepository(app)
        repo.update { it.copy(generalAlertSound = AlertSound.NOTIFICATION, fajrMode = FajrMode.STANDARD_ONLY) }
        val again = SettingsRepository(app).current()
        assertEquals(AlertSound.NOTIFICATION, again.generalAlertSound)
        assertEquals(FajrMode.STANDARD_ONLY, again.fajrMode)
    }
}
