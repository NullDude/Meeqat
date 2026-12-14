package com.meeqat.prayer

import android.app.Application
import android.util.Log
import com.meeqat.prayer.notify.DiagLog
import com.meeqat.prayer.notify.NotificationHelper
import com.meeqat.prayer.notify.RescheduleWorker

/**
 * Every step here is wrapped on its own. A widget update broadcast can cold-start this process, and an exception thrown
 * out of [onCreate] kills the process before the widget ever receives its RemoteViews: the card then sits on the
 * launcher's loading placeholder, forever, because every retry dies the same way. So no single step is allowed to take
 * the others down with it, and each failure is written where it can be read afterwards.
 */
class MeeqatApplication : Application() {

    private fun step(name: String, body: () -> Unit) {
        runCatching(body).onFailure {
            Log.e("MeeqatApp", "$name failed", it)
            DiagLog.add(this, "app:$name", it.javaClass.simpleName + ": " + it.message)
        }
    }

    override fun onCreate() {
        // الفجر الصادق is the 16.3-degree angle below the horizon (the owner's decision, 7 Dec 2026), which is what
        // v31 does. A build that carries its own SADIQ_ANGLE still wins, for experiments only. Set before anything can
        // compute a prayer time.
        com.meeqat.prayer.domain.SadiqMode.angleBelowHorizon =
            if (BuildConfig.SADIQ_ANGLE < 0.0) BuildConfig.SADIQ_ANGLE
            else com.meeqat.prayer.domain.SadiqMode.DEFAULT_ANGLE_BELOW_HORIZON
        super.onCreate()
        step("channels") { NotificationHelper.ensureChannels(this) }
        // A run cut short by the process dying left the alarm stream at our level: put it back before anything else.
        step("volume") { com.meeqat.prayer.notify.AdhanAlarmVolumeController(this).recoverIfSafe() }
        // The old downloaded adhan library is gone; free its files (settings that pointed at it are cleared on read).
        step("legacy-sounds") {
            Thread { runCatching { com.meeqat.prayer.data.SoundStore.removeLegacyDownloads(this) } }.start()
        }
        // One-time: this build's iqama shape, applied to an install that already has settings. Synchronous and before
        // the reschedule, so the first plan the new build makes already uses it.
        step("iqama-shape") {
            runCatching {
                kotlinx.coroutines.runBlocking {
                    com.meeqat.prayer.data.SettingsRepository(this@MeeqatApplication).applyIqamaShapeV19()
                }
            }
        }
        step("reschedule") { RescheduleWorker.enqueue(this) }
        // The persistent status notification follows the stored setting (ON by default) on every process start.
        step("status-service") { com.meeqat.prayer.notify.PrayerStatusService.syncAsync(this) }
        // One-time: the widget's own theme starts from the app's theme. The same pass keeps the launch window's mirror
        // (a synchronous copy read before the first frame) equal to the stored setting.
        step("theme-mirror") {
            Thread {
                runCatching {
                    val repo = com.meeqat.prayer.data.SettingsRepository(this@MeeqatApplication)
                    kotlinx.coroutines.runBlocking {
                        repo.adoptWidgetThemeFromAppTheme()
                        com.meeqat.prayer.data.ThemeMirror.write(this@MeeqatApplication, repo.current().theme)
                    }
                }
            }.start()
        }
        // Placed home-screen widgets repaint from the same engine as the screen, and arm their own alarm for the next
        // moment the card changes (the coming prayer, or midnight). refreshAll arms it too, from the same moment it draws.
        step("widget-refresh") { com.meeqat.prayer.widget.WidgetRender.refreshAll(this) }
        step("widget-alarm") { com.meeqat.prayer.widget.WidgetScheduler.syncAsync(this) }
    }
}
