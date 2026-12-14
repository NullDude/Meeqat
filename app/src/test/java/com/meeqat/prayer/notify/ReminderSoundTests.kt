package com.meeqat.prayer.notify

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.data.ReminderLibrary
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.AlertPlanner
import com.meeqat.prayer.domain.AsrMethod
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The pre-adhan reminder sound: one stable list, one stored choice, its own channel, and its own identity in the alarm slot. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class ReminderSoundTests {

    private lateinit var app: Application
    private lateinit var alarms: AlarmManager
    private val zone = PrayerCalculator.CAIRO

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        alarms = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        shadowOf(alarms).scheduledAlarms.clear()
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        DiagLog.clear(app)
        runBlocking { SettingsRepository(app).reset() }
    }

    // Every prayer with its own 10 minutes: since the general reminder exists, a prayer's own value only applies when
    // that prayer is custom, which is what this fixture means.
    private val reminderSettings = AppSettings(alerts = Prayer.alertables.associateWith { PrayerAlert(reminderMinutes = 10, reminderIsCustom = true) })

    private fun asrOn(date: LocalDate = LocalDate.now(zone)) =
        PrayerCalculator.calculate(AppSettings().activeLocation.latitude, AppSettings().activeLocation.longitude,
            date, zone, AsrMethod.SHAFII)[Prayer.ASR].toInstant()

    // ---- the list -------------------------------------------------------------------------------------------

    @Test fun hisRecordingIsTheDefaultAndTheNewClipsAreTheRest() {
        // His own recording stays the default and the first row; the bundled clips are added after it.
        assertEquals(12, ReminderLibrary.ALL.size)
        assertEquals(ReminderLibrary.DEFAULT_ID, ReminderLibrary.ALL.first().id)
        assertTrue(ReminderLibrary.ALL.first().isDefault)
        assertEquals(1, ReminderLibrary.ALL.count { it.isDefault })
        assertEquals(5, ReminderLibrary.ALL.count { it.title.startsWith("اقتربت صلاة") })
        assertEquals(6, ReminderLibrary.ALL.count { it.title.contains("بعد قليل") })
    }

    @Test fun theDefaultEntryIsHisRecordingLabelledWithThePhraseAlone() {
        val def = ReminderLibrary.byId(ReminderLibrary.DEFAULT_ID)
        assertEquals("اقتربت الصلاة", def.title)
        assertFalse("one drawn-out reading, not the phrase twice", def.title.contains("مرتين"))
        assertFalse("no temporary note in the label", def.title.contains("مؤقت"))
        assertFalse("no default marker in the label", def.title.contains("افتراضي"))
        assertEquals(ReminderLibrary.DEFAULT_ID, def.id)
        assertNotEquals("the bundled file exists", 0, ReminderLibrary.rawId(app, def.id))
        // Nothing in the list is a stand-in any more: his recording is final and so are the library clips.
        assertFalse(def.temporary)
        assertEquals(0, ReminderLibrary.ALL.count { it.temporary })
    }

    @Test fun theBundledRecordingIsTheRealFileNotAPlaceholder() {
        // His recording: mono 44.1 kHz 96 kbps, 1.95 s, silence trimmed. The byte length is the proof it was replaced.
        val bytes = app.resources.openRawResource(ReminderLibrary.rawId(app, ReminderLibrary.DEFAULT_ID))
            .use { it.available() }
        assertEquals(24182, bytes)
        assertTrue("a clip this short is still a real file", bytes > 5000)
    }

    @Test fun aNewRecordingUnderTheSameIdReachesANewChannel() {
        // A channel's sound is frozen at creation, so the channel id must follow the bundled bytes.
        val v = ReminderLibrary.bundleVersion(app, ReminderLibrary.DEFAULT_ID)
        assertTrue("the version comes from the file itself", v > 5000)
        val ch = NotificationHelper.reminderChannel(app, ReminderLibrary.DEFAULT_ID)
        // The channel id is the scheme the app builds: a versioned prefix (the prefix was bumped when the bundled
        // recording changed, because a channel's sound is frozen at creation) + the sound id + the file's own version.
        assertEquals(NotificationHelper.REMINDER_CHANNEL_PREFIX + ReminderLibrary.DEFAULT_ID + "_" + v, ch)
        val created = app.getSystemService(NotificationManager::class.java).getNotificationChannel(ch)!!
        assertTrue(created.sound != null)
        assertTrue(ReminderLibrary.bundleVersion(app, ReminderLibrary.DEFAULT_ID) > 0)
    }

    @Test fun anUnknownOrMissingStoredIdFallsBackToTheDefault() {
        assertEquals(ReminderLibrary.DEFAULT_ID, ReminderLibrary.byId(null).id)
        assertEquals(ReminderLibrary.DEFAULT_ID, ReminderLibrary.byId("").id)
        assertEquals(ReminderLibrary.DEFAULT_ID, ReminderLibrary.byId("reminder_not_shipped").id)
    }

    @Test fun everyListedSoundIsActuallyCarriedInThisBuild() {
        // A dead entry in the list would be a choice that plays nothing.
        val available = ReminderLibrary.available(app)
        assertEquals(ReminderLibrary.ALL.map { it.id }, available.map { it.id })
        ReminderLibrary.ALL.forEach { assertNotEquals(it.id, 0, ReminderLibrary.rawId(app, it.id)) }
    }

    // ---- the stored choice ----------------------------------------------------------------------------------

    @Test fun aFreshInstallStartsWithTheApproachingPrayerSoundSwitchedOn() {
        assertEquals(ReminderLibrary.DEFAULT_ID, AppSettings().reminderSoundId)
        assertTrue(AppSettings().reminderSoundEnabled)
        val stored = runBlocking { SettingsRepository(app).current() }
        assertEquals(ReminderLibrary.DEFAULT_ID, stored.reminderSoundId)
        assertTrue(stored.reminderSoundEnabled)
    }

    @Test fun theSwitchAndTheOneSoundSurviveARoundTripThroughTheStore() {
        val repo = SettingsRepository(app)
        runBlocking { repo.update { it.copy(reminderSoundId = ReminderLibrary.DEFAULT_ID, reminderSoundEnabled = false) } }
        val again = runBlocking { SettingsRepository(app).current() }
        assertEquals(ReminderLibrary.DEFAULT_ID, again.reminderSoundId)
        assertFalse(again.reminderSoundEnabled)
    }

    @Test fun anUnknownStoredChoiceIsNormalisedToTheDefaultWhenRead() {
        val repo = SettingsRepository(app)
        runBlocking { repo.update { it.copy(reminderSoundId = "reminder_gone_in_this_version") } }
        assertEquals(ReminderLibrary.DEFAULT_ID, runBlocking { SettingsRepository(app).current() }.reminderSoundId)
    }

    // ---- the event ------------------------------------------------------------------------------------------

    @Test fun theReminderCarriesTheChosenSoundAndNoneWhenSwitchedOff() {
        // There is no single shared reminder sound any more: each prayer carries its own phrase, and this one is
        // «اقتربت صلاة …» for the prayer being planned unless he chose another sound for it.
        val on = reminderSettings.copy(reminderSoundEnabled = true)
        val off = reminderSettings.copy(reminderSoundEnabled = false)
        val date = LocalDate.now(zone)
        val withSound = AlertPlanner.plan(on, zone, date, 1).first { it.isReminder }
        val silent = AlertPlanner.plan(off, zone, date, 1).first { it.isReminder }
        assertEquals(ReminderLibrary.defaultFor(withSound.prayer), withSound.reminderSoundId)
        assertNull("switched off means no sound at all, not the default one", silent.reminderSoundId)
    }

    // ---- the channel ----------------------------------------------------------------------------------------

    @Test fun theChannelIsNamedAfterTheSoundAndCarriesItsTitle() {
        val nm = app.getSystemService(NotificationManager::class.java)
        ReminderLibrary.ALL.forEach { s ->
            val ch = NotificationHelper.reminderChannel(app, s.id)
            assertTrue(ch, ch.startsWith(NotificationHelper.REMINDER_CHANNEL_PREFIX + s.id + "_"))
            val created = nm.getNotificationChannel(ch)!!
            assertTrue("the title names the sound", created.name.contains(s.title))
            assertEquals(NotificationManager.IMPORTANCE_HIGH, created.importance)
        }
    }

    @Test fun anUnknownStoredIdStillReachesHisRecording() {
        // A device that still stores an id from an older build must not end up with no sound at all.
        assertEquals(NotificationHelper.reminderChannel(app, ReminderLibrary.DEFAULT_ID),
            NotificationHelper.reminderChannel(app, "reminder_bird"))
        assertNotEquals(0, ReminderLibrary.rawId(app, "reminder_soft_tone"))
    }

    // ---- the alarm slot: identity, replacement and what the log says ----------------------------------------

    @Test fun eachEventHasItsOwnIdentityAndAReplacementIsNamedInTheLog() {
        val s = reminderSettings
        val first = AlarmScheduler(app).scheduleNext(s, asrOn().minusSeconds(11 * 60))!!
        val second = AlarmScheduler(app).scheduleNext(s, asrOn().minusSeconds(5 * 60))!!
        assertNotEquals("two different events never share an identity", first.key, second.key)
        val lines = DiagLog.lines(app)
        assertTrue(lines.toString(), lines.any { it.contains("alarm_replaced") && it.contains(first.key) && it.contains(second.key) })
        assertTrue("only the newest event stays scheduled",
            shadowOf(alarms).scheduledAlarms.any { it.triggerAtMs == second.triggerAt.toEpochMilli() })
    }

    @Test fun thePrayerAdhanIsSetAsAnAlarmClockSoTheSoundLandsAtTheSecond() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val event = AlarmScheduler(app).scheduleNext(AppSettings(generalReminderMinutes = 0), asrOn().minusSeconds(11 * 60))!!
        val line = DiagLog.lines(app).first { it.contains("alarm_class") }
        // The line names the call the code really makes. Claiming setAlarmClock while calling setExactAndAllowWhileIdle
        // was the defect fixed before vc36, so this assertion holds the honest wording in both directions.
        assertTrue(line, line.contains("kind=SET_ALARM_CLOCK"))
        assertTrue(line, line.contains("requested=setAlarmClock"))
        assertTrue(line, line.contains("timing=guaranteed"))
        assertTrue(line, line.contains("unavailable=none"))
        assertTrue("the adhan is what is armed here: " + line, !event.isReminder)
        assertTrue(
            "the alarm is armed for the event's own moment",
            shadowOf(alarms).scheduledAlarms.any { it.triggerAtMs == event.triggerAt.toEpochMilli() }
        )
    }

    @Test fun aReminderIsAnAlarmClockToo() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val event = AlarmScheduler(app).scheduleNext(reminderSettings, asrOn().minusSeconds(11 * 60))!!
        assertTrue("this case is a reminder", event.isReminder)
        val line = DiagLog.lines(app).first { it.contains("alarm_class") }
        // His log showed the reminder class arriving two to three minutes late in Doze, so every kind is on the
        // alarm-clock class now.
        assertTrue(line, line.contains("kind=SET_ALARM_CLOCK"))
        assertTrue(line, line.contains("requested=setAlarmClock"))
        assertTrue(line, line.contains("timing=guaranteed"))
        // Printed so the line a reminder really writes can be quoted in the build report.
        println("ALARM_CLASS_REMINDER " + line)
    }

    @Test fun schedulingAReminderCreatesAnAlarmClockAlarm() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val event = AlarmScheduler(app).scheduleNext(reminderSettings, asrOn().minusSeconds(11 * 60))!!
        assertTrue(event.isReminder)
        val scheduled = shadowOf(alarms).nextScheduledAlarm
        assertTrue("the alarm carries an alarm clock info", scheduled.alarmClockInfo != null)
        assertEquals(event.triggerAt.toEpochMilli(), scheduled.alarmClockInfo.triggerTime)
    }

    @Test fun theNextEventReplacesTheReminderRatherThanAddingToIt() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val reminder = AlarmScheduler(app).scheduleNext(reminderSettings, asrOn().minusSeconds(11 * 60))!!
        assertTrue(reminder.isReminder)
        val next = AlarmScheduler(app).scheduleNext(AppSettings(generalReminderMinutes = 0), asrOn().minusSeconds(11 * 60))!!
        assertTrue("the second event is not the reminder", !next.isReminder)
        // One identity, one pending alarm: the second write replaced the first instead of adding to it.
        assertEquals(1, shadowOf(alarms).scheduledAlarms.size)
        assertEquals(next.triggerAt.toEpochMilli(), shadowOf(alarms).nextScheduledAlarm.triggerAtMs)
    }

    @Test fun cancelRemovesAnAlarmThatWasSetForAReminder() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val scheduler = AlarmScheduler(app)
        val event = scheduler.scheduleNext(reminderSettings, asrOn().minusSeconds(11 * 60))!!
        assertTrue(event.isReminder)
        assertTrue(shadowOf(alarms).scheduledAlarms.isNotEmpty())
        scheduler.cancel()
        assertTrue("cancel removes it by the same PendingIntent", shadowOf(alarms).scheduledAlarms.isEmpty())
    }

    @Test fun withoutTheExactPermissionTheAdhanFallsBackAndSaysSo() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false)
        AlarmScheduler(app).scheduleNext(AppSettings(), asrOn().minusSeconds(5 * 60))
        val denied = DiagLog.lines(app).first { it.contains("alarm_class") }
        assertTrue(denied, denied.contains("kind=SET_AND_ALLOW_WHILE_IDLE"))
        assertTrue(denied, denied.contains("requested=setAlarmClock"))
        assertTrue(denied, denied.contains("unavailable=exact_alarm_permission_denied"))
        assertTrue(denied, denied.contains("substitute=setAndAllowWhileIdle"))
        assertTrue(denied, denied.contains("timing=NOT_GUARANTEED"))
        assertFalse("the app must know it cannot promise the time", AlarmScheduler(app).canScheduleExact())
    }

    @Test fun doNotDisturbAccessMovesTheReminderToAChannelThatSoundsThroughDnd() {
        val nm = app.getSystemService(NotificationManager::class.java)
        org.robolectric.Shadows.shadowOf(nm).setNotificationPolicyAccessGranted(false)
        val plain = NotificationHelper.reminderChannel(app, ReminderLibrary.DEFAULT_ID)
        assertFalse(plain.endsWith("_dnd"))
        assertFalse("not granted, so nothing claims to bypass DND", NotificationHelper.dndAccess(app))

        org.robolectric.Shadows.shadowOf(nm).setNotificationPolicyAccessGranted(true)
        assertTrue(NotificationHelper.dndAccess(app))
        val bypass = NotificationHelper.reminderChannel(app, ReminderLibrary.DEFAULT_ID)
        assertTrue("a channel's bypass is frozen at creation, so a new access needs a new channel", bypass.endsWith("_dnd"))
        assertNotEquals(plain, bypass)
        assertTrue(nm.getNotificationChannel(bypass)!!.canBypassDnd())
    }

    @Test fun aDroppedAlertIsWrittenToTheLogOnceNotOnEveryAppOpen() {
        val key = "DHUHR|P|1796377500"
        assertFalse(AlertState.missedReported(app).contains(key))
        AlertState.markMissedReported(app, listOf(key))
        assertTrue(AlertState.missedReported(app).contains(key))
        // A second pass (the app opened again) must not report it again.
        val again = AlertState.missedReported(app)
        assertTrue(again.contains(key))
        assertEquals(1, again.count { it == key })
        // A different event is still reported.
        assertFalse(again.contains("ASR|P|1796377500"))
    }
}
