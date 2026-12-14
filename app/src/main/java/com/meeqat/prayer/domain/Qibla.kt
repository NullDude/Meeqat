package com.meeqat.prayer.domain

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * The qibla bearing and the compass arithmetic behind the Qibla screen.
 *
 * The bearing is the great-circle initial bearing from the user's coordinates to the Kaaba, the same formula the
 * shipped build uses: atan2(sin Δλ, cos φ · tan φ₀ − sin φ · cos Δλ), then normalised to 0..360.
 *
 * Everything here is pure so it can be tested without a device, a sensor or a location fix.
 */
object Qibla {

    /** The Kaaba, to four decimals exactly as the shipped build carries them. */
    const val KAABA_LATITUDE = 21.4225
    const val KAABA_LONGITUDE = 39.8262

    /** Bearing from the given coordinates to the Kaaba, in degrees clockwise from true north. */
    fun bearing(latitude: Double, longitude: Double): Double {
        val kaabaLat = Math.toRadians(KAABA_LATITUDE)
        val deltaLon = Math.toRadians(KAABA_LONGITUDE) - Math.toRadians(longitude)
        val lat = Math.toRadians(latitude)
        val y = sin(deltaLon)
        val x = cos(lat) * tan(kaabaLat) - sin(lat) * cos(deltaLon)
        return normalize(Math.toDegrees(atan2(y, x)))
    }

    /** Fold any angle into 0 until 360. */
    fun normalize(degrees: Double): Double {
        var d = degrees % 360.0
        if (d < 0) d += 360.0
        return d
    }

    /**
     * Where to point the needle: the qibla bearing measured against where the phone is facing. Positive is
     * clockwise from the top of the screen.
     */
    fun needleDegrees(qiblaBearing: Double, heading: Double): Double =
        normalize(qiblaBearing - heading)

    /**
     * A compass reading is only worth showing once it has settled: a new sample more than [SETTLE_DEGREES] away
     * from the shown one replaces it, anything closer is eased in so the needle does not twitch. This mirrors the
     * shipped build, which treats a three-degree jump as "moved" and everything smaller as steady.
     */
    const val SETTLE_DEGREES = 3.0

    fun settle(previous: Double?, sample: Double, easing: Double = 0.35): Double {
        if (previous == null) return normalize(sample)
        val delta = signedDelta(previous, sample)
        if (kotlin.math.abs(delta) >= SETTLE_DEGREES) return normalize(sample)
        return normalize(previous + delta * easing)
    }

    /** The shortest signed turn from [from] to [to], in -180 until 180. */
    fun signedDelta(from: Double, to: Double): Double {
        var d = (to - from) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }
}
