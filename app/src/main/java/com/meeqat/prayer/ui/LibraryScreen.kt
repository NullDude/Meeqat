package com.meeqat.prayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.meeqat.prayer.data.AdhanLibrary
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.BundledSound
import com.meeqat.prayer.data.CustomSound
import com.meeqat.prayer.data.IqamaLibrary
import com.meeqat.prayer.data.SoundKind
import com.meeqat.prayer.data.SoundRef
import com.meeqat.prayer.data.SoundStore
import com.meeqat.prayer.domain.Prayer

/**
 * One library screen for both kinds. ADHAN: the bundled reciters (and, for the two Fajr rows, the Fajr recordings
 * first). IQAMA: the bundled iqama sounds.
 * Each entry has a preview button and a select button; phone files added by the user appear at the bottom and
 * the button «إضافة أصواتنا للجهاز» adds to the library of the current kind.
 * [target] null = the general sound (adhan or, for the iqama kind, the general iqama sound), else the prayer being configured.
 */
@Composable
fun LibraryScreen(vm: MainViewModel, s: AppSettings, target: Prayer?, kind: SoundKind = SoundKind.ADHAN, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    val msg by vm.message.collectAsState()
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }
    val ver by vm.customVersion.collectAsState()
    DisposableEffect(Unit) { onDispose { AdhanPreview.stop() } }
    var confirm by remember { mutableStateOf<CustomSound?>(null) }
    val isIqama = kind == SoundKind.IQAMA
    val currentRef = if (isIqama) (target?.let { s.alertFor(it).iqamaSound } ?: s.iqamaGeneralSound) else if (target == null) s.adhanUri else s.alertFor(target).audioUri
    val custom = remember(ver) { SoundStore.customSounds(ctx, kind) }
    val pick = rememberPhoneSoundPicker(vm, kind)
    val title = (if (isIqama) "أصوات الإقامة" else "مكتبة المؤذنين") + (target?.let { ": ${it.arabicName}" } ?: if (isIqama) ": الصوت العام" else "")

    fun choose(ref: String, name: String) {
        AdhanPreview.stop()
        if (isIqama) { if (target == null) vm.setIqamaGeneralSound(ref) else vm.setIqamaSound(target, ref) } else vm.chooseSound(target, ref, name)
        vm.message.value = "تم اختيار: $name"
        onBack()
    }

    @Composable
    fun Entry(key: String, name: String, sub: String, ref: String, onDelete: (() -> Unit)?) {
        val selected = currentRef == ref
        val uri = SoundStore.resolve(ctx, ref)
        SectionCard(name) {
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (selected) Text("هذا هو الصوت المختار حاليًا", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val playing = AdhanPreview.playingKey == key
                OutlinedButton(onClick = {
                    if (playing) AdhanPreview.stop()
                    else if (uri == null) vm.message.value = "الصوت غير موجود"
                    else AdhanPreview.play(ctx, key, uri) { vm.message.value = "تعذّر تشغيل الملف." }
                }) { Text(if (playing) "إيقاف" else "معاينة") }
                if (onDelete != null) OutlinedButton(onClick = onDelete) { Text("حذف من المكتبة") }
            }
            Button(onClick = { choose(ref, name) }, enabled = !selected && uri != null,
                modifier = Modifier.fillMaxWidth()) { Text(if (selected) "مختار" else "اختيار الصوت") }
        }
    }

    Scaffold(
        topBar = { MeeqatTopBar(title, onBack) },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionCard {
                Text(
                    when {
                        isIqama && target == null -> "اختر الصوت العام للإقامة الذي تستخدمه كل الصلوات."
                        isIqama -> "اختر صوت إقامة صلاة ${target!!.arabicName}"
                        target == null -> "اختر الصوت العام الذي يستخدمه ميقات لكل الصلوات (ما لم تحدد صوتًا خاصًا لصلاة معينة)."
                        else -> "اختر صوتًا خاصًا بصلاة ${target.arabicName} فقط."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    if (isIqama) "الأصوات داخل التطبيق وتعمل دون إنترنت." else
                        "كل التسجيلات داخل التطبيق نفسه وتعمل دون إنترنت ولا تحتاج تنزيلًا. أسماء المؤذنين كما هي في المكتبة، ومن كان له أكثر من تسجيل مُيّز برقم.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // The two Fajr rows offer the recordings that carry «الصلاة خير من النوم» first. The general adhan sound
            // is the ordinary list, because it is not tied to one prayer.
            val bundled: List<BundledSound> = if (isIqama) IqamaLibrary.all
                else target?.let { AdhanLibrary.forPrayer(it) } ?: AdhanLibrary.all
            bundled.forEach { b -> Entry(b.id, b.nameAr, b.note, SoundRef.lib(b.id), null) }
            if (custom.isNotEmpty()) {
                Text("أصواتي من الهاتف", style = MaterialTheme.typography.titleMedium)
                custom.forEach { c -> Entry(c.ref, c.name, "ملف أضفته من الهاتف (${c.ext.uppercase()})", c.ref) { confirm = c } }
            }
            Button(onClick = pick, modifier = Modifier.fillMaxWidth()) { Text("إضافة أصواتنا للجهاز") }
        }
    }
    confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("حذف الصوت من المكتبة؟") },
            text = { Text("سيُحذف ${c.name} من مكتبة التطبيق فقط (الملف الأصلي على هاتفك لا يتأثر). إن كان مستخدمًا في أي تنبيه فسيعود ذلك الإعداد تلقائيًا إلى صوته الافتراضي (الإقامة إلى نغمة العصفور).") },
            confirmButton = { TextButton(onClick = { vm.deleteCustom(c); confirm = null }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("إلغاء") } }
        )
    }
}
