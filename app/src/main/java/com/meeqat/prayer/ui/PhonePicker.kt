package com.meeqat.prayer.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import com.meeqat.prayer.data.CustomSound
import com.meeqat.prayer.data.SoundKind

/**
 * Returns a launcher for "add a sound from the phone" using the system document picker (no storage permission needed).
 * The file is copied into the app's private library for [kind]; [onAdded] runs after a successful add.
 */
@Composable
fun rememberPhoneSoundPicker(vm: MainViewModel, kind: SoundKind, onAdded: (CustomSound) -> Unit = {}): () -> Unit {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cb = rememberUpdatedState(onAdded)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            vm.addPhoneSound(kind, uri) { cb.value(it) }
        }
    }
    return { launcher.launch(arrayOf("audio/*")) }
}
