package com.meeqat.prayer.notify

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether an adhan is playing right now, so a screen can show a stop control without asking the service.
 * The player owns the truth: it sets this when playback starts and clears it when playback ends.
 */
object AdhanPlayState {
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    fun set(value: Boolean) { _playing.value = value }
}
