package com.meeqat.prayer.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.meeqat.prayer.notify.PermissionChain
import com.meeqat.prayer.notify.PermissionStep

/**
 * The first-run permissions as a full screen, not a dialog floating over the home screen.
 *
 * One permission at a time, in a fixed order, each with its own state: a permission already granted is skipped for
 * good, and a permission put off is the only one that comes back. The counter of app opens lives in
 * [PermissionChain] on disk, so a restart does not bring back what he has already put off.
 *
 * @param onFinished called when nothing is owed any more, or when he leaves the page with nothing left to ask.
 */
@Composable
fun PermissionPage(onFinished: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var help by remember { mutableStateOf<String?>(null) }
    val step = remember(tick) { PermissionChain.nextDue(ctx) }
    if (step == null) {
        onFinished()
        return
    }
    // The chain is always the same three permissions, so the row always shows three dots and the counter is the place
    // of the step being asked among those three. A permission already granted keeps its dot, filled, so the row and the
    // counter never disagree.
    val total = PermissionStep.values().size
    val pos = step.ordinal + 1

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (Build.VERSION.SDK_INT >= 31 && !com.meeqat.prayer.notify.AlarmScheduler(ctx).canScheduleExact()) {
            runCatching {
                ctx.startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        android.net.Uri.parse("package:${ctx.packageName}")
                    )
                )
            }
        }
        tick++
    }

    // Coming back from a settings screen: ask the system, do not assume. Granted moves to the next step, not granted
    // stays exactly here (before this the page advanced on any return, granted or not).
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                // staying is silent: the page simply does not move until the system reports the permission granted
                if (PermissionChain.isGranted(ctx, step)) tick++
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun grant() {
        help = null
        when (step) {
            PermissionStep.NOTIFICATIONS ->
                if (Build.VERSION.SDK_INT >= 33 && !com.meeqat.prayer.notify.NotificationHelper.canPost(ctx)) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    val opened = PermissionChain.openSettingsFor(ctx, step)
                    if (!opened) help = "لم يفتح هذا الهاتف صفحة الإشعارات. افتحها من الإعدادات ← التطبيقات ← ميقات ← الإشعارات."
                    tick++
                }
            else -> {
                val opened = PermissionChain.openSettingsFor(ctx, step)
                if (!opened) help = "لم يفتح هذا الهاتف الصفحة المطلوبة. افتحها من إعدادات النظام."
                tick++
            }
        }
    }

    fun later() {
        help = null
        // Only this permission is put off. The rest stay due and are asked on their own.
        PermissionChain.defer(ctx, step)
        tick++
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                listOf(
                    MaterialTheme.colorScheme.background,
                    MaterialTheme.colorScheme.surfaceVariant
                )
            )
        )
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 26.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier.size(84.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("ميقات", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(26.dp))
            Text(
                "قبل أن نبدأ",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            // The line follows how many permissions are really still owed, not a fixed four.
            Text(
                when (total) {
                    1 -> "خطوة واحدة سريعة ليصلك الأذان في وقته، ويمكنك تأجيلها وحدها."
                    2 -> "خطوتان سريعتان ليصلك الأذان في وقته، ويمكنك تأجيل أي واحدة منهما وحدها."
                    3 -> "ثلاث خطوات سريعة ليصلك الأذان في وقته، ويمكنك تأجيل أي واحدة منها وحدها."
                    else -> "أربع خطوات سريعة ليصلك الأذان في وقته، ويمكنك تأجيل أي واحدة منها وحدها."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))

            // One dot per permission, in the order the chain asks them (the first is on the right, the layout is RTL).
            // The step being asked is the bigger gold dot; a granted permission is a solid dot in one fixed colour;
            // everything else is a small dim dot of the same size, so no dot carries a colour or size with no meaning.
            // His own build: a permission already granted keeps a dot in #1E6A96, a lighter blue of its own in his
            // palette rather than the accent (page 2 and 3 of 3 both show it on the first dot), the one being asked
            // is gold, the rest are pale.
            val grantedDot = com.meeqat.prayer.ui.theme.MeeqatColors.DotGranted
            val currentDot = com.meeqat.prayer.ui.theme.MeeqatColors.Gold
            val pendingDot = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PermissionStep.values().forEachIndexed { i, s ->
                    val current = s == step
                    val granted = PermissionChain.isGranted(ctx, s)
                    Box(
                        Modifier
                            .size(if (current) 16.dp else 10.dp)
                            .testTag("perm_dot_$i")
                            .background(
                                when {
                                    current -> currentDot
                                    granted -> grantedDot
                                    else -> pendingDot
                                },
                                CircleShape
                            )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "$pos من $total",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(26.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp))
                    .padding(20.dp)
            ) {
                Text(
                    step.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    step.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(18.dp))
                Button(onClick = { grant() }, modifier = Modifier.fillMaxWidth()) {
                    Text(step.action)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { later() }, modifier = Modifier.fillMaxWidth()) {
                    Text("لاحقًا")
                }
            }

            help?.let {
                Spacer(Modifier.height(14.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(22.dp))
            Text(
                "يمكنك الوصول إلى كل هذه الأذونات لاحقًا من شاشة «التنبيهات والإشعارات» في الإعدادات.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
