package com.meeqat.prayer.notify

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The audio focus the adhan asks for, held to v31's mapping: a call pauses it and the end of the call resumes it, a
 * duck lowers it and the gain undoes it, and losing focus for good stops it.
 */
class AudioFocusRuleTest {

    private fun act(change: Int, state: AudioFocusRule.State) = AudioFocusRule.actionFor(change, state)

    @Test
    fun aCallPausesAndItsEndResumes() {
        val s = AudioFocusRule.State()
        assertEquals(FocusAction.PAUSE, act(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, s))
        assertEquals(FocusAction.RESUME, act(AudioManager.AUDIOFOCUS_GAIN, s))
        assertEquals(FocusAction.NONE, act(AudioManager.AUDIOFOCUS_GAIN, s))
    }

    @Test
    fun aDuckLowersAndTheGainPutsTheLevelBack() {
        val s = AudioFocusRule.State()
        assertEquals(FocusAction.DUCK, act(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK, s))
        assertEquals(FocusAction.UNDUCK, act(AudioManager.AUDIOFOCUS_GAIN, s))
    }

    @Test
    fun losingFocusForGoodStopsItAndForgetsWhatWasDone() {
        val s = AudioFocusRule.State()
        act(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, s)
        assertEquals(FocusAction.STOP, act(AudioManager.AUDIOFOCUS_LOSS, s))
        assertEquals(FocusAction.NONE, act(AudioManager.AUDIOFOCUS_GAIN, s))
    }

    @Test
    fun aPauseWhileDuckedStillResumesRatherThanUnducking() {
        val s = AudioFocusRule.State()
        act(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK, s)
        act(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, s)
        assertEquals(FocusAction.RESUME, act(AudioManager.AUDIOFOCUS_GAIN, s))
    }

    @Test
    fun anUnknownChangeAsksForNothing() {
        assertEquals(FocusAction.NONE, act(0, AudioFocusRule.State()))
        assertEquals(FocusAction.NONE, act(7, AudioFocusRule.State()))
    }
}
