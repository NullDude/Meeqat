package com.meeqat.prayer.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The qibla arithmetic, with no device, no sensor and no location fix: pure numbers only.
 */
class QiblaTest {

    private fun close(expected: Double, actual: Double, tolerance: Double = 0.05) {
        assertTrue("expected $expected but was $actual", kotlin.math.abs(expected - actual) <= tolerance)
    }

    @Test
    fun cairoBearingMatchesTheKnownDirection() {
        // Cairo's qibla is a little east of south-east: 136 degrees from true north.
        close(136.14, Qibla.bearing(30.0444, 31.2357), 0.1)
    }

    @Test
    fun bearingFollowsTheCountryNorthToSouth() {
        // Alexandria, then Cairo, then Aswan: the further south, the more the qibla turns east.
        close(135.44, Qibla.bearing(31.2001, 29.9187), 0.1)
        close(136.14, Qibla.bearing(30.0444, 31.2357), 0.1)
        close(111.29, Qibla.bearing(24.0889, 32.8998), 0.1)
    }

    @Test
    fun standingAtTheKaabaHasNoBearing() {
        close(0.0, Qibla.bearing(Qibla.KAABA_LATITUDE, Qibla.KAABA_LONGITUDE), 0.0001)
    }

    @Test
    fun bearingIsAlwaysBetweenZeroAndThreeSixty() {
        val places = listOf(
            30.75 to 31.44,     // Diyarb Najm
            51.5074 to -0.1278, // London
            -33.8688 to 151.2093, // Sydney
            40.7128 to -74.0060  // New York
        )
        for ((lat, lon) in places) {
            val b = Qibla.bearing(lat, lon)
            assertTrue("bearing out of range for $lat,$lon: $b", b >= 0.0 && b < 360.0)
        }
    }

    @Test
    fun normalizeFoldsAnyAngleIntoTheCircle() {
        close(350.0, Qibla.normalize(-10.0))
        close(10.0, Qibla.normalize(370.0))
        close(0.0, Qibla.normalize(720.0))
    }

    @Test
    fun theNeedleIsTheBearingMeasuredFromWhereThePhoneFaces() {
        close(36.0, Qibla.needleDegrees(136.0, 100.0))
        // Facing just west of north with a bearing near north: the needle turns a short way east, not all the way round.
        close(20.0, Qibla.needleDegrees(10.0, 350.0))
        close(340.0, Qibla.needleDegrees(350.0, 10.0))
    }

    @Test
    fun signedDeltaTakesTheShortWayRound() {
        close(20.0, Qibla.signedDelta(350.0, 10.0))
        close(-20.0, Qibla.signedDelta(10.0, 350.0))
        close(0.0, Qibla.signedDelta(90.0, 90.0))
    }

    @Test
    fun theFirstReadingIsTakenAsItIs() {
        close(123.0, Qibla.settle(null, 123.0))
    }

    @Test
    fun aBigJumpIsFollowedAtOnce() {
        close(90.0, Qibla.settle(40.0, 90.0))
    }

    @Test
    fun aSmallWobbleIsEasedIn() {
        // Two degrees away is under the three-degree settle limit, so the needle moves part of the way only.
        val settled = Qibla.settle(40.0, 42.0)
        assertTrue("should move toward the sample but not reach it: $settled", settled > 40.0 && settled < 42.0)
    }

    @Test
    fun easingAcrossNorthDoesNotSpiralTheLongWay() {
        // From 358 to 1 degrees is three degrees east, not 357 degrees west.
        val settled = Qibla.settle(358.0, 0.5)
        assertTrue("should stay near north, was $settled", settled > 357.0 || settled < 1.5)
    }
}
