package com.meeqat.prayer.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SoundStore
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.data.GpsLocator
import com.meeqat.prayer.data.GpsResult
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.notify.AlarmScheduler
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SettingsRepository(app)

    val settings: StateFlow<AppSettings?> =
        repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Transient message (GPS result etc.) shown once by the UI. */
    val message = MutableStateFlow<String?>(null)
    val gpsBusy = MutableStateFlow(false)

    // ---- Sounds added from the phone (private copies; the originals are never touched) ----
    /** Bumped whenever the custom sound lists change so screens re-read them. */
    val customVersion = MutableStateFlow(0)

    /** Copies [uri] into the library of [kind]. [then] runs on success (for example to select it for a prayer). */
    fun addPhoneSound(kind: com.meeqat.prayer.data.SoundKind, uri: android.net.Uri, then: (com.meeqat.prayer.data.CustomSound) -> Unit = {}) {
        viewModelScope.launch {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SoundStore.addCustom(getApplication(), kind, uri) }
            when (r) {
                is SoundStore.Added.Ok -> { customVersion.value++; then(r.sound); message.value = "أُضيف إلى المكتبة: ${r.sound.name}" }
                is SoundStore.Added.Error -> message.value = r.message
            }
        }
    }

    fun deleteCustom(c: com.meeqat.prayer.data.CustomSound) {
        SoundStore.deleteCustom(getApplication(), c)
        customVersion.value++
        // automatic cleanup: every setting that used the deleted file reverts to its default sound
        viewModelScope.launch {
            var used = false
            repo.update { st -> st.resetDeletedSound(c.ref).also { used = it.second }.first }
            AlarmScheduler.reschedule(getApplication())
            message.value = if (used)
                "حُذف الصوت من المكتبة، وكان مستخدمًا في بعض تنبيهاتك فعاد كل إعداد متأثر إلى صوته الافتراضي (الإقامة إلى نغمة العصفور)."
            else "حُذف الصوت من المكتبة."
        }
    }

    // ---- Iqama (independent from the adhan settings) ----
    fun setIqamaEnabled(p: Prayer, on: Boolean) = update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(iqamaEnabled = on, iqamaIsCustom = true))) }
    fun setIqamaSound(p: Prayer, ref: String) = update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(iqamaSound = ref))) }
    fun setIqamaWait(p: Prayer, minutes: Int) = update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(iqamaWaitMinutes = minutes, iqamaIsCustom = true))) }
    /** Back to the general iqama for this prayer: its own values are kept but no longer used. */
    fun useGeneralIqama(p: Prayer) = update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(iqamaIsCustom = false))) }
    fun setGeneralIqamaEnabled(on: Boolean) = update { it.copy(generalIqamaEnabled = on) }
    fun setGeneralIqamaWait(minutes: Int) = update { it.copy(generalIqamaWaitMinutes = minutes.coerceIn(1, com.meeqat.prayer.data.IqamaWait.USER_MAX)) }
    /** One iqama sound for every prayer; the per-prayer sounds are kept untouched and used again when this is turned off. */
    fun setIqamaGeneralEnabled(on: Boolean) = update { it.copy(iqamaGeneralEnabled = on) }
    fun setIqamaGeneralSound(ref: String) = update { it.copy(iqamaGeneralSound = ref) }

    /** target == null sets the general adhan sound; otherwise only that prayer's own sound. */
    fun chooseSound(target: Prayer?, ref: String, name: String) {
        if (target == null) update { it.copy(adhanUri = ref, adhanName = name) }
        else update { st -> st.copy(
            alerts = st.alerts + (target to st.alertFor(target).copy(audioUri = ref, audioName = name, sound = AlertSound.ADHAN, soundIsCustom = true))) }
    }

    fun useGeneralSound(p: Prayer) = update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(audioUri = null, audioName = null))) }

    // ---- Per-prayer alert card on the alerts screen (v31 keeps all of these inside each prayer's card) ----
    fun setAlertEnabled(p: Prayer, on: Boolean) = update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(enabled = on))) }
    /** Choosing a type for one prayer makes it that prayer's own choice, which the general type no longer overrides. */
    fun setAlertSound(p: Prayer, snd: AlertSound) = update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(sound = snd, soundIsCustom = true))) }
    fun setPrayerReminderSound(p: Prayer, ref: String) = update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(reminderSoundId = ref))) }

    // ---- The general reminder: one value and one phrase for every prayer, each overridable per prayer ----
    fun setGeneralReminderMinutes(minutes: Int) =
        update { it.copy(generalReminderMinutes = minutes.coerceIn(0, com.meeqat.prayer.data.ReminderWait.MAX)) }
    fun setGeneralReminderSound(ref: String?) = update { it.copy(generalReminderSoundId = ref) }
    /** This prayer follows the general reminder minutes again. */
    fun useGeneralReminder(p: Prayer) =
        update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(reminderIsCustom = false))) }
    /** This prayer plays the general reminder phrase again (or its own default when there is none). */
    fun useGeneralReminderSound(p: Prayer) =
        update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(reminderSoundId = null))) }

    /** Persists a settings change and immediately re-plans notifications from the new state. */
    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            repo.update(transform)
            AlarmScheduler.reschedule(getApplication())
        }
    }

    /** Explicit user choice of a location. This is the only way MANUAL mode is entered, and only the user leaves it. */
    fun chooseManual(location: SavedLocation) = update {
        it.copy(locationMode = LocationMode.MANUAL, manualLocation = location)
    }

    /** Changes only the displayed name/administrative path of the GPS fix; its coordinates (used for prayer times) stay exactly as measured. */
    fun renameGps(place: com.meeqat.prayer.data.Place) = update { st ->
        val g = st.gpsLocation ?: return@update st
        val l = com.meeqat.prayer.data.PlacesDb.toLocation(place)
        st.copy(gpsLocation = g.copy(name = l.name, governorate = l.governorate, district = l.district, placeId = l.placeId))
    }

    fun refreshGps(switchToGps: Boolean) {
        // One fix at a time: a second tap, or the permission result arriving while the first fix is still running,
        // must not start a second request that would then clear the busy state under the first one.
        if (gpsBusy.value) return
        gpsBusy.value = true
        viewModelScope.launch {
            try {
                // A deadline outside the locator as well, so that no request and no exception can leave the screen
                // waiting: whatever happens below, the busy state is cleared in the finally.
                val r = kotlinx.coroutines.withTimeoutOrNull(GpsLocator.TOTAL_BUDGET_MS) {
                    GpsLocator(getApplication()).fix()
                } ?: GpsResult.Unavailable
                when (r) {
                    is GpsResult.Fix -> {
                        repo.update { s ->
                            s.copy(gpsLocation = r.location,
                                locationMode = if (switchToGps) LocationMode.GPS else s.locationMode)
                        }
                        AlarmScheduler.reschedule(getApplication())
                        if (switchToGps) message.value = "تم تحديد موقعك: ${r.location.name}"
                    }
                    GpsResult.OutsideEgypt -> message.value = "الموقع الحالي خارج مصر. اختر موقعًا يدويًا."
                    GpsResult.LocationOff ->
                        message.value = "خدمة الموقع مغلقة على هذا الهاتف. شغّل الموقع (GPS) ثم أعد المحاولة، أو اختر موقعك يدويًا."
                    GpsResult.Unavailable ->
                        message.value = "تعذّر تحديد موقعك في الوقت المتاح. أعد المحاولة، أو اختر موقعك يدويًا من القائمة."
                }
            } catch (t: Throwable) {
                message.value = "تعذّر تحديد موقعك. أعد المحاولة، أو اختر موقعك يدويًا من القائمة."
            } finally {
                gpsBusy.value = false
            }
        }
    }

    /**
     * Ends the waiting state from the screen side. The screen runs its own deadline, so the spinner cannot outlive
     * the attempt even if the location request never answers at all.
     */
    fun abortGps() {
        gpsBusy.value = false
        message.value = "تعذّر تحديد موقعك في الوقت المتاح. أعد المحاولة، أو اختر موقعك يدويًا من القائمة."
    }

    fun reset() {
        viewModelScope.launch {
            repo.reset()
            AlarmScheduler.reschedule(getApplication())
            message.value = "تمت إعادة الضبط"
        }
    }
}
