package com.meeqat.prayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meeqat.prayer.ui.MeeqatApp
import com.meeqat.prayer.ui.MainViewModel
import com.meeqat.prayer.notify.AlarmScheduler
import com.meeqat.prayer.notify.DiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /**
     * Every time the app comes to the foreground, put the next alert back in place. Opening the app is the moment he is
     * most likely to notice a missing alarm, and it costs nothing: scheduleNext replaces the single pending alarm, so
     * this can never create a second one. Runs off the main thread, once per open, and a failure is logged, not thrown.
     */
    override fun onStart() {
        super.onStart()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { AlarmScheduler.reschedule(applicationContext) }
                .onFailure { DiagLog.add(applicationContext, "reschedule_failed", it.toString()) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: MainViewModel = viewModel()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MeeqatApp(vm)
            }
        }
    }
}
