package com.meeqat.prayer.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.os.Handler
import android.os.Looper

/** One preview at a time. Never used for the real alert, which has its own player in AdhanService. */
object AdhanPreview {
    var playingKey by mutableStateOf<String?>(null)
        private set
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private const val STREAM_LIMIT_MS = 20_000L

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        val mp = player
        player = null
        playingKey = null
        if (mp != null) {
            // Each step on its own, and the reference dropped first: a player that throws on stop must still be
            // released, or the sound keeps playing with nothing left holding it and no button can silence it.
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
    }

    /** For tests: whether a preview is really playing right now. */
    internal fun playing(): Boolean = player?.let { runCatching { it.isPlaying }.getOrDefault(false) } ?: false

    /** Plays [uri] (a local file or content Uri, or an https URL which is streamed and cut after 20 s). Returns false on failure. */
    fun play(ctx: Context, key: String, uri: Uri, onFail: () -> Unit) {
        stop()
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            mp.setDataSource(ctx, uri)
            mp.setOnCompletionListener { stop() }
            mp.setOnErrorListener { _, _, _ -> stop(); onFail(); true }
            player = mp; playingKey = key
            mp.prepare(); mp.start()
        } catch (t: Exception) {
            runCatching { mp.release() }
            player = null; playingKey = null
            onFail()
        }
    }
}
