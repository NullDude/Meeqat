package com.meeqat.prayer.notify

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.data.ReminderLibrary
import com.meeqat.prayer.data.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The reminder sound chosen for ONE prayer must survive the app being closed. It used to be kept only in memory: the
 * general reminder sound had a key of its own, a prayer's own sound had none, so every prayer fell back to the general
 * one (or to its default phrase) the next time the app started.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class ReminderSoundPerPrayerTest {

    private lateinit var app: Application

    private val general = "pre_03"
    private val fajrOwn = "pre_09"

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        runBlocking { SettingsRepository(app).reset() }
    }

    private fun setOwn(p: Prayer, id: String?) = runBlocking {
        SettingsRepository(app).update { s ->
            s.copy(alerts = s.alerts + (p to s.alertFor(p).copy(reminderSoundId = id)))
        }
    }

    private fun setGeneral(id: String) = runBlocking {
        SettingsRepository(app).update { it.copy(generalReminderSoundId = id) }
    }

    private fun reloaded() = runBlocking { SettingsRepository(app).current() }

    @Test
    fun fajrKeepsItsOwnSoundAndEveryOtherPrayerFollowsTheGeneralOne() {
        setGeneral(general)
        setOwn(Prayer.FAJR, fajrOwn)

        val again = reloaded()
        assertEquals("Fajr's own sound is saved", fajrOwn, again.alertFor(Prayer.FAJR).reminderSoundId)
        assertEquals("and it is the one that plays", fajrOwn, again.reminderSoundFor(Prayer.FAJR))
        assertEquals("every other prayer follows the general one", general, again.reminderSoundFor(Prayer.DHUHR))
        assertEquals(general, again.reminderSoundFor(Prayer.ISHA))
    }

    @Test
    fun aPrayerThatWasNeverGivenASoundLoadsAsNullAndFollowsTheGeneralOne() {
        setGeneral(general)
        val again = reloaded()
        assertNull("no key written means no sound of its own", again.alertFor(Prayer.FAJR).reminderSoundId)
        assertEquals("so the general one plays", general, again.reminderSoundFor(Prayer.FAJR))
    }

    @Test
    fun clearingAPrayersSoundRemovesTheKeyAndFallsBackAgain() {
        setGeneral(general)
        setOwn(Prayer.FAJR, fajrOwn)
        assertEquals(fajrOwn, reloaded().reminderSoundFor(Prayer.FAJR))

        setOwn(Prayer.FAJR, null)
        val again = reloaded()
        assertNull("cleared means no sound of its own", again.alertFor(Prayer.FAJR).reminderSoundId)
        assertEquals("and the general one takes over", general, again.reminderSoundFor(Prayer.FAJR))
    }

    @Test
    fun withNoGeneralSoundEitherEachPrayerKeepsItsOwnDefaultPhrase() {
        val again = reloaded()
        assertNull(again.generalReminderSoundId)
        assertEquals(ReminderLibrary.defaultFor(Prayer.FAJR), again.reminderSoundFor(Prayer.FAJR))
        assertEquals(ReminderLibrary.defaultFor(Prayer.ISHA), again.reminderSoundFor(Prayer.ISHA))
    }
}
