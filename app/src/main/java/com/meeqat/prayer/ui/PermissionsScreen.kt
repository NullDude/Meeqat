package com.meeqat.prayer.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.notify.AlarmScheduler
import com.meeqat.prayer.notify.NotificationHelper

/**
 * The slim screen behind «إعدادات التنبيهات»: the state of the four permissions and the buttons that grant them,
 * and nothing else. Every sound and alert section moved to the screen behind «تخصيص الصوت والتنبيهات لكل صلاة على حدة».
 */
@Composable
fun PermissionsScreen(vm: MainViewModel, s: AppSettings, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    val msg by vm.message.collectAsState()
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }
    var canPost by remember { mutableStateOf(NotificationHelper.canPost(ctx)) }
    var dndAccess by remember { mutableStateOf(NotificationHelper.dndAccess(ctx)) }
    var openHelp by remember { mutableStateOf<String?>(null) }
    val exactOk = AlarmScheduler(ctx).canScheduleExact()
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        canPost = NotificationHelper.canPost(ctx) || it
    }
    // Coming back from a system screen: read the real state, never assume it changed.
    val owner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                dndAccess = NotificationHelper.dndAccess(ctx)
                canPost = NotificationHelper.canPost(ctx)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    Scaffold(topBar = { MeeqatTopBar("حالة الأذونات", onBack) }, snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
    SectionCard("حالة الأذونات") {
        KeyValue("الإشعارات", if (canPost) "مسموحة" else "غير مسموحة")
        if (!canPost && Build.VERSION.SDK_INT >= 33) {
            Button(onClick = { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("السماح بالإشعارات") }
        }
        KeyValue("المنبّهات الدقيقة", if (exactOk) "مسموحة" else "غير مسموحة")
        if (!exactOk && Build.VERSION.SDK_INT >= 31) {
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
            }) { Text("السماح بالمنبّهات الدقيقة") }
        }
        Text(
            "بعض الهواتف توقف التطبيقات في الخلفية لتوفير البطارية؛ اسمح لميقات بالعمل دون قيود.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(onClick = {
            // Tried in order, each one really started (a resolve check lies under package visibility):
            // the exemption dialog, the optimisation list, then the app's own page. A phone that has none
            // of them gets the path in words instead of a tap with no reaction.
            // The list screen first: it exists on every Android and always opens. The package-specific
            // request dialog goes second because several ROMs have no activity behind it, and a tap that
            // lands on a missing activity looks like a dead button.
            val opened = openFirstSettings(ctx, listOf(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")),
                appDetails(ctx)
            ))
            openHelp = if (opened) null else
                "لم يفتح هذا الهاتف صفحة استثناء البطارية. افتحها يدويًا: الإعدادات ← التطبيقات ← ميقات ← البطارية ← السماح بالعمل في الخلفية."
        }) { Text("فتح إعدادات استثناء البطارية") }
        // Access to the Do Not Disturb list is only offered to apps that declare ACCESS_NOTIFICATION_POLICY;
        // the app is in that list now, so the button leads to a page where «ميقات» can actually be found.
        KeyValue("وضع عدم الإزعاج", if (dndAccess) "مسموح" else "غير مسموح")
        Text(
            if (dndAccess) "ميقات مسموح له بالعمل أثناء عدم الإزعاج، فيصلك صوت الأذان والتذكير حتى وهذا الوضع مفعّل."
            else "يرجى السماح لميقات بالعمل أثناء وضع عدم الإزعاج. ليصلك صوت الأذان والتذكير في وقتهما حتى وهذا الوضع مفعّل. بعد فتح القائمة ستجد «ميقات» فيها؛ فعّله من هناك.",
            style = MaterialTheme.typography.bodySmall,
            color = if (dndAccess) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
        )
        OutlinedButton(onClick = {
            val opened = openFirstSettings(ctx, listOf(
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            ))
            openHelp = if (opened) null else
                "لم يفتح هذا الهاتف صفحة عدم الإزعاج. افتحها يدويًا: الإعدادات ← الصوت ← عدم الإزعاج ← الوصول إلى عدم الإزعاج ← فعّل «ميقات»."
        }) { Text(if (dndAccess) "تغيير إعدادات عدم الإزعاج" else "فتح إعدادات عدم الإزعاج") }
        openHelp?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
        }
    }
}
