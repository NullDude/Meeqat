package com.meeqat.prayer.ui

import kotlinx.coroutines.launch
import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SoundStore
import com.meeqat.prayer.data.SoundKind
import com.meeqat.prayer.data.IqamaWait
import com.meeqat.prayer.domain.AlertEvent
import com.meeqat.prayer.domain.Formatting
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import com.meeqat.prayer.notify.AdhanService
import com.meeqat.prayer.notify.AlarmScheduler
import com.meeqat.prayer.notify.NotificationHelper
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    vm: MainViewModel,
    s: AppSettings,
    onBack: () -> Unit,
    onLibrary: (Prayer) -> Unit = {},
    onIqamaSound: () -> Unit = {},
    /** The general adhan sound library (no prayer): the moved «صوت الأذان» section opens it. */
    onGeneralLibrary: () -> Unit = {},
    /** True: this screen is the slim one that shows the permission state and nothing else. */
    permissionsOnly: Boolean = false
) {
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    val msg by vm.message.collectAsState()
    // Messages on this screen (including the iqama over-30 rejection) disappear by themselves after ~2.5 s.
    LaunchedEffect(msg) {
        msg?.let { m ->
            kotlinx.coroutines.coroutineScope {
                val job = this.launch { snack.showSnackbar(m, duration = androidx.compose.material3.SnackbarDuration.Indefinite) }
                kotlinx.coroutines.delay(2500)
                snack.currentSnackbarData?.dismiss()
                job.join()
            }
            vm.message.value = null
        }
    }
    var canPost by remember { mutableStateOf(NotificationHelper.canPost(ctx)) }
    // Set when this phone has no settings screen for a button: he gets the path in words instead of a dead tap.
    var openHelp by remember { mutableStateOf<String?>(null) }
    // Which prayer's reminder sound is being changed, if any (v31's «تغيير صوت تذكير <الصلاة>»).
    var reminderPickFor by remember { mutableStateOf<Prayer?>(null) }
    // Read on every resume: the user leaves the app to grant it and must see «مسموح» the moment he is back.
    var dndAccess by remember { mutableStateOf(NotificationHelper.dndAccess(ctx)) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                dndAccess = NotificationHelper.dndAccess(ctx)
                canPost = NotificationHelper.canPost(ctx)
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    DisposableEffect(Unit) { onDispose { AdhanPreview.stop() } }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canPost = NotificationHelper.canPost(ctx) || it }
    val exactOk = AlarmScheduler(ctx).canScheduleExact()

    Scaffold(topBar = { MeeqatTopBar(if (permissionsOnly) "حالة الأذونات" else "تخصيص الصوت والتنبيه", if (permissionsOnly) onBack else null,
        titleStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp)) }, snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            run {
                val nmgr = ctx.getSystemService(android.app.NotificationManager::class.java)
                val chImp = if (Build.VERSION.SDK_INT >= 26) nmgr.getNotificationChannel(NotificationHelper.CH_SOUND)?.importance else null
                if (!nmgr.areNotificationsEnabled() || chImp == android.app.NotificationManager.IMPORTANCE_NONE) {
                    Text("تنبيه: الإشعارات أو قناة «تنبيهات الصلاة» مغلقة في إعدادات الهاتف، فلن يظهر أي تنبيه ولا يصدر صوتًا. افتح إعدادات التطبيق وفعّلها.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else if (chImp != null && chImp < android.app.NotificationManager.IMPORTANCE_DEFAULT) {
                    Text("تنبيه: قناة «تنبيهات الصلاة» مضبوطة على أهمية منخفضة في الهاتف، وقد تصل بلا صوت.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                // A reminder plays through a channel of its own (reminder_v2_…), so a muted reminder channel silences
                // it even while the prayer channel is fine. Checked only for prayers that will really remind with a
                // sound today, so the line never appears for a reminder that is off or set to stay silent.
                val reminderChannelQuiet = Prayer.alertables.any { p ->
                    val minutes = s.reminderMinutesFor(p)
                    val sound = s.reminderSoundFor(p)
                    if (minutes <= 0 || !s.alertActive(p) || sound == null) false
                    else {
                        val id = NotificationHelper.reminderChannel(ctx, sound)
                        val imp = nmgr.getNotificationChannel(id)?.importance
                        imp == android.app.NotificationManager.IMPORTANCE_NONE ||
                            (imp != null && imp < android.app.NotificationManager.IMPORTANCE_DEFAULT)
                    }
                }
                if (reminderChannelQuiet) {
                    Text("قناة تذكيرات الصلاة مغلقة أو منخفضة الأهمية في إعدادات الهاتف، وقد يصل التذكير بلا صوت.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            // The sound, reminder and permanent-notification sections v31 keeps on this screen, behind
            // «تخصيص الصوت والتنبيهات» on settings. They are not on the settings screen itself.
            AdhanSoundSection(vm, s, onLibrary = onGeneralLibrary)
            ReminderSection(vm, s)
            IqamaSection(vm, s, onIqamaSound)
            StatusNotificationSection(vm, s)


            // v31 puts these two lines together, right above the per-prayer cards, both centred.
            Text("تخصيص الصوت والتنبيهات لكل صلاة على حدة",
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Text("تنبيه: إذا فات موعد التنبيه بأكثر من ١٠ دقائق فلن يُشغَّل متأخرًا.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Prayer.alertables.forEach { p ->
                val a = s.alertFor(p)
                val hasAudio = SoundStore.resolve(ctx, s.audioUriFor(p)) != null
                val isFajr = p == Prayer.FAJR || p == Prayer.FAJR_STANDARD
                SectionCard(p.arabicName) {
                    if (isFajr && !s.fajrMode.includes(p)) {
                        Text("متوقف حاليًا بسبب وضع «أذان الفجر» (${s.fajrMode.arabicLabel})",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    // No string here is mine: every label is either v31's own text or a sound name the app holds.
                    val own = a.audioUri != null
                    val currentName = if (own) SoundStore.displayName(ctx, a.audioUri, a.audioName)
                                      else SoundStore.displayName(ctx, s.adhanUri, s.adhanName)
                    if (hasAudio.not() && s.audioUriFor(p) != null) {
                        Text("الملف غير موجود، سيصل كإشعار عادي.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    // v31's card, in its order: إعدادات الأذان, تنبيه <الصلاة>, تذكير قبل الصلاة, صوت التذكير,
                    // نوع التنبيه, المؤذن (الصوت العام), إقامة الصلاة.
                    Text("إعدادات الأذان", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
                    SwitchRow("تنبيه ${p.arabicName}", a.enabled) { v -> vm.setAlertEnabled(p, v) }
                    ReminderFieldRow(vm, p, a.reminderMinutes, s.arabicDigits)
                    // Which value this prayer really follows, said in words, and the way back to the general one.
                    if (!a.reminderIsCustom) {
                        val generalMinutes = s.reminderMinutesFor(p)
                        Text(
                            if (generalMinutes > 0)
                                "يتبع التذكير العام حاليًا (${Formatting.digits(generalMinutes.toString(), s.arabicDigits)} دقيقة)"
                            else "يتبع التذكير العام حاليًا (متوقف)",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        OutlinedButton(onClick = { vm.useGeneralReminder(p) }) { Text("استخدم التذكير العام") }
                    }
                    val effectiveReminderSound = s.reminderSoundFor(p)
                    KeyValue("صوت التذكير",
                        if (effectiveReminderSound == null) "متوقف"
                        else com.meeqat.prayer.data.ReminderLibrary.byId(effectiveReminderSound).title)
                    OutlinedButton(onClick = { reminderPickFor = p }, modifier = Modifier.fillMaxWidth()) {
                        Text("تغيير صوت تذكير ${p.arabicName}")
                    }
                    if (a.reminderSoundId != null) {
                        OutlinedButton(onClick = { vm.useGeneralReminderSound(p) }, modifier = Modifier.fillMaxWidth()) {
                            Text("استخدم الصوت العام")
                        }
                    }
                    Text("نوع التنبيه", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
                    Text("يتبع النوع العام حاليًا. اختيار نوع هنا يجعله مخصصًا لهذه الصلاة ولا يتأثر بعدها بتغيير النوع العام.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AlertSound.entries.forEach { snd ->
                        RadioRow(snd.arabicLabel + if (snd == AlertSound.ADHAN && !hasAudio) " (اختر صوتًا أولًا)" else "",
                            s.alertSoundFor(p) == snd, enabled = snd != AlertSound.ADHAN || hasAudio) { vm.setAlertSound(p, snd) }
                    }
                    KeyValue("المؤذن (الصوت العام)", currentName ?: "لا يوجد")
                    SoundDropdown("اختيار المؤذن", SoundKind.ADHAN, ctx, a.audioUri, vm, prayer = p) { ref, name -> vm.chooseSound(p, ref, name) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val key = "prayer_${p.name}"
                        val playing = AdhanPreview.playingKey == key
                        if (hasAudio) OutlinedButton(onClick = {
                            if (playing) AdhanPreview.stop()
                            else AdhanPreview.play(ctx, key, SoundStore.resolve(ctx, s.audioUriFor(p))!!) { vm.message.value = "تعذّر تشغيل الملف." }
                        }) { Text(if (playing) "أوقف الأذان" else "معاينة") }
                        if (own) OutlinedButton(onClick = { vm.useGeneralSound(p) }) { Text("استخدم الصوت العام") }
                    }
                    OutlinedButton(onClick = { onLibrary(p) }) { Text("مكتبة المؤذنين الكاملة") }
                    // «إقامة الصلاة» and «تشغيل الإقامة» are both v31 strings, so this block keeps its heading and switch.
                    Text("إقامة الصلاة", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
                    if (!a.iqamaIsCustom) {
                        // Following the general iqama: said in words, with the way to make this prayer its own.
                        Text(
                            if (s.iqamaEnabledFor(p))
                                "تتبع الإقامة العامة: ${Formatting.digits(s.iqamaWaitFor(p).toString(), s.arabicDigits)} دقيقة"
                            else "تتبع الإقامة العامة: متوقفة",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = { vm.setIqamaEnabled(p, true) }, modifier = Modifier.fillMaxWidth()) {
                            Text("تخصيص الإقامة لهذه الصلاة")
                        }
                    } else {
                        SwitchRow("تشغيل الإقامة", a.iqamaEnabled) { v -> vm.setIqamaEnabled(p, v) }
                        if (a.iqamaEnabled) {
                            OutlinedButton(onClick = onIqamaSound, modifier = Modifier.fillMaxWidth()) { Text("إعدادات صوت الإقامة") }
                            IqamaWaitField(vm, p, a.iqamaWaitMinutes, s.arabicDigits)
                        }
                        OutlinedButton(onClick = { vm.useGeneralIqama(p) }) { Text("استخدم الإقامة العامة") }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    val now = Instant.now()
                    NotificationHelper.post(
                        ctx, AlertEvent(Prayer.DHUHR, true, 5, now, now.plusSeconds(300), AlertSound.NOTIFICATION),
                        PrayerCalculator.CAIRO, s.use24Hour, s.arabicDigits, manualTest = true
                    )
                    vm.message.value = if (canPost) "أُرسل إشعار تجريبي" else "الإشعارات غير مسموحة"
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("إرسال إشعار تجريبي الآن") }
        }
    }

    // v31's «تغيير صوت تذكير <الصلاة>»: the bundled reminder phrases, with the current one ticked.
    reminderPickFor?.let { p ->
        val cur = s.alertFor(p).reminderSoundId ?: com.meeqat.prayer.data.ReminderLibrary.defaultFor(p)
        AlertDialog(
            onDismissRequest = { reminderPickFor = null },
            title = { Text("تغيير صوت تذكير ${p.arabicName}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    com.meeqat.prayer.data.ReminderLibrary.available(ctx).forEach { rs ->
                        TextButton(onClick = { vm.setPrayerReminderSound(p, rs.id); reminderPickFor = null },
                            modifier = Modifier.fillMaxWidth()) {
                            Text(rs.title + if (rs.id == cur) "  ✓" else "")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { reminderPickFor = null }) { Text("إلغاء") } }
        )
    }
}
@Composable
private fun SoundDropdown(label: String, kind: SoundKind, ctx: android.content.Context, currentRef: String?, vm: MainViewModel, prayer: Prayer? = null, onPick: (String, String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val ver by vm.customVersion.collectAsState()
    val bundled = if (kind == SoundKind.ADHAN)
        (prayer?.let { com.meeqat.prayer.data.AdhanLibrary.forPrayer(it) } ?: com.meeqat.prayer.data.AdhanLibrary.all)
    else com.meeqat.prayer.data.IqamaLibrary.all
    val custom = remember(ver) { SoundStore.customSounds(ctx, kind) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text(label) }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            bundled.forEach { b ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(b.nameAr + if (currentRef == com.meeqat.prayer.data.SoundRef.lib(b.id)) "  ✓" else "") },
                    onClick = { open = false; onPick(com.meeqat.prayer.data.SoundRef.lib(b.id), b.nameAr) })
            }
            custom.forEach { c ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(c.name + if (currentRef == c.ref) "  ✓" else "") },
                    onClick = { open = false; onPick(c.ref, c.name) })
            }
        }
    }
}


/** Pre-prayer reminder entry: label, a free minutes box, «تأكيد» and «إيقاف» on one compact row.
 *  Saved values (including the old 5/10/15/30 presets) show in the box; only validated values
 *  (1..[ReminderWait.MAX]) are stored, so every previously saved value keeps working. */
@Composable
internal fun ReminderFieldRow(vm: MainViewModel, p: Prayer, saved: Int, arabicDigits: Boolean) {
    var text by remember(p, saved) { mutableStateOf(if (saved > 0) saved.toString() else "") }
    var error by remember(p, saved) { mutableStateOf<String?>(null) }
    // v31's shape: the label, then ONE row holding the grey «إيقاف» pill, the minutes field, and the round gold «تأكيد».
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("تذكير قبل الصلاة", style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.Button(
                onClick = {
                    text = ""
                    error = null
                    // «إيقاف» is this prayer's own choice: off for it, whatever the general reminder says.
                    vm.update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(reminderMinutes = 0, reminderIsCustom = true))) }
                },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) { Text("إيقاف") }
            androidx.compose.material3.OutlinedTextField(
                value = text, onValueChange = { text = it; error = null },
                singleLine = true, isError = error != null,
                placeholder = { Text("دقائق", style = MaterialTheme.typography.bodyMedium, maxLines = 1) },
                textStyle = MaterialTheme.typography.bodyMedium,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            androidx.compose.material3.Button(
                onClick = {
                    when (val r = com.meeqat.prayer.data.ReminderWait.parse(text)) {
                        is com.meeqat.prayer.data.ReminderWait.Parsed.Ok -> {
                            vm.update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(reminderMinutes = r.minutes, reminderIsCustom = true))) }
                            error = null
                            vm.message.value = "تم حفظ التذكير: ${Formatting.digits(r.minutes.toString(), arabicDigits)} دقيقة قبل الصلاة"
                        }
                        is com.meeqat.prayer.data.ReminderWait.Parsed.Bad -> { error = r.message; vm.message.value = r.message }
                    }
                },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                modifier = Modifier.size(64.dp),
                shape = androidx.compose.foundation.shape.CircleShape,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) { Text("تأكيد", style = MaterialTheme.typography.bodySmall) }
        }
        if (error != null) {
            Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/**
 * The general reminder's minutes: the same shape as a prayer's [ReminderFieldRow] (the grey «إيقاف» pill, the minutes
 * field, the round «تأكيد»), writing the one general value every prayer follows until it is made custom.
 */
/** The general iqama: one switch and one wait for every prayer, until a prayer is made custom. */
@Composable
internal fun IqamaSection(vm: MainViewModel, s: AppSettings, onIqamaSound: () -> Unit) {
    SectionCard("إقامة الصلاة") {
        SwitchRow("تشغيل الإقامة لكل الصلوات", s.generalIqamaEnabled) { v -> vm.setGeneralIqamaEnabled(v) }
        Text(
            "تُطبَّق على كل الصلوات ما لم تخصص إقامة لصلاة معينة. الإقامة تبدأ بعد انتهاء الأذان بمدة الانتظار.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        GeneralIqamaFieldRow(vm, s.generalIqamaWaitMinutes, s.arabicDigits, enabled = s.generalIqamaEnabled)
        OutlinedButton(onClick = onIqamaSound, modifier = Modifier.fillMaxWidth()) { Text("إعدادات صوت الإقامة") }
    }
}

/** The general wait after the adhan: the same rules and messages as a prayer's own field. */
@Composable
internal fun GeneralIqamaFieldRow(vm: MainViewModel, saved: Int, arabicDigits: Boolean, enabled: Boolean) {
    // Never blank on a fresh install: the field shows the value the app will actually use, so a switch that is on
    // means something without him having to type and confirm first.
    val shown = if (saved in 1..com.meeqat.prayer.data.IqamaWait.USER_MAX) saved else com.meeqat.prayer.data.IqamaWait.DEFAULT
    var text by remember(saved) { mutableStateOf(shown.toString()) }
    var error by remember(saved) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("مدة الانتظار بعد الأذان (بالدقائق)", style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.OutlinedTextField(
                value = text, onValueChange = { text = it; error = null },
                singleLine = true, isError = error != null, enabled = enabled,
                placeholder = { Text("دقائق", style = MaterialTheme.typography.bodyMedium, maxLines = 1) },
                textStyle = MaterialTheme.typography.bodyMedium,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            androidx.compose.material3.Button(
                onClick = {
                    when (val r = com.meeqat.prayer.data.IqamaWait.parse(text)) {
                        is com.meeqat.prayer.data.IqamaWait.Parsed.Ok -> {
                            vm.setGeneralIqamaWait(r.minutes)
                            error = null
                            vm.message.value = "تم حفظ مدة الإقامة العامة: ${Formatting.digits(r.minutes.toString(), arabicDigits)} دقيقة"
                        }
                        is com.meeqat.prayer.data.IqamaWait.Parsed.Bad -> {
                            if (r.transient) error = null else error = r.message
                            vm.message.value = r.message
                        }
                    }
                },
                enabled = enabled,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
            ) { Text("تأكيد") }
        }
        if (error != null) Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun GeneralReminderFieldRow(vm: MainViewModel, saved: Int, arabicDigits: Boolean) {
    // Same rule as the iqama wait: a fresh install shows the reminder lead it will really use, ten minutes.
    var text by remember(saved) {
        mutableStateOf(if (saved in 1..com.meeqat.prayer.data.ReminderWait.MAX) saved.toString()
                        else com.meeqat.prayer.data.ReminderWait.DEFAULT.toString())
    }
    var error by remember(saved) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("تذكير قبل كل الصلوات", style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.Button(
                onClick = {
                    text = ""
                    error = null
                    vm.setGeneralReminderMinutes(0)
                },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) { Text("إيقاف") }
            androidx.compose.material3.OutlinedTextField(
                value = text, onValueChange = { text = it; error = null },
                singleLine = true, isError = error != null,
                placeholder = { Text("دقائق", style = MaterialTheme.typography.bodyMedium, maxLines = 1) },
                textStyle = MaterialTheme.typography.bodyMedium,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            androidx.compose.material3.Button(
                onClick = {
                    when (val r = com.meeqat.prayer.data.ReminderWait.parse(text)) {
                        is com.meeqat.prayer.data.ReminderWait.Parsed.Ok -> {
                            vm.setGeneralReminderMinutes(r.minutes)
                            error = null
                            vm.message.value = "تم حفظ التذكير العام: ${Formatting.digits(r.minutes.toString(), arabicDigits)} دقيقة قبل الصلاة"
                        }
                        is com.meeqat.prayer.data.ReminderWait.Parsed.Bad -> { error = r.message; vm.message.value = r.message }
                    }
                },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                modifier = Modifier.size(64.dp),
                shape = androidx.compose.foundation.shape.CircleShape,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) { Text("تأكيد", style = MaterialTheme.typography.bodySmall) }
        }
        if (error != null) {
            Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun IqamaWaitField(vm: MainViewModel, p: Prayer, saved: Int, arabicDigits: Boolean) {
    var text by remember(p, saved) { mutableStateOf(saved.toString()) }
    var error by remember(p, saved) { mutableStateOf<String?>(null) }
    androidx.compose.material3.OutlinedTextField(
        value = text, onValueChange = { text = it; error = null },
        label = { Text("مدة الانتظار بعد الأذان (بالدقائق)") },
        singleLine = true, isError = error != null,
        supportingText = { Text(error ?: "اكتب أي عدد صحيح موجب (حتى ٣٠ دقيقة). مع الأذان الكامل تبدأ المدة بعد انتهاء التسجيل، وفي غير ذلك من وقت الصلاة. المحفوظ حاليًا: ${Formatting.digits(saved.toString(), arabicDigits)} دقيقة.") },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
    Button(onClick = {
        when (val r = IqamaWait.parse(text)) {
            is IqamaWait.Parsed.Ok -> { vm.setIqamaWait(p, r.minutes); error = null; vm.message.value = "تم حفظ مدة الانتظار: ${Formatting.digits(r.minutes.toString(), arabicDigits)} دقيقة" }
            is IqamaWait.Parsed.Bad -> {
                // Transient rejections (e.g. over 30 minutes) surface only as a short snackbar.
                if (r.transient) error = null else error = r.message
                vm.message.value = r.message
            }
        }
    }) { Text("حفظ المدة") }
}

/** The best background-run settings screen this phone actually has: a known vendor autostart /
 *  background-power manager first, else Android's battery-exemption dialog. Finally the app's own
 *  settings page, so the result is never null and the button is never a no-op. */
/**
 * Starts the first of [candidates] this phone really has and returns true, so no button on this screen can be a tap
 * with no reaction. `resolveActivity` is deliberately not trusted: under package visibility it reports null for a
 * screen that exists, and a vendor screen that does exist still cannot be started on every ROM. Starting and catching
 * is the only honest test.
 */
internal fun openFirstSettings(ctx: android.content.Context, candidates: List<Intent>): Boolean {
    for (i in candidates) {
        val ok = runCatching {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            true
        }.getOrDefault(false)
        com.meeqat.prayer.notify.DiagLog.add(ctx, "settings_open", "target=" + (i.component?.flattenToShortString() ?: i.action) + " ok=$ok")
        if (ok) return true
    }
    return false
}

internal fun appDetails(ctx: android.content.Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))

internal fun backgroundRunIntent(ctx: android.content.Context): Intent {
    val vendors = listOf(
        android.content.ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
        android.content.ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
        android.content.ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
        android.content.ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        android.content.ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
        android.content.ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
        android.content.ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
        android.content.ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        android.content.ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
        android.content.ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
        android.content.ComponentName("com.asus.mobilemanager", "com.asus.mobilemanager.MainActivity")
    )
    for (c in vendors) {
        val i = Intent().setComponent(c)
        try { if (ctx.packageManager.resolveActivity(i, 0) != null) return i } catch (_: Exception) { }
    }
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
    try { if (ctx.packageManager.resolveActivity(direct, 0) != null) return direct } catch (_: Exception) { }
    return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
}
