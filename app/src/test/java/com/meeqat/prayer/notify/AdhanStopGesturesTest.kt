package com.meeqat.prayer.notify

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The flip-to-stop rules, held to v31's behaviour: armed first, half a second face down, no stop in a pocket, no stop
 * when the phone was already lying face down before the adhan started, and never two stops from one flip.
 */
class FaceDownDetectorTest {

    private class Run(val endMs: Long, val stopped: Boolean)

    private fun feed(
        d: FaceDownDetector, fromMs: Long, toMs: Long, z: Float, covered: Boolean = false, stepMs: Long = 20L
    ): Run {
        var t = fromMs
        var stopped = false
        while (t <= toMs) {
            if (d.update(t, 0f, 0f, z, covered)) stopped = true
            t += stepMs
        }
        return Run(t - stepMs, stopped)
    }

    @Test
    fun stopsAfterHalfASecondFaceDownWhenArmedFirst() {
        val d = FaceDownDetector()
        val up = feed(d, 0L, 400L, 9.8f)
        assertFalse(up.stopped)
        val down = feed(d, up.endMs + 20L, up.endMs + 900L, -9.8f)
        assertTrue("a phone held face down for longer than the hold must stop the adhan", down.stopped)
        assertTrue(d.hasStopped)
    }

    @Test
    fun aShortDipDoesNotStopIt() {
        val d = FaceDownDetector()
        val up = feed(d, 0L, 400L, 9.8f)
        // Face down for 300 ms only, then back up: less than the 500 ms hold.
        val dip = feed(d, up.endMs + 20L, up.endMs + 320L, -9.8f)
        assertFalse(dip.stopped)
        val back = feed(d, dip.endMs + 20L, dip.endMs + 400L, 9.8f)
        assertFalse(back.stopped)
    }

    @Test
    fun aPocketedPhoneThatStaysUprightDoesNotStopTheAdhan() {
        val d = FaceDownDetector()
        // In a pocket: covered the whole time, never flat on its face.
        val up = feed(d, 0L, 2_000L, 9.8f, covered = true)
        assertFalse(up.stopped)
    }

    @Test
    fun aPhoneAlreadyFaceDownIsNotArmed() {
        val d = FaceDownDetector()
        val down = feed(d, 0L, 1_200L, -9.8f)
        assertFalse("without an upright moment first there is nothing to flip", down.stopped)
    }

    @Test
    fun aSilentSensorForTenSecondsNeedsAFreshUprightMoment() {
        val d = FaceDownDetector()
        val up = feed(d, 0L, 200L, 9.8f)
        assertFalse(up.stopped)
        // No samples at all for eleven seconds (the sensor stalled), then the phone goes face down.
        val gapEnd = up.endMs + 11_000L
        val down = feed(d, gapEnd, gapEnd + 900L, -9.8f)
        assertFalse("an arming older than ten seconds must not stop the adhan", down.stopped)
    }

    @Test
    fun liftingItAndFlippingAgainStopsIt() {
        val d = FaceDownDetector()
        val up = feed(d, 0L, 400L, 9.8f)
        val dip = feed(d, up.endMs + 20L, up.endMs + 320L, -9.8f)
        assertFalse(dip.stopped)
        val back = feed(d, dip.endMs + 20L, dip.endMs + 400L, 9.8f)
        assertFalse(back.stopped)
        val second = feed(d, back.endMs + 20L, back.endMs + 900L, -9.8f)
        assertTrue(second.stopped)
    }

    @Test
    fun itAsksForOneStopOnly() {
        val d = FaceDownDetector()
        val up = feed(d, 0L, 400L, 9.8f)
        val first = feed(d, up.endMs + 20L, up.endMs + 900L, -9.8f)
        assertTrue(first.stopped)
        val again = feed(d, first.endMs + 20L, first.endMs + 900L, -9.8f)
        assertFalse(again.stopped)
    }
}

/** The volume-key rule: a real change, after the grace period, and never the raise the app itself makes. */
class VolumeStopRuleTest {

    @Test
    fun aChangeAfterTheGracePeriodStopsTheAdhan() {
        assertTrue(VolumeStopRule.shouldStop(true, 1_000L, 3_000L, 5, 4))
        assertTrue(VolumeStopRule.shouldStop(true, 1_000L, 3_000L, 5, 6))
    }

    @Test
    fun theAppsOwnRaiseIsNotAKeyPress() {
        assertFalse(VolumeStopRule.shouldStop(true, 1_000L, 1_800L, 3, 6))
    }

    @Test
    fun noChangeIsNoStop() {
        assertFalse(VolumeStopRule.shouldStop(true, 1_000L, 5_000L, 5, 5))
    }

    @Test
    fun theSwitchGatesIt() {
        assertFalse(VolumeStopRule.shouldStop(false, 1_000L, 5_000L, 5, 4))
    }

    @Test
    fun anUnknownLevelNeverStopsAnything() {
        assertFalse(VolumeStopRule.shouldStop(true, 1_000L, 5_000L, -1, 4))
        assertFalse(VolumeStopRule.shouldStop(true, 1_000L, 5_000L, 4, -1))
    }
}

/** The adhan level arithmetic, on its own: percent of the range, the player fraction, and when to restore. */
class AdhanVolumePlanTest {

    @Test
    fun aPercentageOfTheRangeIsTheLevel() {
        assertEqualsInt(6, AdhanVolumePlan.targetLevel(80, 0, 7))
        assertEqualsInt(5, AdhanVolumePlan.targetLevel(50, 0, 10))
        assertEqualsInt(7, AdhanVolumePlan.targetLevel(100, 0, 7))
        assertEqualsInt(1, AdhanVolumePlan.targetLevel(1, 1, 5))
    }

    @Test
    fun anUnusableRangeOrAZeroPercentChangesNothing() {
        assertTrue(AdhanVolumePlan.targetLevel(80, 5, 5) == null)
        assertTrue(AdhanVolumePlan.targetLevel(0, 0, 7) == null)
        assertTrue(AdhanVolumePlan.targetLevel(80, 0, 0) == null)
    }

    @Test
    fun theFractionIsWhereTheLevelSitsInTheRange() {
        assertEqualsFloat(0.5f, AdhanVolumePlan.fraction(3, 0, 6))
        assertEqualsFloat(1f, AdhanVolumePlan.fraction(6, 0, 6))
        assertEqualsFloat(0f, AdhanVolumePlan.fraction(0, 0, 6))
        assertEqualsFloat(1f, AdhanVolumePlan.fraction(4, 4, 4))
    }

    @Test
    fun theLevelComesBackUnlessTheUserChangedIt() {
        assertTrue(AdhanVolumePlan.shouldRestore(false, false, 6, 3))
        assertFalse(AdhanVolumePlan.shouldRestore(true, false, 6, 3))
        assertTrue("a forced stop puts it back even then", AdhanVolumePlan.shouldRestore(true, true, 6, 3))
        assertFalse("nothing to put back", AdhanVolumePlan.shouldRestore(false, false, 3, 3))
        assertFalse("nothing was ever held", AdhanVolumePlan.shouldRestore(false, false, 6, -1))
    }

    private fun assertEqualsInt(expected: Int, actual: Int?) = org.junit.Assert.assertEquals(expected.toLong(), (actual ?: -999).toLong())

    private fun assertEqualsFloat(expected: Float, actual: Float) =
        org.junit.Assert.assertEquals(expected.toDouble(), actual.toDouble(), 0.001)
}
