package com.meeqat.prayer.domain

import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What is known about the REAL playback of a prayer's adhan (see AdhanRun). */
sealed interface AdhanRunState {
    object None : AdhanRunState
    object Playing : AdhanRunState
    data class Ended(val atMs: Long) : AdhanRunState
}

/** One scheduled alert: either the prayer itself or an advance reminder. */
data class AlertEvent(
    val prayer: Prayer,
    val isReminder: Boolean,
    val reminderMinutes: Int,
    val triggerAt: Instant,
    val prayerAt: Instant,
    val sound: AlertSound,
    /** True for the iqama alert; [reminderMinutes] then holds the wait after the prayer time. */
    val isIqama: Boolean = false,
    /** The reminder's own sound (a [com.meeqat.prayer.data.ReminderLibrary] id), null when it makes no sound. */
    val reminderSoundId: String? = null
) {
    /** Stable identity used to guarantee that an alert is never delivered twice. */
    val key: String get() = "${prayer.name}|${if (isIqama) "I$reminderMinutes" else if (isReminder) "R$reminderMinutes" else "P"}|${prayerAt.epochSecond}"

    /**
     * Coarser identity: prayer + kind + civil day, ignoring the exact second and the iqama wait. An alert already
     * delivered under this identity is not delivered again when a location, Asr or wait change moves its time.
     */
    // The reminder's day identity deliberately leaves the minutes out: it names "this prayer's reminder today", which
    // is what the day-level rule asks about. The exact [key] still carries the minutes, so the same reminder can never
    // be delivered twice; whether a re-planned reminder may fire is decided by time in [AlertPlanner.due].
    val dayKey: String get() = "D|${prayer.name}|${if (isIqama) "I" else if (isReminder) "R" else "P"}|${prayerAt.atZone(PrayerCalculator.CAIRO).toLocalDate()}"
}

/**
 * Pure logic that decides which alerts exist. Everything is computed from the astronomical engine and the
 * current settings, so there are no hardcoded times and a location or settings change simply produces a new plan.
 */
object AlertPlanner {

    /** All alert events for the civil dates [from, from + days) sorted by trigger time. */
    fun plan(
        settings: AppSettings, zone: ZoneId, from: LocalDate, days: Int,
        adhanDurationMs: (String?) -> Long = { 0L },
        runState: (Prayer, Instant) -> AdhanRunState = { _, _ -> AdhanRunState.None }
    ): List<AlertEvent> {
        val loc = settings.activeLocation
        val events = mutableListOf<AlertEvent>()
        for (i in 0 until days) {
            val date = from.plusDays(i.toLong())
            val times = PrayerCalculator.calculate(loc.latitude, loc.longitude, date, zone, settings.asr)
            for (p in Prayer.alertables) {
                // A Fajr moment excluded by the chosen Fajr mode: no alert and no iqama (settings are kept).
                if (!p.alertable || !settings.fajrMode.includes(p)) continue
                val a = settings.alertFor(p)
                // The effective type: the prayer's own explicit choice when set, else the general default type.
                val sound = settings.alertSoundFor(p)
                val at = times[p].toInstant()
                if (a.enabled) {
                    events += AlertEvent(p, false, 0, at, at, sound)
                    // One reminder per prayer per day, at the minutes the single rule decides. The general value never
                    // adds a second reminder on top of a prayer's own one.
                    val reminderMinutes = settings.reminderMinutesFor(p)
                    if (reminderMinutes > 0) {
                        events += AlertEvent(p, true, reminderMinutes, at.minusSeconds(reminderMinutes * 60L), at,
                            // Silent when the prayer's own type is silent, and silent when the reminder's sound switch
                            // is off: the card promises «إذا أُغلق يظهر التذكير صامتًا في موعده».
                            if (sound == AlertSound.SILENT || !settings.reminderSoundEnabled) AlertSound.SILENT
                            else AlertSound.NOTIFICATION,
                            reminderSoundId = settings.reminderSoundFor(p, at.atZone(zone)))
                    }
                }
                if (settings.iqamaActive(p)) {
                    // The iqama is independent of the prayer switch and of the alert type ("silent" concerns the adhan only).
                    // After a full adhan the wait starts when the recording ends, so the iqama never cuts the adhan off;
                    // otherwise (notification only, silent, prayer alert off) it starts at prayer time.
                    val playsAdhan = a.enabled && sound == AlertSound.ADHAN
                    val offsetMs = if (playsAdhan) adhanDurationMs(settings.audioUriFor(p)).coerceAtLeast(0L) else 0L
                    val waitMs = settings.iqamaWaitFor(p) * 60_000L
                    var triggerMs = at.toEpochMilli() + offsetMs + waitMs
                    // The wait counts from the REAL end of the adhan: a late start, or a length that was unknown (0), moves it later;
                    // a stop by the user never moves it earlier. While the adhan is still playing nothing is due yet.
                    val rs = if (playsAdhan) runState(p, at) else AdhanRunState.None
                    if (rs is AdhanRunState.Ended) triggerMs = maxOf(triggerMs, rs.atMs + waitMs)
                    val trigger = Instant.ofEpochMilli(triggerMs)
                    events += AlertEvent(p, false, settings.iqamaWaitFor(p), trigger, at, AlertSound.ADHAN, isIqama = true)
                }
            }
        }
        return events.sortedBy { it.triggerAt }
    }

    /**
     * Events whose time has come and that are not too old to be useful, in order. Several events may share the same
     * instant (for example Fajr and Fajr Sadiq in the same minute); all of them are returned and none is skipped.
     * An event already in [deliveredKeys] is never returned again (no duplicates).
     */
    fun due(
        settings: AppSettings, zone: ZoneId, now: Instant, maxLate: java.time.Duration, deliveredKeys: Set<String>,
        adhanDurationMs: (String?) -> Long = { 0L },
        runState: (Prayer, Instant) -> AdhanRunState = { _, _ -> AdhanRunState.None },
        /** When this prayer's reminder last really fired today, in epoch millis, or null when it did not. */
        reminderDeliveredAt: (Prayer, Instant) -> Long? = { _, _ -> null }
    ): List<AlertEvent> {
        val today = now.atZone(zone).toLocalDate().minusDays(1)
        return plan(settings, zone, today, 3, adhanDurationMs, runState).filter {
            !it.triggerAt.isAfter(now) &&
                // A reminder stays useful until its prayer, however late the system hands it over: deep battery saving
                // can defer an exact alarm by many minutes, and throwing away a reminder that still has an hour to run
                // was the wrong trade. The adhan and the iqama keep [maxLate], because a late adhan is not the prayer.
                (it.isReminder || java.time.Duration.between(it.triggerAt, now) < maxLate) &&
                it.key !in deliveredKeys &&
                // A reminder's day mark is one per prayer per day, so checking it here would also block a reminder he
                // set again for a later moment. The time rule two lines down is the one that decides those.
                (it.isReminder || it.dayKey !in deliveredKeys) &&
                // A reminder is only useful BEFORE its prayer. Once the prayer time has come it is a missed alert:
                // it must never make a sound over the adhan, so it is not delivered at all.
                !(it.isReminder && !now.isBefore(it.prayerAt)) &&
                // One reminder per prayer per day: a re-planned reminder that would fire at or before the moment the
                // day's reminder already fired is the same reminder arriving in addition, so it is dropped. A reminder
                // that would fire LATER than that moment is a new instruction from him and is delivered.
                !(it.isReminder &&
                    (reminderDeliveredAt(it.prayer, it.prayerAt) ?: Long.MIN_VALUE) >= it.triggerAt.toEpochMilli()) &&
                // an iqama never starts while its adhan is still playing; it is re-planned from the real end afterwards
                !(it.isIqama && runState(it.prayer, it.prayerAt) == AdhanRunState.Playing)
        }
    }

    /**
     * Events whose time has passed, that are too old to deliver and that were never delivered. They are NOT posted (a
     * reminder that lands after its prayer is useless), but they must never vanish without a trace, so the caller logs
     * them. Bounded to [MISSED_WINDOW] so an old day does not flood the log. Pure, so the rule can be tested.
     */
    fun missed(
        settings: AppSettings, zone: ZoneId, now: Instant, maxLate: java.time.Duration, deliveredKeys: Set<String>,
        adhanDurationMs: (String?) -> Long = { 0L },
        runState: (Prayer, Instant) -> AdhanRunState = { _, _ -> AdhanRunState.None },
        /** The same rule as [due]: a reminder suppressed there is not a dropped alert and must not be reported. */
        reminderDeliveredAt: (Prayer, Instant) -> Long? = { _, _ -> null }
    ): List<AlertEvent> {
        val today = now.atZone(zone).toLocalDate().minusDays(1)
        return plan(settings, zone, today, 3, adhanDurationMs, runState).filter {
            !it.triggerAt.isAfter(now) &&
                // The same rule as [due]: a reminder is lost only once its prayer has come, the adhan and the iqama
                // once they are older than [maxLate]. Anything [due] delivers must never be reported as missed.
                (if (it.isReminder) !now.isBefore(it.prayerAt)
                else java.time.Duration.between(it.triggerAt, now) >= maxLate) &&
                java.time.Duration.between(it.triggerAt, now) < MISSED_WINDOW &&
                it.key !in deliveredKeys &&
                (it.isReminder || it.dayKey !in deliveredKeys) &&
                !(it.isReminder &&
                    (reminderDeliveredAt(it.prayer, it.prayerAt) ?: Long.MIN_VALUE) >= it.triggerAt.toEpochMilli())
        }
    }

    /** How far back a dropped alert is still worth reporting in the diagnostics. */
    val MISSED_WINDOW: java.time.Duration = java.time.Duration.ofHours(6)

    /** First event strictly after [now], looking up to 3 days ahead (also covers a late-night location change). */
    fun next(
        settings: AppSettings, zone: ZoneId, now: Instant, adhanDurationMs: (String?) -> Long = { 0L },
        runState: (Prayer, Instant) -> AdhanRunState = { _, _ -> AdhanRunState.None }
    ): AlertEvent? {
        val today = now.atZone(zone).toLocalDate().minusDays(1)
        return plan(settings, zone, today, 5, adhanDurationMs, runState).firstOrNull { it.triggerAt.isAfter(now) }
    }
}
