package com.meeqat.prayer.notify

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * The audio focus the adhan asks for, ported from the shipped app (`Z1.C0745e` with `Z1.C0746f` and `Z1.u`).
 *
 * The adhan asks for transient focus on the alarm stream. When something else needs to be heard:
 *  - another app ducking it lowers the adhan to a fifth of its level, and the level comes back after;
 *  - a phone call pauses the adhan, and it resumes when the call ends;
 *  - a pause longer than three minutes stops the adhan instead of leaving it silent;
 *  - losing focus for good stops it.
 *
 * Nothing here changes a saved setting, and a phone that refuses the request changes nothing at all: the adhan plays
 * exactly as it would without this.
 */
enum class FocusAction { NONE, DUCK, UNDUCK, PAUSE, RESUME, STOP }

/** The mapping from a system focus change to what the adhan should do, kept pure so it can be tested. */
object AudioFocusRule {

    /** What the adhan has already done, so a gain knows whether to resume or to undo a duck. */
    class State {
        var paused = false
        var ducked = false
    }

    fun actionFor(change: Int, state: State): FocusAction = when (change) {
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
            state.ducked = true
            FocusAction.DUCK
        }
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
            state.paused = true
            FocusAction.PAUSE
        }
        AudioManager.AUDIOFOCUS_LOSS -> {
            state.paused = false
            state.ducked = false
            FocusAction.STOP
        }
        AudioManager.AUDIOFOCUS_GAIN -> {
            if (state.paused) {
                state.paused = false
                FocusAction.RESUME
            } else if (state.ducked) {
                state.ducked = false
                FocusAction.UNDUCK
            } else {
                FocusAction.NONE
            }
        }
        else -> FocusAction.NONE
    }

    fun reset(state: State) {
        state.paused = false
        state.ducked = false
    }
}

/** Asks for the focus, reports every change, and gives it back when the adhan ends. */
class AdhanAudioFocus(private val context: Context, private val onAction: (FocusAction) -> Unit) {

    private val app = context.applicationContext
    private val am: AudioManager? = app.getSystemService(AudioManager::class.java)
    private val state = AudioFocusRule.State()
    private val handler = Handler(Looper.getMainLooper())

    private var request: AudioFocusRequest? = null
    private var held = false

    /** Returns whether the focus was granted. A refusal is not an error: the adhan simply plays on its own. */
    fun request(): Boolean {
        if (held) return true
        val am = am ?: return false
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener({ change -> onChange(change) }, handler)
            .build()
        val result = runCatching { am.requestAudioFocus(req) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        held = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (held) request = req else AudioFocusRule.reset(state)
        DiagLog.add(app, "audio_focus", if (held) "request=granted" else "request=denied($result)")
        return held
    }

    /** Gives the focus back. Safe to call twice, and safe when [request] was refused. */
    fun abandon() {
        val req = request
        val wasHeld = held
        request = null
        held = false
        AudioFocusRule.reset(state)
        if (req != null) runCatching { am?.abandonAudioFocusRequest(req) }
        if (wasHeld || req != null) DiagLog.add(app, "audio_focus", "abandoned")
    }

    private fun onChange(change: Int) {
        val action = AudioFocusRule.actionFor(change, state)
        DiagLog.add(app, "audio_focus_change", "change=$change action=$action")
        onAction(action)
    }
}
