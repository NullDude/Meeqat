package com.meeqat.prayer.notify

import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.IqamaWait
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.data.IqamaLibrary
import com.meeqat.prayer.data.SoundRef
import com.meeqat.prayer.data.SoundStore
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.FajrMode
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class IqamaTests {
    private lateinit var app: Application
    private val date = LocalDate.of(2026, 3, 10)

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { SettingsRepository(app).reset() }
        AdhanPlayState.set(false)
    }

    private fun ok(s: String) = (IqamaWait.parse(s) as IqamaWait.Parsed.Ok).minutes
    private fun bad(s: String) = assertTrue("'$s' must be rejected", IqamaWait.parse(s) is IqamaWait.Parsed.Bad)

    // ---- free numeric wait ----
    @Test fun defaultIsTenAndAnyPositiveWholeNumberIsAccepted() {
        assertEquals(10, IqamaWait.DEFAULT)
        assertEquals(10, PrayerAlert().iqamaWaitMinutes)
        Prayer.alertables.forEach { assertEquals(10, AppSettings().alertFor(it).iqamaWaitMinutes) }
        for (v in listOf(1, 4, 9, 13, 27, 7, 30)) assertEquals(v, ok(v.toString()))
        assertEquals(13, ok(" 13 ")); assertEquals(27, ok("٢٧")); assertEquals(4, ok("۴")); assertEquals(9, ok("009"))
    }

    @Test fun invalidValuesAreRejectedWithAMessage() {
        for (v in listOf("", "   ", "-5", "0", "00", "abc", "5.5", "5,5", "1e3", "+5", "٥ دقائق", "٠"))
            bad(v)
        assertTrue((IqamaWait.parse("-5") as IqamaWait.Parsed.Bad).message.contains("سالبة"))
        assertTrue((IqamaWait.parse("") as IqamaWait.Parsed.Bad).message.isNotBlank())
    }

    // ---- the 30-minute congregational cap (user spec) ----
    @Test fun waitsOverThirtyMinutesAreRejectedWithTheCongregationMessage() {
        for (v in listOf(31, 45, 90, 120, 1440, 1441, 99999)) {
            val r = IqamaWait.parse(v.toString())
            assertTrue("$v must be rejected", r is IqamaWait.Parsed.Bad)
            r as IqamaWait.Parsed.Bad
            assertEquals("ستفوتك صلاة الجماعة", r.message)
            assertTrue("over-30 rejection is a transient snackbar, not a field error", r.transient)
        }
        // Arabic digits get the same treatment
        val r = IqamaWait.parse("٣١")
        assertTrue(r is IqamaWait.Parsed.Bad && (r as IqamaWait.Parsed.Bad).message == "ستفوتك صلاة الجماعة")
    }

    @Test fun userWaitsPersistIndependentlyPerPrayerAcrossRestart() {
        val waits = mapOf(Prayer.FAJR to 10, Prayer.DHUHR to 4, Prayer.ASR to 9, Prayer.MAGHRIB to 13, Prayer.ISHA to 27)
        runBlocking {
            val repo = SettingsRepository(app)
            waits.forEach { (p, w) -> repo.update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = w))) } }
        }
        val back = runBlocking { SettingsRepository(app).current() }
        waits.forEach { (p, w) -> assertEquals(p.name, w, back.alertFor(p).iqamaWaitMinutes) }
        assertEquals(10, back.alertFor(Prayer.FAJR_STANDARD).iqamaWaitMinutes)   // untouched prayer keeps the default
        assertFalse(back.alertFor(Prayer.FAJR_STANDARD).iqamaEnabled)
    }

    // ---- independence and persistence of the rest ----
    @Test fun iqamaSoundIsIndependentOfAdhanSoundAndPerPrayer() {
        runBlocking {
            val repo = SettingsRepository(app)
            repo.update { st -> st.copy(alerts = st.alerts +
                (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib("adhan_minshawi"), iqamaEnabled = true, iqamaIsCustom = true, iqamaSound = SoundRef.lib("iqama_beep"))) +
                (Prayer.ASR to st.alertFor(Prayer.ASR).copy(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib("adhan_refaat"), iqamaEnabled = true, iqamaIsCustom = true, iqamaSound = SoundRef.lib("iqama_whistle")))) }
            // changing the iqama sound of Dhuhr does not touch its adhan, nor Asr
            repo.update { st -> st.copy(alerts = st.alerts + (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(iqamaSound = SoundRef.lib("iqama_bird")))) }
            // changing the adhan of Dhuhr does not touch its iqama
            repo.update { st -> st.copy(alerts = st.alerts + (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(audioUri = SoundRef.lib("adhan_husary")))) }
        }
        val b = runBlocking { SettingsRepository(app).current() }
        assertEquals(SoundRef.lib("adhan_husary"), b.alertFor(Prayer.DHUHR).audioUri)
        assertEquals(SoundRef.lib("iqama_bird"), b.alertFor(Prayer.DHUHR).iqamaSound)
        assertEquals(SoundRef.lib("adhan_refaat"), b.alertFor(Prayer.ASR).audioUri)
        assertEquals(SoundRef.lib("iqama_whistle"), b.alertFor(Prayer.ASR).iqamaSound)
        assertEquals(SoundRef.lib("iqama_bird"), b.alertFor(Prayer.MAGHRIB).iqamaSound)  // default temp sound
    }

    @Test fun fajrModeChangesNeverTouchIqamaOrAdhanSettings() {
        runBlocking {
            val repo = SettingsRepository(app)
            repo.update { it.copy(fajrMode = FajrMode.BOTH, alerts = it.alerts +
                (Prayer.FAJR to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib("adhan_refaat"), iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 6)) +
                (Prayer.FAJR_STANDARD to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib("adhan_mulla"), iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 12))) }
            for (m in FajrMode.entries) repo.update { it.copy(fajrMode = m) }
        }
        val b = runBlocking { SettingsRepository(app).current() }
        assertEquals(6, b.alertFor(Prayer.FAJR).iqamaWaitMinutes); assertEquals(12, b.alertFor(Prayer.FAJR_STANDARD).iqamaWaitMinutes)
        assertEquals(SoundRef.lib("adhan_refaat"), b.alertFor(Prayer.FAJR).audioUri)
        assertEquals(SoundRef.lib("adhan_mulla"), b.alertFor(Prayer.FAJR_STANDARD).audioUri)
    }

    // ---- planning ----
    private fun settings(vararg x: Pair<Prayer, PrayerAlert>) = AppSettings(fajrMode = FajrMode.BOTH,
        alerts = Prayer.alertables.associateWith { PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true) } + x,
        generalIqamaEnabled = false)

    @Test fun iqamaIsScheduledExactlyWaitMinutesAfterThePrayerOnlyWhenEnabled() {
        val st = settings(Prayer.DHUHR to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 4),
            Prayer.ISHA to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 27))
        val plan = AlertPlanner.plan(st, PrayerCalculator.CAIRO, date, 1)
        val iq = plan.filter { it.isIqama }
        assertEquals(setOf(Prayer.DHUHR, Prayer.ISHA), iq.map { it.prayer }.toSet())
        for (e in iq) {
            val prayer = plan.single { it.prayer == e.prayer && !it.isIqama && !it.isReminder }
            assertEquals(e.reminderMinutes * 60L, e.triggerAt.epochSecond - prayer.triggerAt.epochSecond)
        }
        assertEquals(4, iq.single { it.prayer == Prayer.DHUHR }.reminderMinutes)
        assertEquals(27, iq.single { it.prayer == Prayer.ISHA }.reminderMinutes)
        assertTrue(plan.filter { it.prayer == Prayer.ASR }.none { it.isIqama })
    }

    @Test fun iqamaDeliveryPlaysIqamaSoundNotAdhanAndAdhanIsNotReplayed() {
        val st = settings(Prayer.DHUHR to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib("adhan_minshawi"),
            iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 9, iqamaSound = SoundRef.lib("iqama_beep"))).copy(iqamaGeneralEnabled = false)  // per-prayer playback applies with the general mode off
        val plan = AlertPlanner.plan(st, PrayerCalculator.CAIRO, date, 1, dur)
        val adhan = plan.single { it.prayer == Prayer.DHUHR && !it.isIqama && !it.isReminder }
        val iqama = plan.single { it.prayer == Prayer.DHUHR && it.isIqama }
        assertEquals(SoundRef.lib("adhan_minshawi"), AlertReceiver.soundRefFor(st, adhan))
        assertEquals(SoundRef.lib("iqama_beep"), AlertReceiver.soundRefFor(st, iqama))
        assertTrue(adhan.key != iqama.key)
        // at the iqama time only the iqama is due (the adhan, 9 minutes older, is within the lateness window but already delivered)
        val first = AlertReceiver.deliverDue(app, st, adhan.triggerAt.plusSeconds(1))
        assertTrue(first.any { it.prayer == Prayer.DHUHR && !it.isIqama })
        assertNotNull(shadowOf(app).nextStartedService)
        val second = AlertReceiver.deliverDue(app, st, iqama.triggerAt.plusSeconds(1))
        assertEquals(listOf(true), second.filter { it.prayer == Prayer.DHUHR }.map { it.isIqama })
        val svc = shadowOf(app).nextStartedService
        assertTrue(svc.getBooleanExtra(AlertReceiver.EXTRA_IQAMA, false))
        assertTrue(AlarmScheduler.eventFromExtras(svc)!!.isIqama)
        // never twice
        assertTrue(AlertReceiver.deliverDue(app, st, iqama.triggerAt.plusSeconds(5)).isEmpty())
    }

    @Test fun iqamaNotificationTextAndId() {
        val st = settings(Prayer.DHUHR to PrayerAlert(iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 13, sound = AlertSound.ADHAN, soundIsCustom = true))
        val e = AlertPlanner.plan(st, PrayerCalculator.CAIRO, date, 1).single { it.isIqama }
        assertEquals("قد قامت صلاة الظهر", NotificationHelper.title(e))
        assertTrue(NotificationHelper.notificationId(e) != NotificationHelper.notificationId(e.copy(isIqama = false)))
        NotificationHelper.post(app, e, PrayerCalculator.CAIRO, false, false)
        val n = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertTrue(n.extras.getString("android.text")!!.contains("13"))
    }

    // ---- 1.3.1 rules ----
    private val dur = { ref: String? -> SoundStore.durationMs(app, ref) }
    private fun iq(st: AppSettings, p: Prayer) = AlertPlanner.plan(st, PrayerCalculator.CAIRO, date, 1, dur).filter { it.prayer == p && it.isIqama }
    private fun adh(st: AppSettings, p: Prayer) = AlertPlanner.plan(st, PrayerCalculator.CAIRO, date, 1, dur).filter { it.prayer == p && !it.isIqama && !it.isReminder }
    private fun one(sound: AlertSound, enabled: Boolean, iqama: Boolean, general: AlertSound = AlertSound.NOTIFICATION, custom: Boolean = true) =
        AppSettings(fajrMode = FajrMode.BOTH, generalAlertSound = general,
        alerts = Prayer.alertables.associateWith { PrayerAlert(enabled = true, sound = AlertSound.NOTIFICATION) } +
            (Prayer.DHUHR to PrayerAlert(enabled = enabled, sound = sound, soundIsCustom = custom, audioUri = SoundRef.lib("adhan_minshawi"), iqamaEnabled = iqama, iqamaIsCustom = true, iqamaWaitMinutes = 4, iqamaSound = SoundRef.lib("iqama_beep"))),
        adhanUri = SoundRef.lib("adhan_mulla"))

    @Test fun case1_generalTypeNotificationOnlyIqamaOn_iqamaPlaysItsOwnAudioFromPrayerTime() {
        // The single control now: a prayer inheriting the notification-only general type plays no adhan (the old switch-off case).
        val st = one(AlertSound.ADHAN, true, true, custom = false)
        val e = iq(st, Prayer.DHUHR).single(); val a = adh(st, Prayer.DHUHR).single()
        assertEquals(AlertSound.NOTIFICATION, a.sound)
        assertEquals(4 * 60L, e.triggerAt.epochSecond - a.triggerAt.epochSecond)   // no adhan audio, so counted from prayer time
        assertEquals(AlertSound.ADHAN, e.sound)
        assertTrue(AlertReceiver.adhanReady(app, st, e))
    }
    @Test fun case2_notificationOnlyIqamaOn_iqamaPlaysAudioFromPrayerTime() {
        val st = one(AlertSound.NOTIFICATION, true, true)
        val e = iq(st, Prayer.DHUHR).single(); val a = adh(st, Prayer.DHUHR).single()
        assertEquals(4 * 60L, e.triggerAt.epochSecond - a.triggerAt.epochSecond)
        assertEquals(AlertSound.ADHAN, e.sound); assertTrue(AlertReceiver.adhanReady(app, st, e))
    }
    @Test fun case3_silentIqamaOn_iqamaStillPlaysItsSound_adhanStaysSilent() {
        val st = one(AlertSound.SILENT, true, true)
        val e = iq(st, Prayer.DHUHR).single(); val a = adh(st, Prayer.DHUHR).single()
        assertEquals(AlertSound.SILENT, a.sound)
        assertEquals(AlertSound.ADHAN, e.sound); assertTrue(AlertReceiver.adhanReady(app, st, e))
        assertEquals(4 * 60L, e.triggerAt.epochSecond - a.triggerAt.epochSecond)
    }
    @Test fun case4_fullAdhanIqamaOff_noIqamaEvent() {
        val st = one(AlertSound.ADHAN, true, false)
        assertTrue(iq(st, Prayer.DHUHR).isEmpty()); assertEquals(1, adh(st, Prayer.DHUHR).size)
    }
    @Test fun case5_prayerAlertOffIqamaOn_iqamaStillScheduledAndAdhanIsNot() {
        val st = one(AlertSound.ADHAN, false, true)
        assertTrue(adh(st, Prayer.DHUHR).isEmpty())
        val e = iq(st, Prayer.DHUHR).single()
        val prayerAt = e.prayerAt
        assertEquals(4 * 60L, e.triggerAt.epochSecond - prayerAt.epochSecond)   // no adhan plays: counted from prayer time
        assertTrue(AlertReceiver.adhanReady(app, st, e))
    }
    @Test fun fullAdhan_waitStartsAfterTheRecordingEnds_neverCuttingTheAdhan() {
        for (id in listOf("adhan_mulla", "adhan_naqshabandi", "adhan_refaat", "adhan_minshawi", "adhan_tablawi", "adhan_husary", "adhan_zahrani")) {
            for (w in listOf(1, 2, 4, 9)) {
                val st = AppSettings(fajrMode = FajrMode.BOTH, alerts = Prayer.alertables.associateWith { PrayerAlert(sound = AlertSound.NOTIFICATION) } +
                    (Prayer.DHUHR to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib(id), iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = w)))
                val e = iq(st, Prayer.DHUHR).single(); val a = adh(st, Prayer.DHUHR).single()
                val d = SoundStore.durationMs(app, SoundRef.lib(id))
                assertTrue(id, d > 100_000)
                assertEquals(id + " w=" + w, d + w * 60_000L, e.triggerAt.toEpochMilli() - a.triggerAt.toEpochMilli())
                assertTrue(e.triggerAt.toEpochMilli() >= a.triggerAt.toEpochMilli() + d + 60_000L)
            }
        }
    }
    @Test fun fajrModeExcludedTime_hasNoIqama_butSettingsAreKept() {
        val base = AppSettings(fajrMode = FajrMode.SADIQ_ONLY, alerts = Prayer.alertables.associateWith { PrayerAlert(sound = AlertSound.NOTIFICATION) } +
            (Prayer.FAJR_STANDARD to PrayerAlert(iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 7)))
        assertTrue(iq(base, Prayer.FAJR_STANDARD).isEmpty())
        assertEquals(7, base.alertFor(Prayer.FAJR_STANDARD).iqamaWaitMinutes)
        assertEquals(1, iq(base.copy(fajrMode = FajrMode.BOTH), Prayer.FAJR_STANDARD).size)
    }
    @Test fun fivePrayersKeepIndependentAdhanIqamaSoundAndWait_endToEnd() {
        data class Row(val p: Prayer, val adhan: String, val iqama: String, val wait: Int)
        val rows = listOf(Row(Prayer.FAJR, "adhan_tablawi", "iqama_bird", 10), Row(Prayer.DHUHR, "adhan_minshawi", "iqama_whistle", 4),
            Row(Prayer.ASR, "adhan_naqshabandi", "iqama_beep", 9), Row(Prayer.MAGHRIB, "adhan_husary", "iqama_whistle", 13), Row(Prayer.ISHA, "adhan_mulla", "iqama_beep", 27))
        runBlocking {
            val repo = SettingsRepository(app)
            repo.update { st -> st.copy(fajrMode = FajrMode.BOTH, iqamaGeneralEnabled = false, alerts = st.alerts + rows.associate { r ->
                r.p to PrayerAlert(enabled = true, sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib(r.adhan), iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = r.wait, iqamaSound = SoundRef.lib(r.iqama)) }) }
        }
        val back = runBlocking { SettingsRepository(app).current() }
        val plan = AlertPlanner.plan(back, PrayerCalculator.CAIRO, date, 1, dur)
        for (r in rows) {
            val a = back.alertFor(r.p)
            assertEquals(r.p.name, SoundRef.lib(r.adhan), a.audioUri); assertEquals(SoundRef.lib(r.iqama), a.iqamaSound); assertEquals(r.wait, a.iqamaWaitMinutes)
            val e = plan.single { it.prayer == r.p && it.isIqama }; val ad = plan.single { it.prayer == r.p && !it.isIqama && !it.isReminder }
            assertEquals(SoundRef.lib(r.adhan), AlertReceiver.soundRefFor(back, ad)); assertEquals(SoundRef.lib(r.iqama), AlertReceiver.soundRefFor(back, e))
            assertEquals(SoundStore.durationMs(app, SoundRef.lib(r.adhan)) + r.wait * 60_000L, e.triggerAt.toEpochMilli() - ad.triggerAt.toEpochMilli())
        }
        // changing one prayer touches none of the others
        runBlocking { SettingsRepository(app).update { st -> st.copy(alerts = st.alerts + (Prayer.ASR to st.alertFor(Prayer.ASR).copy(iqamaWaitMinutes = 31, iqamaSound = SoundRef.lib("iqama_beep"), audioUri = SoundRef.lib("adhan_zahrani")))) } }
        val after = runBlocking { SettingsRepository(app).current() }
        for (r in rows.filter { it.p != Prayer.ASR }) {
            val a = after.alertFor(r.p)
            assertEquals(SoundRef.lib(r.adhan), a.audioUri); assertEquals(SoundRef.lib(r.iqama), a.iqamaSound); assertEquals(r.wait, a.iqamaWaitMinutes)
        }
        assertEquals(31, after.alertFor(Prayer.ASR).iqamaWaitMinutes)
    }
    @Test fun waitChangeAfterDelivery_neverDeliversTheIqamaTwice_andAMovedPrayerTimeDoesNotRepeatAnAlert() {
        val st = one(AlertSound.NOTIFICATION, true, true)
        val first = adh(st, Prayer.DHUHR).single(); val i1 = iq(st, Prayer.DHUHR).single()
        val delivered = AlertReceiver.deliverDue(app, st, i1.triggerAt.plusSeconds(1))
        assertTrue(delivered.any { it.isIqama })
        // the user shortens the wait right after: the new iqama time is already past, and it is not delivered again
        val st2 = st.copy(alerts = st.alerts + (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(iqamaWaitMinutes = 2)))
        assertTrue(AlertReceiver.deliverDue(app, st2, i1.triggerAt.plusSeconds(30)).none { it.prayer == Prayer.DHUHR && it.isIqama })
        // a different location moves the prayer by minutes: the same-day alert keeps its identity
        val moved = st.copy(locationMode = com.meeqat.prayer.data.LocationMode.MANUAL,
            manualLocation = com.meeqat.prayer.data.SavedLocation("x", "y", st.activeLocation.latitude, st.activeLocation.longitude + 0.5, com.meeqat.prayer.data.LocationSource.CATALOG, "", ""))
        val movedPrayer = adh(moved, Prayer.DHUHR).single()
        assertTrue(movedPrayer.key != first.key); assertEquals(movedPrayer.dayKey, first.dayKey)
        assertTrue(AlertReceiver.deliverDue(app, moved, movedPrayer.triggerAt.plusSeconds(2)).none { it.prayer == Prayer.DHUHR && !it.isIqama && !it.isReminder })
    }
    @Test fun latenessLimitIsTenMinutes_anOlderAlertIsDroppedNotPlayedLate() {
        val st = one(AlertSound.NOTIFICATION, true, true)
        val i1 = iq(st, Prayer.DHUHR).single()
        assertTrue(AlertPlanner.due(st, PrayerCalculator.CAIRO, i1.triggerAt.plusSeconds(9 * 60 + 59), AlertReceiver.MAX_LATE, emptySet(), dur).any { it.isIqama })
        assertTrue(AlertPlanner.due(st, PrayerCalculator.CAIRO, i1.triggerAt.plusSeconds(10 * 60), AlertReceiver.MAX_LATE, emptySet(), dur).none { it.isIqama })
    }
    @Test fun iqamaSoundNamesCarryNoTrialSuffixAndHornIsGone() {
        IqamaLibrary.all.forEach { assertFalse(it.nameAr, it.nameAr.contains("نغمة تجريبية")) }
        assertEquals(2, IqamaLibrary.all.size)
        // the horn was removed as an instrument imitation: no longer listed or selectable
        assertNull(IqamaLibrary.byId("iqama_horn"))
        // an old setting naming a removed generated tone still resolves, onto the default recording
        assertEquals(IqamaLibrary.DEFAULT_ID, IqamaLibrary.byId("iqama_chime")!!.id)
    }

    // ---- real adhan start/end (iqama counted from the REAL end) ----
    private fun fullAdhan(w: Int, adhan: String = "adhan_minshawi") = AppSettings(fajrMode = FajrMode.BOTH,
        alerts = Prayer.alertables.associateWith { PrayerAlert(sound = AlertSound.NOTIFICATION) } +
            (Prayer.DHUHR to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib(adhan), iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = w)))
    private fun planAt(st: AppSettings, nowMs: Long) = AlertPlanner.plan(st, PrayerCalculator.CAIRO, date, 1, dur) { p, at -> AdhanRun.state(app, p, at, nowMs) }
    private fun iqAt(st: AppSettings, nowMs: Long) = planAt(st, nowMs).single { it.prayer == Prayer.DHUHR && it.isIqama }
    private fun dueAt(st: AppSettings, nowMs: Long, keys: Set<String> = emptySet()) = AlertPlanner.due(st, PrayerCalculator.CAIRO,
        java.time.Instant.ofEpochMilli(nowMs), AlertReceiver.MAX_LATE, keys, dur,
        // named, because the reminder day rule is now the last parameter and a trailing lambda would land on it
        runState = { p, at -> AdhanRun.state(app, p, at, nowMs) })
    /**
     * The real length of the recording that plays for «adhan_minshawi», read from the library instead of a constant:
     * v31 maps that old name onto the recording that replaced it, so a hardcoded length would test the wrong file.
     */
    private val minshawiMs: Long get() = SoundStore.durationMs(app, SoundRef.lib("adhan_minshawi"))

    @Test fun adhanStartsAndEndsOnTime_iqamaIsEndPlusWait() {
        val st = fullAdhan(10); val p = adh(st, Prayer.DHUHR).single().prayerAt
        AdhanRun.begin(app, Prayer.DHUHR, p, p.toEpochMilli()); AdhanRun.end(app, Prayer.DHUHR, p, p.toEpochMilli() + minshawiMs)
        assertEquals(p.toEpochMilli() + minshawiMs + 600_000L, iqAt(st, p.toEpochMilli() + 400_000L).triggerAt.toEpochMilli())
    }
    @Test fun adhanStartsTwoMinutesLate_iqamaIsTenMinutesAfterTheRealEnd() {
        val st = fullAdhan(10); val p = adh(st, Prayer.DHUHR).single().prayerAt
        val start = p.toEpochMilli() + 120_000L
        AdhanRun.begin(app, Prayer.DHUHR, p, start); AdhanRun.end(app, Prayer.DHUHR, p, start + minshawiMs)
        val nominal = p.toEpochMilli() + minshawiMs + 600_000L
        assertEquals(start + minshawiMs + 600_000L, iqAt(st, start + 400_000L).triggerAt.toEpochMilli())
        assertEquals(nominal + 120_000L, iqAt(st, start + 400_000L).triggerAt.toEpochMilli())
    }
    @Test fun iqamaAlarmFiringDuringTheAdhan_isNotPlayedThenPlaysAtRealEndPlusWait() {
        val st = fullAdhan(10); val p = adh(st, Prayer.DHUHR).single().prayerAt
        val start = p.toEpochMilli() + 120_000L
        AdhanRun.begin(app, Prayer.DHUHR, p, start); AdhanPlayState.set(true)
        val nominal = p.toEpochMilli() + minshawiMs + 600_000L
        // the nominal alarm time arrives while the (late) adhan is still playing
        assertTrue(nominal > start && nominal < start + minshawiMs + 600_000L)
        val nowMs = start + 5_000L + (nominal - start - 5_000L)       // = nominal, adhan "playing" per the stored state
        assertTrue(dueAt(st, nowMs + 1000).none { it.isIqama })
        assertTrue(AlertReceiver.deliverDue(app, st, java.time.Instant.ofEpochMilli(nowMs + 1000)).none { it.isIqama })
        // it was not marked delivered: after the real end it is planned at end + wait and is delivered then
        val end = start + minshawiMs + 1_000L
        AdhanRun.end(app, Prayer.DHUHR, p, end)
        val e = iqAt(st, end)
        assertEquals(end + 600_000L, e.triggerAt.toEpochMilli())
        assertTrue(dueAt(st, end + 600_000L - 30_000L).none { it.isIqama })          // after the end, before the wait completes
        assertTrue(dueAt(st, end + 600_000L + 1_000L).any { it.isIqama })
    }
    @Test fun unreadableLengthOfAnAddedFile_neverShortensTheWait() {
        val ref = SoundRef.custom(com.meeqat.prayer.data.SoundKind.ADHAN, "nope")
        assertEquals(0L, SoundStore.durationMs(app, ref))          // unreadable counts as unknown, not as a real length
        val st = AppSettings(fajrMode = FajrMode.BOTH, alerts = Prayer.alertables.associateWith { PrayerAlert(sound = AlertSound.NOTIFICATION) } +
            (Prayer.DHUHR to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = ref, iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 2)))
        val p = adh(st, Prayer.DHUHR).single().prayerAt
        AdhanRun.begin(app, Prayer.DHUHR, p, p.toEpochMilli()); AdhanPlayState.set(true)
        val nominalMs = p.toEpochMilli() + 120_000L                      // what the planner uses when the length is unknown
        assertEquals(nominalMs, iqAt(st, nominalMs).triggerAt.toEpochMilli())
        assertTrue(dueAt(st, nominalMs + 1_000L).none { it.isIqama })    // adhan (5 real minutes) still playing: nothing is played
        AdhanRun.end(app, Prayer.DHUHR, p, p.toEpochMilli() + 300_000L)
        assertEquals(p.toEpochMilli() + 300_000L + 120_000L, iqAt(st, p.toEpochMilli() + 301_000L).triggerAt.toEpochMilli())
    }
    @Test fun adhanStoppedManuallyMidPlay_iqamaIsNotPlayedEarlyOrImmediately() {
        val st = fullAdhan(10); val p = adh(st, Prayer.DHUHR).single().prayerAt
        AdhanRun.begin(app, Prayer.DHUHR, p, p.toEpochMilli()); AdhanRun.end(app, Prayer.DHUHR, p, p.toEpochMilli() + 30_000L)
        val nominal = p.toEpochMilli() + minshawiMs + 600_000L
        assertEquals(nominal, iqAt(st, p.toEpochMilli() + 31_000L).triggerAt.toEpochMilli())     // stop never moves it earlier
        assertTrue(dueAt(st, p.toEpochMilli() + 31_000L).none { it.isIqama })
        assertTrue(dueAt(st, p.toEpochMilli() + 31_000L + 600_000L).none { it.isIqama })
    }
    @Test fun aRunThatNeverReportedItsEndIsTreatedAsEndedAfterTwentyMinutes() {
        val st = fullAdhan(10); val p = adh(st, Prayer.DHUHR).single().prayerAt
        AdhanRun.begin(app, Prayer.DHUHR, p, p.toEpochMilli())
        AdhanPlayState.set(true)
        assertEquals(com.meeqat.prayer.domain.AdhanRunState.Playing, AdhanRun.state(app, Prayer.DHUHR, p, p.toEpochMilli() + 60_000L))
        assertTrue(AdhanRun.state(app, Prayer.DHUHR, p, p.toEpochMilli() + AdhanRun.STALE_MS + 1) is com.meeqat.prayer.domain.AdhanRunState.Ended)
    }
    @Test fun waitOf1440WithTheLongestAdhan_isNotDroppedAndCrossesMidnightCorrectly() {
        val st = AppSettings(fajrMode = FajrMode.BOTH, alerts = Prayer.alertables.associateWith { PrayerAlert(sound = AlertSound.NOTIFICATION) } +
            (Prayer.ISHA to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib("adhan_minshawi"), iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 1440)))
        val e = AlertPlanner.plan(st, PrayerCalculator.CAIRO, date, 1, dur).single { it.prayer == Prayer.ISHA && it.isIqama }
        assertEquals(e.prayerAt.toEpochMilli() + minshawiMs + 1440 * 60_000L, e.triggerAt.toEpochMilli())
        val due = AlertPlanner.due(st, PrayerCalculator.CAIRO, e.triggerAt.plusSeconds(1), AlertReceiver.MAX_LATE, emptySet(), dur)
        assertTrue(due.any { it.prayer == Prayer.ISHA && it.isIqama })
        assertEquals(e.triggerAt, AlertPlanner.next(st, PrayerCalculator.CAIRO, e.triggerAt.minusSeconds(5), dur)!!.triggerAt)
        val st2 = st.copy(alerts = st.alerts + (Prayer.ISHA to st.alertFor(Prayer.ISHA).copy(iqamaWaitMinutes = 400)))
        val e2 = AlertPlanner.plan(st2, PrayerCalculator.CAIRO, date, 1, dur).single { it.prayer == Prayer.ISHA && it.isIqama }
        assertEquals(date.plusDays(1), e2.triggerAt.atZone(PrayerCalculator.CAIRO).toLocalDate())
        assertTrue(AlertPlanner.due(st2, PrayerCalculator.CAIRO, e2.triggerAt.plusSeconds(1), AlertReceiver.MAX_LATE, emptySet(), dur).any { it.prayer == Prayer.ISHA && it.isIqama })
    }
    @Test fun changingTheWaitBeforeDeliveryReschedulesTheAlarm() {
        val st = fullAdhan(10); val p = adh(st, Prayer.DHUHR).single().prayerAt
        val now = p.plusSeconds(60)
        val am = shadowOf(app.getSystemService(android.app.AlarmManager::class.java))
        val e1 = AlarmScheduler(app).scheduleNext(st, now)!!
        assertTrue(e1.isIqama && e1.reminderMinutes == 10)
        assertEquals(e1.triggerAt.toEpochMilli(), am.peekNextScheduledAlarm()!!.triggerAtTime)
        val st3 = st.copy(alerts = st.alerts + (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(iqamaWaitMinutes = 3)))
        val e2 = AlarmScheduler(app).scheduleNext(st3, now)!!
        assertEquals(p.toEpochMilli() + minshawiMs + 180_000L, e2.triggerAt.toEpochMilli())
        assertEquals(e2.triggerAt.toEpochMilli(), am.peekNextScheduledAlarm()!!.triggerAtTime)
        assertEquals(1, am.scheduledAlarms.size)                                   // replaced, not duplicated
    }

    // ---- general iqama sound mode ----
    @Test fun generalIqamaModeDefaultsToOnWithTheBirdTone() {
        // the user decided: one sound for all iqamas is the active option out of the box, the bundled bird tone
        val st = AppSettings()
        assertTrue(st.iqamaGeneralEnabled)
        assertEquals(SoundRef.lib(IqamaLibrary.DEFAULT_ID), st.iqamaGeneralSound)
        Prayer.alertables.forEach { assertEquals(SoundRef.lib(IqamaLibrary.DEFAULT_ID), st.iqamaSoundFor(it)) }
        // the per-prayer sounds are still kept and play again only when the user turns the general mode off
        val off = st.copy(iqamaGeneralEnabled = false)
        Prayer.alertables.forEach { assertEquals(off.alertFor(it).iqamaSound, off.iqamaSoundFor(it)) }
    }

    @Test fun generalIqamaSoundOverridesEveryPrayerOnlyWhileEnabled() {
        val st = settings(Prayer.DHUHR to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib("adhan_minshawi"),
            iqamaEnabled = true, iqamaIsCustom = true, iqamaWaitMinutes = 9, iqamaSound = SoundRef.lib("iqama_beep"))).copy(
            iqamaGeneralEnabled = true, iqamaGeneralSound = SoundRef.lib("iqama_chime"))
        // while the general mode is on, every prayer resolves to the general sound, whatever its own kept sound is
        Prayer.alertables.forEach { assertEquals(SoundRef.lib("iqama_chime"), st.iqamaSoundFor(it)) }
        val plan = AlertPlanner.plan(st, PrayerCalculator.CAIRO, date, 1, dur)
        val iqama = plan.single { it.prayer == Prayer.DHUHR && it.isIqama }
        val adhan = plan.single { it.prayer == Prayer.DHUHR && !it.isIqama && !it.isReminder }
        assertEquals(SoundRef.lib("iqama_chime"), AlertReceiver.soundRefFor(st, iqama))
        assertEquals(SoundRef.lib("adhan_minshawi"), AlertReceiver.soundRefFor(st, adhan))   // the adhan sound is untouched
        // turning the general mode off returns each prayer to its own kept sound, nothing was overwritten
        val off = st.copy(iqamaGeneralEnabled = false)
        assertEquals(SoundRef.lib("iqama_beep"), AlertReceiver.soundRefFor(off, iqama))
        assertEquals(SoundRef.lib("iqama_beep"), off.alertFor(Prayer.DHUHR).iqamaSound)
    }

    @Test fun generalIqamaSettingsSurviveStorageRoundTrip() {
        runBlocking {
            val repo = SettingsRepository(app)
            repo.update { it.copy(iqamaGeneralEnabled = true, iqamaGeneralSound = SoundRef.lib("iqama_whistle")) }
            val back = repo.current()
            assertTrue(back.iqamaGeneralEnabled)
            assertEquals(SoundRef.lib("iqama_whistle"), back.iqamaGeneralSound)
            // per-prayer sounds written before the switch are still there
            repo.update { st -> st.copy(alerts = st.alerts + (Prayer.ASR to st.alertFor(Prayer.ASR).copy(iqamaSound = SoundRef.lib("iqama_beep")))) }
            val back2 = repo.current()
            assertEquals(SoundRef.lib("iqama_beep"), back2.alertFor(Prayer.ASR).iqamaSound)
            assertEquals(SoundRef.lib("iqama_whistle"), back2.iqamaSoundFor(Prayer.ASR))
            assertEquals(SoundRef.lib("iqama_beep"), back2.copy(iqamaGeneralEnabled = false).iqamaSoundFor(Prayer.ASR))
        }
    }

    @Test fun togglingTheGeneralSwitchOnAndOffKeepsEveryPerPrayerSoundAndTheGeneralChoice() {
        runBlocking {
            val repo = SettingsRepository(app)
            repo.update { it.copy(iqamaGeneralSound = SoundRef.lib("iqama_chime"),
                alerts = Prayer.alertables.associateWith { p -> PrayerAlert(iqamaEnabled = true, iqamaIsCustom = true, iqamaSound = SoundRef.lib("iqama_beep")) }) }
            repo.update { it.copy(iqamaGeneralEnabled = true) }    // toggle on
            repo.update { it.copy(iqamaGeneralEnabled = false) }   // toggle off
            val back = repo.current()
            Prayer.alertables.forEach { assertEquals(it.name, SoundRef.lib("iqama_beep"), back.alertFor(it).iqamaSound) }
            assertEquals(SoundRef.lib("iqama_chime"), back.iqamaGeneralSound)
            Prayer.alertables.forEach { assertEquals(SoundRef.lib("iqama_beep"), back.iqamaSoundFor(it)) }
        }
    }

    @Test fun aSavedGeneralOffChoiceWinsOverTheNewOnDefault() {
        // an existing user who turned the general mode off keeps it off after an app update: the stored value is
        // read back, and the new default (on) applies only when no value was ever saved (see the default test above)
        runBlocking {
            val repo = SettingsRepository(app)
            repo.update { it.copy(iqamaGeneralEnabled = false,
                alerts = it.alerts + (Prayer.ASR to it.alertFor(Prayer.ASR).copy(iqamaSound = SoundRef.lib("iqama_whistle")))) }
            val back = SettingsRepository(app).current()   // a fresh repository, as after an app update + restart
            assertFalse(back.iqamaGeneralEnabled)
            assertEquals(SoundRef.lib("iqama_whistle"), back.iqamaSoundFor(Prayer.ASR))
        }
    }
}
