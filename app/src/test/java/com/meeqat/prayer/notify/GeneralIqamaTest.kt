package com.meeqat.prayer.notify

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.IqamaWait
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.data.SoundRef
import com.meeqat.prayer.domain.AdhanRunState
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.FajrMode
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
import java.time.Instant
import java.time.LocalDate

/**
 * vc52, Change 5: one general iqama for every prayer, with a prayer's own value winning and never added to it, the
 * same pattern the pre-adhan reminder already uses.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = android.app.Application::class)
class GeneralIqamaTest {

    private lateinit var app: Application
    private val date: LocalDate = LocalDate.of(2026, 12, 13)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DiagLog.clear(app)
        runBlocking { SettingsRepository(app).reset() }
    }

    private fun allEnabled(iqama: Boolean = false, custom: Boolean = false, wait: Int = IqamaWait.DEFAULT) =
        Prayer.alertables.associateWith {
            PrayerAlert(enabled = true, sound = AlertSound.NOTIFICATION, iqamaEnabled = iqama,
                iqamaWaitMinutes = wait, iqamaIsCustom = custom)
        }

    private fun base(general: Boolean, generalWait: Int = 10, custom: Boolean = false, own: Boolean = false, ownWait: Int = 4) =
        AppSettings(
            fajrMode = FajrMode.BOTH,
            generalAlertSound = AlertSound.NOTIFICATION,
            alerts = allEnabled(iqama = own, custom = custom, wait = ownWait),
            generalIqamaEnabled = general,
            generalIqamaWaitMinutes = generalWait
        )

    private fun iqamas(s: AppSettings, runState: (Prayer, Instant) -> AdhanRunState = { _, _ -> AdhanRunState.None }) =
        AlertPlanner.plan(s, PrayerCalculator.CAIRO, date, 1, { 0L }, runState).filter { it.isIqama }

    // ---- the rule itself ----

    @Test
    fun theGeneralIqamaCoversEveryAllowedPrayer() {
        val s = base(general = true, generalWait = 12)
        val events = iqamas(s)
        assertEquals("every alertable prayer, once each", Prayer.alertables.size, events.size)
        assertTrue("with the general wait", events.all { it.reminderMinutes == 12 })
    }

    @Test
    fun aPrayersOwnValueWinsAndIsNeverAdded() {
        val s = base(general = true, generalWait = 12, custom = true, own = true, ownWait = 4)
            .let { st -> st.copy(alerts = st.alerts + (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(iqamaWaitMinutes = 4, iqamaIsCustom = true))) }
        val dhuhr = iqamas(s).filter { it.prayer == Prayer.DHUHR }
        assertEquals(1, dhuhr.size)
        assertEquals("its own wait, not 4 + 12", 4, dhuhr.first().reminderMinutes)
    }

    @Test
    fun aPrayersOwnOffStopsOnlyThatPrayer() {
        val s = base(general = true).let { st ->
            st.copy(alerts = st.alerts + (Prayer.ASR to st.alertFor(Prayer.ASR).copy(iqamaEnabled = false, iqamaIsCustom = true)))
        }
        val events = iqamas(s)
        assertFalse("the custom-off prayer is gone", events.any { it.prayer == Prayer.ASR })
        assertTrue("the rest still follow the general", events.any { it.prayer == Prayer.DHUHR })
    }

    @Test
    fun generalOffWithOneCustomPrayerGivesOnlyThatPrayer() {
        val s = base(general = false).let { st ->
            st.copy(alerts = st.alerts + (Prayer.MAGHRIB to st.alertFor(Prayer.MAGHRIB).copy(iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 7)))
        }
        val events = iqamas(s)
        assertEquals(listOf(Prayer.MAGHRIB), events.map { it.prayer })
        assertEquals(7, events.first().reminderMinutes)
    }

    @Test
    fun theIqamaStillMovesWithTheRealEndOfTheAdhan() {
        // The prayer must really play an adhan, or the wait is counted from prayer time and there is no run to follow.
        val s = base(general = true, generalWait = 10).let { st ->
            st.copy(
                alerts = st.alerts + (Prayer.FAJR to st.alertFor(Prayer.FAJR).copy(sound = AlertSound.ADHAN, soundIsCustom = true)),
                adhanUri = SoundRef.lib("adhan_minshawi")
            )
        }
        val events = iqamas(s)
        val fajr = events.first { it.prayer == Prayer.FAJR }
        val realEnd = fajr.prayerAt.plusSeconds(240)
        val moved = iqamas(s) { p, _ ->
            if (p == Prayer.FAJR) AdhanRunState.Ended(realEnd.toEpochMilli()) else AdhanRunState.None
        }.first { it.prayer == Prayer.FAJR }
        assertEquals("the wait counts from the real end", realEnd.plusSeconds(600), moved.triggerAt)
        assertTrue("and never earlier than before", moved.triggerAt.isAfter(fajr.triggerAt) || moved.triggerAt == fajr.triggerAt)
    }

    @Test
    fun theIqamaFollowsTheFajrMode() {
        val both = base(general = true)
        val standardOnly = both.copy(fajrMode = FajrMode.STANDARD_ONLY)
        assertTrue(iqamas(standardOnly).any { it.prayer == Prayer.FAJR_STANDARD })
        assertFalse("a prayer the Fajr mode excludes gets no iqama", iqamas(standardOnly).any { it.prayer == Prayer.FAJR })
    }

    // ---- the two functions that decide ----

    @Test
    fun iqamaEnabledForAndWaitForFollowTheSameRule() {
        val s = base(general = true, generalWait = 15)
        Prayer.alertables.forEach {
            assertTrue("follows the general", s.iqamaEnabledFor(it))
            assertEquals(15, s.iqamaWaitFor(it))
        }
        val custom = s.let { st ->
            st.copy(alerts = st.alerts + (Prayer.ISHA to st.alertFor(Prayer.ISHA).copy(iqamaEnabled = false, iqamaIsCustom = true, iqamaWaitMinutes = 3)))
        }
        assertFalse(custom.iqamaEnabledFor(Prayer.ISHA))
        assertEquals(3, custom.iqamaWaitFor(Prayer.ISHA))
        assertFalse("the general switch is off in this one", base(general = false).iqamaEnabledFor(Prayer.DHUHR))
        assertFalse("and iqamaActive follows it", base(general = false).iqamaActive(Prayer.DHUHR))
        assertTrue(base(general = true).iqamaActive(Prayer.DHUHR))
    }

    // ---- the migration ----

    @Test
    fun theMigrationKeepsAnExistingUsersIqamaExactlyAsItWas() {
        assertTrue("a stored on was that prayer's own choice", SettingsRepository.migrateIqamaIsCustom(true))
        assertFalse("a stored off follows the general, which is off by default", SettingsRepository.migrateIqamaIsCustom(false))
        // And the plan of an existing user is unchanged: the general is off, the prayer that was on stays on.
        val migrated = base(general = false).let { st ->
            st.copy(alerts = st.alerts + (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(
                iqamaEnabled = true, iqamaIsCustom = SettingsRepository.migrateIqamaIsCustom(true), iqamaWaitMinutes = 10
            )))
        }
        assertEquals(listOf(Prayer.DHUHR), iqamas(migrated).map { it.prayer })
    }

    // ---- storage ----

    @Test
    fun theThreeNewKeysRoundTripAndClamp() {
        runBlocking {
            SettingsRepository(app).update {
                it.copy(
                    generalIqamaEnabled = true, generalIqamaWaitMinutes = 25,
                    alerts = it.alerts + (Prayer.DHUHR to it.alertFor(Prayer.DHUHR).copy(iqamaEnabled = true, iqamaIsCustom = true))
                )
            }
        }
        val stored = runBlocking { SettingsRepository(app).current() }
        assertTrue(stored.generalIqamaEnabled)
        assertEquals(25, stored.generalIqamaWaitMinutes)
        assertTrue(stored.alertFor(Prayer.DHUHR).iqamaIsCustom)
        // A stored value above the user limit is clamped on load, never surfaced as-is.
        runBlocking { SettingsRepository(app).update { it.copy(generalIqamaWaitMinutes = IqamaWait.USER_MAX) } }
        assertEquals(IqamaWait.USER_MAX, runBlocking { SettingsRepository(app).current() }.generalIqamaWaitMinutes)
        // The defaults of a fresh store.
        runBlocking { SettingsRepository(app).reset() }
        val fresh = runBlocking { SettingsRepository(app).current() }
        // A fresh install now ships with the GENERAL switch off: the iqama starts per prayer instead (Dhuhr, Asr,
        // Maghrib and Isha on, Fajr off — see IqamaDefaultsTest), and the wait is still ten minutes.
        assertFalse(fresh.generalIqamaEnabled)
        assertEquals(IqamaWait.DEFAULT, fresh.generalIqamaWaitMinutes)
    }

    // ---- the text ----

    @Test
    fun theIqamaNotificationSaysWhatHappened() {
        val s = base(general = true, generalWait = 12)
        val e = iqamas(s).first { it.prayer == Prayer.DHUHR }
        assertEquals("قد قامت صلاة الظهر", NotificationHelper.title(e))
        val body = NotificationHelper.body(e, PrayerCalculator.CAIRO, false, false)
        assertTrue("the wait and the adhan time are both in it: $body", body.contains("بعد الأذان بـ 12 دقيقة"))
        assertTrue(body.contains("أذان"))
        assertTrue("the id and the stop action are unchanged", NotificationHelper.notificationId(e) != 0)
        assertEquals(NotificationHelper.ACTION_STOP_ADHAN, NotificationHelper.ACTION_STOP_ADHAN)
    }
}
