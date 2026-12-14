package com.meeqat.prayer.notify

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Re-plans the next alert after reboot, app update, clock/date/time-zone change or exact-alarm permission change. */
class SystemEventsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val handled = setOf(
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
        if (intent.action !in handled) return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            try {
                AlarmScheduler.reschedule(app)
                // A reboot, an app update, a clock or time-zone change all clear or invalidate the widget's own alarms,
                // so they are armed again here whatever the action was. A new civil day changes what the cards say (the
                // Dhuhr row reads «الجمعة» on a Friday and «الظهر» otherwise), so on that action they are repainted at
                // once too, instead of waiting for the next minute.
                com.meeqat.prayer.widget.WidgetScheduler.syncAsync(app)
                if (intent.action == Intent.ACTION_DATE_CHANGED) {
                    com.meeqat.prayer.widget.WidgetRender.refreshAll(app)
                }
            } finally { pending.finish() }
        }
    }
}
