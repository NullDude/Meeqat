package com.meeqat.prayer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.meeqat.prayer.R
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SoundStore
import com.meeqat.prayer.data.ThemeMode
import com.meeqat.prayer.domain.AsrMethod
import com.meeqat.prayer.domain.FajrMode
import kotlin.math.roundToInt

/** The app's page in the repository. One place to change it. */
internal const val MEEQAT_GITHUB_URL = "https://github.com/NullDude/Meeqat"

/** The source folder itself, not the repo root: the published repo name carries the capital M. */
internal const val MEEQAT_SOURCE_URL =
    "https://github.com/NullDude/Meeqat/tree/main/app/src/main/java/com/meeqat/prayer"

/**
 * A label on its own line, its link flush underneath, both aligned to the same edge. The label is a string resource
 * so its wording is a one-line change; the Latin words inside the Arabic label are wrapped in bidi isolates, so an
 * RTL paragraph cannot reorder them. The link is selectable and a tap on it opens it; when nothing on the phone can
 * open a link, [onNoBrowser] is called so the dialog can say what happened instead of doing nothing.
 */
@Composable
private fun DeveloperLinkLine(
    label: String,
    url: String,
    ctx: android.content.Context,
    onNoBrowser: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
        SelectionContainer {
            Text(
                url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth().clickable {
                    if (!openDeveloperPage(ctx, url)) onNoBrowser(url)
                }
            )
        }
    }
}

/**
 * Opens a link and says whether anything took it. The intent carries FLAG_ACTIVITY_NEW_TASK when the context is not
 * an Activity, and a chooser is tried if the plain view is refused. A false return is the caller's cue to say so.
 */
private fun openDeveloperPage(ctx: android.content.Context, url: String): Boolean {
    val view = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
    if (ctx !is android.app.Activity) view.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { ctx.startActivity(view) }.isSuccess) return true
    val chooser = android.content.Intent.createChooser(view, null)
    if (ctx !is android.app.Activity) chooser.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { ctx.startActivity(chooser) }.isSuccess
}

/**
 * The fallback when no app on the phone can open a link: put it on the clipboard and say so, rather than leaving the
 * tap looking dead. Returns the line the dialog shows.
 */
private fun copyDeveloperLink(ctx: android.content.Context, url: String): String {
    runCatching {
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Meeqat", url))
    }
    return "لا يوجد متصفح على هذا الجهاز، فتم نسخ الرابط."
}

@Composable
fun SettingsScreen(
    vm: MainViewModel,
    s: AppSettings,
    onBack: () -> Unit,
    onLocation: () -> Unit,
    /** The slim screen that holds the permission state only. */
    onPermissions: () -> Unit,
    /** The screen that holds every sound and alert section, and the per-prayer customisation. */
    onAlerts: () -> Unit,
    onLibrary: () -> Unit = {},
    onFajr: () -> Unit = {},
    onAbout: () -> Unit = {}
) {
    val snack = remember { SnackbarHostState() }
    val msg by vm.message.collectAsState()
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }
    // The notification permission the «الأذونات والتشغيل» card reports. It is read here, once per screen, and read
    // again whenever the screen comes back to the foreground, so the line can never disagree with the system setting.
    val permCtx = androidx.compose.ui.platform.LocalContext.current
    var canPost by remember { mutableStateOf(com.meeqat.prayer.notify.NotificationHelper.canPost(permCtx)) }
    val permOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(permOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                canPost = com.meeqat.prayer.notify.NotificationHelper.canPost(permCtx)
            }
        }
        permOwner.lifecycle.addObserver(observer)
        onDispose { permOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = { MeeqatTopBar("الإعدادات", onBack) },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionCard("الموقع") {
                Text(s.activeLocation.name, style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(onClick = onLocation, modifier = Modifier.fillMaxWidth()) { Text("تغيير الموقع") }
            }
            SectionCard("الأذونات والتشغيل") {
                Text("تفعيل الإشعارات يضمن وصول كل صلاة في وقتها.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (canPost) "الإشعارات: مفعّلة" else "الإشعارات: غير مفعّلة",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (canPost) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = onPermissions, modifier = Modifier.fillMaxWidth()) { Text("فتح صفحة الأذونات") }
            }
            SectionCard("أذان الفجر") {
                Text("يتحكم في أي موعد يصدر عنده الأذان والتنبيه. جدول المواقيت يعرض الفجر والفجر الصادق دائمًا مهما اخترت.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FajrMode.entries.forEach { m ->
                    RadioRow(m.arabicLabel, s.fajrMode == m) { vm.update { it.copy(fajrMode = m) } }
                    if (s.fajrMode == m) Text(m.arabicHelp, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(start = 40.dp))
                }
            }
            run {
                val loc = s.activeLocation
                val today = com.meeqat.prayer.domain.NextPrayer.compute(loc.latitude, loc.longitude, java.time.ZonedDateTime.now(), s.asr).today
                val dg = s.arabicDigits
                SectionCard("تفاصيل الفجر الصادق") {
                    KeyValue("الفجر (زاوية ١٩٫٥°)", com.meeqat.prayer.domain.Formatting.time(today.fajrStandard, s.use24Hour, dg))
                    KeyValue("الشروق المحلي", com.meeqat.prayer.domain.Formatting.time(today.sunrise, s.use24Hour, dg))
                    val angle = kotlin.math.abs(com.meeqat.prayer.domain.SadiqMode.angleBelowHorizon
                        ?: com.meeqat.prayer.domain.SadiqMode.DEFAULT_ANGLE_BELOW_HORIZON)
                    KeyValue("طريقة الحساب", "زاوية " + com.meeqat.prayer.domain.Formatting.digits(
                        String.format(java.util.Locale.US, "%.1f", angle), dg) + "° تحت الأفق")
                    KeyValue("الفجر الصادق", com.meeqat.prayer.domain.Formatting.time(today.fajr, s.use24Hour, dg))
                    OutlinedButton(onClick = onFajr, modifier = Modifier.fillMaxWidth()) { Text("شرح طريقة الحساب") }
                }
            }
            SectionCard("المظهر") {
                Text("وضع التطبيق", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                ThemeMode.entries.forEach { m ->
                    RadioRow(m.arabicLabel, s.theme == m) { vm.update { it.copy(theme = m) } }
                }
            }
            SectionCard("العرض") {
                SwitchRow("نظام 24 ساعة", s.use24Hour) { v -> vm.update { it.copy(use24Hour = v) } }
                SwitchRow("الأرقام العربية (٠١٢٣)", s.arabicDigits) { v -> vm.update { it.copy(arabicDigits = v) } }
                SwitchRow("إظهار العدّاد التنازلي", s.showCountdown) { v -> vm.update { it.copy(showCountdown = v) } }
            }
            SectionCard("حساب العصر") {
                AsrMethod.entries.forEach { m -> RadioRow(m.arabicName, s.asr == m) { vm.update { it.copy(asr = m) } } }
            }
            SectionCard("تخصيص الصوت والتنبيه") {
                OutlinedButton(onClick = onAlerts, modifier = Modifier.fillMaxWidth()) { Text("تخصيص الصوت والتنبيهات") }
            }
            SectionCard {
                OutlinedButton(onClick = onAbout, modifier = Modifier.fillMaxWidth()) { Text("عن التطبيق") }
            }
            // Under the Fajr al-Sadiq details box: one entry to the page that carries the app's own information.
            // The last card on the page: the one action that undoes everything sits below «عن التطبيق», not in the
            // middle of the settings it would erase.
            SectionCard {
                var confirmReset by remember { mutableStateOf(false) }
                Text("يعيد كل شيء لحالته الأولى بما فيه الموقع.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
                OutlinedButton(
                    onClick = { confirmReset = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                ) { Text("إعادة ضبط كل الإعدادات") }
                if (confirmReset) {
                    AlertDialog(
                        onDismissRequest = { confirmReset = false },
                        title = { Text("إعادة ضبط") },
                        text = { Text("سيعود التطبيق لإعداداته الأولى بما فيها الموقع والتنبيهات وملف الأذان المختار.") },
                        confirmButton = { TextButton(onClick = { confirmReset = false; vm.reset() }) { Text("إعادة الضبط") } },
                        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("إلغاء") } }
                    )
                }
            }
            // The quiet line at the foot of the page: no card, no button styling, no icon. It is a full-width tap
            // target as tall as a button, because a bare line of small text inside a scrolling list is easy to miss
            // with a tap that drags a little, and that reads as a tap that does nothing.
            val linkCtx = androidx.compose.ui.platform.LocalContext.current
            var devOpen by remember { mutableStateOf(false) }
            Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { devOpen = true },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.meeqat_about_row),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (devOpen) {
                // The dialog takes the app's own surface, so it is the dark card in dark mode and the ivory one in
                // light mode, never a white sheet over a dark screen.
                var copyNote by remember { mutableStateOf<String?>(null) }
                AlertDialog(
                    onDismissRequest = { devOpen = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                    textContentColor = MaterialTheme.colorScheme.onSurface,
                    text = {
                        Column {
                            Text(stringResource(R.string.meeqat_dev_dialog_body),
                                style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(14.dp))
                            DeveloperLinkLine(stringResource(R.string.meeqat_github_label), MEEQAT_GITHUB_URL, linkCtx) { url ->
                                copyNote = copyDeveloperLink(linkCtx, url)
                            }
                            Spacer(Modifier.height(12.dp))
                            DeveloperLinkLine(stringResource(R.string.meeqat_source_label), MEEQAT_SOURCE_URL, linkCtx) { url ->
                                copyNote = copyDeveloperLink(linkCtx, url)
                            }
                            copyNote?.let {
                                Spacer(Modifier.height(12.dp))
                                Text(it, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { devOpen = false }) { Text(stringResource(R.string.meeqat_ok)) }
                    }
                )
            }
        }
    }
}


/**
 * The sound and alert sections that used to sit on the settings screen. They now live on the screen the
 * «تخصيص الصوت والتنبيهات لكل صلاة على حدة» button opens, unchanged, next to the per-prayer cards.
 */
@Composable
internal fun AdhanSoundSection(vm: MainViewModel, s: AppSettings, onLibrary: () -> Unit) {
            SectionCard("صوت الأذان") {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val pickPhone = rememberPhoneSoundPicker(vm, com.meeqat.prayer.data.SoundKind.ADHAN) { c -> vm.chooseSound(null, c.ref, c.name) }
                DisposableEffect(Unit) { onDispose { AdhanPreview.stop() } }
                Text("هذا القسم مستقل تمامًا عن «أذان الفجر»: هو يحدد الصوت، وذاك يحدد المواعيد. الصوت العام يُستخدم في كل الصلوات ما لم تخصص صوتًا لصلاة معينة.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val name = SoundStore.displayName(ctx, s.adhanUri, s.adhanName)
                val resolved = SoundStore.resolve(ctx, s.adhanUri)
                KeyValue("الصوت العام الحالي", name ?: "لا يوجد")
                if (s.adhanUri != null && resolved == null) {
                    Text("الملف غير موجود على الهاتف (محذوف؟). سيصل الأذان كإشعار عادي حتى  تختار صوتًا آخر.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = onLibrary, modifier = Modifier.fillMaxWidth()) { Text("اختيار صوت الأذان") }
                OutlinedButton(onClick = pickPhone, modifier = Modifier.fillMaxWidth()) { Text("إضافة صوت من الهاتف") }
                if (resolved != null) {
                    val playing = AdhanPreview.playingKey == "general"
                    OutlinedButton(onClick = {
                        if (playing) AdhanPreview.stop()
                        else AdhanPreview.play(ctx, "general", resolved) { vm.message.value = "تعذّر تشغيل الملف. اختر ملفًا آخر." }
                    }, modifier = Modifier.fillMaxWidth()) { Text(if (playing) "أوقف الأذان" else "معاينة الصوت الحالي") }
                }
                // A red text button under the other buttons, with a small gap: it reads as the destructive one
                // without competing with the buttons that actually play or choose a sound.
                if (s.adhanUri != null) {
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { vm.update { it.copy(adhanUri = null, adhanName = null) } },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("إزالة الصوت العام") }
                }
                Text("نوع التنبيه العام", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
                Text("النوع الافتراضي لكل الصلوات وهو المتحكم الوحيد فيه: «إشعار فقط» هنا يعني أن لا أذان يُشغَّل إلا لصلاة خصصتها «أذان كامل». ما خصصته لصلاة بعينها من صفحة «التنبيهات والأذان» يبقى ثابتًا ولا يتأثر بهذا الاختيار.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AlertSound.entries.forEach { snd ->
                    RadioRow(snd.arabicLabel + if (snd == AlertSound.ADHAN && resolved == null) " (اختر صوتًا أولًا)" else "",
                        s.generalAlertSound == snd, enabled = snd != AlertSound.ADHAN || resolved != null) { vm.update { it.copy(generalAlertSound = snd) } }
                }
                // His final word: the title and the switch, nothing under it («وهو هيعرف»).
                SwitchRow("ضبط مستوى صوت الأذان", s.adhanVolumeOn) { v -> vm.update { it.copy(adhanVolumeOn = v) } }
                var vol by remember(s.adhanVolumePercent) { mutableStateOf(s.adhanVolumePercent) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("مستوى الأذان", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("$vol%", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.secondary)
                }
                Slider(
                    value = vol.toFloat(),
                    onValueChange = { v -> vol = v.roundToInt().coerceIn(0, 100) },
                    onValueChangeFinished = { vm.update { it.copy(adhanVolumePercent = vol) } },
                    valueRange = 0f..100f, steps = 19, enabled = s.adhanVolumeOn,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                )
                SwitchRow("إيقاف الأذان بأزرار الصوت", s.stopOnVolumeKey,
                    subtitle = "أثناء تشغيل الأذان فقط: تغيير مستوى الصوت يوقفه. لا يلغي المواقيت ولا الإقامة.") { v -> vm.update { it.copy(stopOnVolumeKey = v) } }
                SwitchRow("إيقاف الأذان بقلب الهاتف على وجهه", s.stopOnFlip,
                    subtitle = "أثناء تشغيل الأذان فقط: وضع الشاشة لأسفل لثانية تقريبًا يوقفه. لا يلغي المواقيت ولا الإقامة.") { v -> vm.update { it.copy(stopOnFlip = v) } }
            }
}

@Composable
internal fun ReminderSection(vm: MainViewModel, s: AppSettings) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var generalSoundPick by remember { mutableStateOf(false) }
            SectionCard("تذكير ما قبل الأذان") {
                // The general reminder: one value and one phrase for every prayer, until a prayer is made custom.
                Text("التذكير العام", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
                GeneralReminderFieldRow(vm, s.generalReminderMinutes, s.arabicDigits)
                Text("يُطبَّق على كل الصلوات ما لم تخصص تذكيرًا لصلاة معينة.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SwitchRow("تشغيل صوت التذكير", s.reminderSoundEnabled,
                    subtitle = "إذا أُغلق يظهر التذكير صامتًا في موعده.") { v -> vm.update { it.copy(reminderSoundEnabled = v) } }
                if (s.reminderSoundEnabled) {
                    val generalSoundName = s.generalReminderSoundId?.let { com.meeqat.prayer.data.ReminderLibrary.byId(it).title }
                        ?: "لكل صلاة جملتها"
                    KeyValue("صوت التذكير العام", generalSoundName)
                    OutlinedButton(onClick = { generalSoundPick = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("اختيار صوت التذكير العام")
                    }
                }
                Text("التذكير يعمل فقط للصلوات التي تنبيهها مفعّل.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val exactOk = remember { runCatching { com.meeqat.prayer.notify.AlarmScheduler(ctx).canScheduleExact() }.getOrDefault(true) }
                if (!exactOk) Text("دقة التوقيت غير مضمونة على هذا الجهاز: صلاحية «المنبهات والتذكيرات» غير ممنوحة للتطبيق. منحها من إعدادات النظام يعيد الدقة.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            // The general phrase: every prayer plays it, or each keeps its own phrase when nothing is chosen here.
            if (generalSoundPick) {
                AlertDialog(
                    onDismissRequest = { generalSoundPick = false },
                    title = { Text("اختيار صوت التذكير العام") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            TextButton(onClick = { vm.setGeneralReminderSound(null); generalSoundPick = false },
                                modifier = Modifier.fillMaxWidth()) {
                                Text("لكل صلاة جملتها (الافتراضي)" + if (s.generalReminderSoundId == null) "  ✓" else "")
                            }
                            com.meeqat.prayer.data.ReminderLibrary.available(ctx).forEach { rs ->
                                TextButton(onClick = { vm.setGeneralReminderSound(rs.id); generalSoundPick = false },
                                    modifier = Modifier.fillMaxWidth()) {
                                    Text(rs.title + if (rs.id == s.generalReminderSoundId) "  ✓" else "")
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { generalSoundPick = false }) { Text("إلغاء") } }
                )
            }
}

@Composable
internal fun StatusNotificationSection(vm: MainViewModel, s: AppSettings) {
            SectionCard("الإشعار الدائم") {
                SwitchRow("إظهار الصلاة القادمة في شريط الإشعارات", s.showStatusNotification,
                    subtitle = "إشعار ثابت بالصلاة القادمة والوقت المتبقي") { v -> vm.update { it.copy(showStatusNotification = v) } }
            }
}
