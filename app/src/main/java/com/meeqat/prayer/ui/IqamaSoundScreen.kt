package com.meeqat.prayer.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.SoundStore
import com.meeqat.prayer.domain.Prayer

/**
 * «إعدادات صوت الإقامة»: one general iqama sound for every prayer, or a sound per prayer.
 *
 * The general box controls the sound that plays while the general mode is on; the six prayer rows keep their own
 * choices and only play while the general mode is off. The row that is not in force is dimmed and disabled rather
 * than hidden, so his own choice for each prayer stays visible and is never silently lost.
 */
@Composable
fun IqamaSoundScreen(
    vm: MainViewModel,
    s: AppSettings,
    onBack: () -> Unit,
    onLibrary: (Prayer?) -> Unit,
) {
    val ctx = LocalContext.current
    Scaffold(topBar = { MeeqatTopBar("إعدادات صوت الإقامة", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionCard {
                SwitchRow("صوت كل صلاة على حدة", s.iqamaGeneralEnabled,
                    subtitle = "عند تشغيله تُشغَّل كل الإقامات بالصوت العام أدناه. عند إيقافه تعود كل صلاة إلى صوتها الخاص المحفوظ.") { vm.setIqamaGeneralEnabled(it) }
                if (s.iqamaGeneralEnabled) {
                    Text(
                        "الصوت العام مفعّل الآن؛ أصوات الصلوات التالية محفوظة كما هي وتُستخدم تلقائيًا عند إيقاف الصوت العام.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                SoundRow(
                    label = SoundStore.displayName(ctx, s.iqamaGeneralSound, null) ?: "الصوت العام",
                    ref = s.iqamaGeneralSound,
                    enabled = s.iqamaGeneralEnabled,
                    onPreview = { preview(ctx, s.iqamaGeneralSound) },
                    onLibrary = { onLibrary(null) },
                )
            }
            for (p in Prayer.alertables) {
                SectionCard(title = p.arabicName) {
                    val ref = s.alertFor(p).iqamaSound
                    SoundRow(
                        label = SoundStore.displayName(ctx, ref, null) ?: p.arabicName,
                        ref = ref,
                        enabled = !s.iqamaGeneralEnabled,
                        onPreview = { preview(ctx, ref) },
                        onLibrary = { onLibrary(p) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SoundRow(
    label: String,
    ref: String,
    enabled: Boolean,
    onPreview: () -> Unit,
    onLibrary: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onPreview, enabled = enabled) { Text("معاينة") }
            OutlinedButton(onClick = onLibrary, enabled = enabled) { Text("المكتبة") }
        }
    }
}

/** Plays the iqama sound he is looking at, so the choice is heard before it is relied on. */
private fun preview(ctx: android.content.Context, ref: String) {
    val uri: Uri = SoundStore.resolve(ctx, ref) ?: return
    AdhanPreview.play(ctx, "iqama_preview:$ref", uri) { }
}
