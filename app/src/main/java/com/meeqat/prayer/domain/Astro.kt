package com.meeqat.prayer.domain

import java.time.Duration
import java.time.Instant
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Real sun and moon positions for a place and an instant, computed on the device with no network.
 *
 * Sun: the low-precision solar coordinates (Meeus ch. 25 style, accuracy about 0.01 degree).
 * Moon: the Astronomical Almanac low-precision lunar series (ecliptic longitude, latitude and
 * horizontal parallax, accuracy about 0.3 degree), enough to place the disc and to know when it is
 * above the horizon. Altitude and azimuth come from the local sidereal time.
 * Phase: the Sun-Moon ecliptic elongation D; illuminated fraction k = (1 - cos D) / 2,
 * waxing while sin D > 0.
 */
object Astro {
    /** Altitude (degrees) below which a body counts as not visible: standard refraction 0.5667 + semi-diameter. */
    const val HORIZON_DEG = -0.833

    data class Horizontal(val altitudeDeg: Double, val azimuthDeg: Double) {
        val up: Boolean get() = altitudeDeg > HORIZON_DEG
    }

    data class MoonState(val horizontal: Horizontal, val illumination: Double, val waxing: Boolean, val elongationDeg: Double)

    private fun rad(d: Double) = d * PI / 180.0
    private fun deg(r: Double) = r * 180.0 / PI
    private fun norm360(d: Double): Double { val x = d % 360.0; return if (x < 0) x + 360.0 else x }

    fun julianDay(at: Instant): Double = at.epochSecond / 86400.0 + at.nano / 86400e9 + 2440587.5

    private fun toHorizontal(raDeg: Double, decDeg: Double, jd: Double, latDeg: Double, lonDeg: Double): Horizontal {
        val gmst = norm360(280.46061837 + 360.98564736629 * (jd - 2451545.0))
        val h = rad(norm360(gmst + lonDeg - raDeg))
        val phi = rad(latDeg)
        val d = rad(decDeg)
        val sinAlt = sin(phi) * sin(d) + cos(phi) * cos(d) * cos(h)
        val alt = asin(sinAlt.coerceIn(-1.0, 1.0))
        val az = atan2(sin(h), cos(h) * sin(phi) - tan(d) * cos(phi)) + PI
        return Horizontal(deg(alt), norm360(deg(az)))
    }

    /** Sun ecliptic longitude (degrees) and equatorial coordinates (RA, Dec in degrees). */
    private fun sunEcliptic(jd: Double): Triple<Double, Double, Double> {
        val t = (jd - 2451545.0) / 36525.0
        val l0 = 280.46646 + 36000.76983 * t
        val m = rad(357.52911 + 35999.05029 * t)
        val c = (1.914602 - 0.004817 * t) * sin(m) + 0.019993 * sin(2 * m) + 0.000289 * sin(3 * m)
        val lon = rad(norm360(l0 + c))
        val eps = rad(23.439291 - 0.0130042 * t)
        val ra = deg(atan2(cos(eps) * sin(lon), cos(lon)))
        val dec = deg(asin(sin(eps) * sin(lon)))
        return Triple(deg(lon), norm360(ra), dec)
    }

    /**
     * Where the Moon's lit limb points as seen from the ground: the direction of the Sun from the Moon's centre,
     * measured clockwise from the zenith (0 = straight up, 90 = to the right/east, 180 = down, 270 = to the left/west).
     * This is the bright-limb position angle brought into the observer's local frame (PA_B - parallactic angle),
     * computed straight from the two horizontal positions, so no separate equatorial step can disagree with the rest.
     */
    fun brightLimbFromZenith(sun: Horizontal, moon: Horizontal): Float {
        val ds = rad(sun.altitudeDeg); val dm = rad(moon.altitudeDeg)
        val da = rad(sun.azimuthDeg - moon.azimuthDeg)
        val east = cos(ds) * sin(da)                                // toward the east across the sky
        val up = sin(ds) * cos(dm) - cos(ds) * sin(dm) * cos(da)    // toward the zenith
        return norm360(deg(atan2(east, up))).toFloat()
    }

    fun sun(at: Instant, latDeg: Double, lonDeg: Double): Horizontal {
        val jd = julianDay(at)
        val (_, ra, dec) = sunEcliptic(jd)
        return toHorizontal(ra, dec, jd, latDeg, lonDeg)
    }

    fun moon(at: Instant, latDeg: Double, lonDeg: Double): MoonState {
        val jd = julianDay(at)
        val t = (jd - 2451545.0) / 36525.0
        fun s(a: Double, b: Double) = sin(rad(a + b * t))
        fun c(a: Double, b: Double) = cos(rad(a + b * t))
        val lon = 218.32 + 481267.881 * t + 6.29 * s(135.0, 477198.87) - 1.27 * s(259.3, -413335.36) +
            0.66 * s(235.7, 890534.22) + 0.21 * s(269.9, 954397.74) - 0.19 * s(357.5, 35999.05) - 0.11 * s(186.5, 966404.03)
        val lat = 5.13 * s(93.3, 483202.02) + 0.28 * s(228.2, 960400.89) - 0.28 * s(318.3, 6003.15) - 0.17 * s(217.6, -407332.21)
        val par = 0.9508 + 0.0518 * c(135.0, 477198.87) + 0.0095 * c(259.3, -413335.36) +
            0.0078 * c(235.7, 890534.22) + 0.0028 * c(269.9, 954397.74)
        val lr = rad(lon); val br = rad(lat)
        val l = cos(br) * cos(lr)
        val m = cos(br) * sin(lr)
        val n = sin(br)
        val eps = rad(23.439291 - 0.0130042 * t)
        val x = l
        val y = m * cos(eps) - n * sin(eps)
        val z = m * sin(eps) + n * cos(eps)
        val ra = norm360(deg(atan2(y, x)))
        val dec = deg(asin(z.coerceIn(-1.0, 1.0)))
        val geo = toHorizontal(ra, dec, jd, latDeg, lonDeg)
        // topocentric correction: the Moon is close enough that parallax lowers it by up to about 0.95 degree
        val alt = geo.altitudeDeg - par * cos(rad(geo.altitudeDeg))
        val (sunLon, _, _) = sunEcliptic(jd)
        val d = rad(norm360(lon - sunLon))
        val k = (1 - cos(d)) / 2
        return MoonState(Horizontal(alt, geo.azimuthDeg), k, sin(d) > 0, deg(d))
    }

    /** First moment in [from, from + 24h] when the body crosses the horizon in the given direction, scanning by minutes. */
    fun crossing(
        from: Instant, rising: Boolean, latDeg: Double, lonDeg: Double, isMoon: Boolean
    ): Instant? {
        fun alt(i: Instant) = if (isMoon) moon(i, latDeg, lonDeg).horizontal.altitudeDeg else sun(i, latDeg, lonDeg).altitudeDeg
        var prev = alt(from) > HORIZON_DEG
        var t = from
        val end = from.plus(Duration.ofHours(24))
        while (t.isBefore(end)) {
            val next = t.plusSeconds(60)
            val up = alt(next) > HORIZON_DEG
            if (up != prev && up == rising) return next
            prev = up
            t = next
        }
        return null
    }

    private fun moonUp(i: Instant, latDeg: Double, lonDeg: Double) = moon(i, latDeg, lonDeg).horizontal.up

    /**
     * The real moonrise and moonset that bracket [now], or null while the Moon is below the horizon.
     * Coarse 10-minute scan outward, then bisection to the second.
     */
    fun moonPeriod(now: Instant, latDeg: Double, lonDeg: Double): Pair<Instant, Instant>? {
        if (!moonUp(now, latDeg, lonDeg)) return null
        fun edge(dir: Long): Instant? {
            var inside = now
            var t = now
            var n = 0
            while (n < 200) { // 200 x 10 min = 33 h
                t = t.plusSeconds(dir * 600)
                if (!moonUp(t, latDeg, lonDeg)) {
                    var lo = inside; var hi = t // lo is up, hi is down
                    repeat(10) {
                        val mid = Instant.ofEpochSecond((lo.epochSecond + hi.epochSecond) / 2)
                        if (moonUp(mid, latDeg, lonDeg)) lo = mid else hi = mid
                    }
                    return lo
                }
                inside = t
                n++
            }
            return null
        }
        val rise = edge(-1) ?: return null
        val set = edge(1) ?: return null
        return rise to set
    }

    /**
     * The two instants that bracket [now] on the Moon's own path, whether or not it is above the horizon.
     *
     * While it is up this is its rise and its set, which is [moonPeriod]. While it is down it is the set it came down
     * at and the rise it is waiting for, so the card can keep the Moon on the same arc behind the horizon line: it
     * stays hidden exactly as long as it really is below the line, creeps toward its rise, and climbs out of the line
     * at the real moment it crosses it. No part of a disc that has not crossed is ever drawn, and nothing invents a
     * moonrise that will not happen before the next one.
     */
    fun moonWindow(now: Instant, latDeg: Double, lonDeg: Double): Pair<Instant, Instant>? {
        moonPeriod(now, latDeg, lonDeg)?.let { return it }
        fun crossing(dir: Long): Instant? {
            var down = now
            var t = now
            var n = 0
            while (n < 200) { // 200 x 10 min = 33 h
                t = t.plusSeconds(dir * 600)
                if (moonUp(t, latDeg, lonDeg)) {
                    var lo = down // down
                    var hi = t // up
                    repeat(10) {
                        val mid = Instant.ofEpochSecond((lo.epochSecond + hi.epochSecond) / 2)
                        if (moonUp(mid, latDeg, lonDeg)) hi = mid else lo = mid
                    }
                    return hi
                }
                down = t
                n++
            }
            return null
        }
        val lastUp = crossing(-1) ?: return null
        val nextUp = crossing(1) ?: return null
        return lastUp to nextUp
    }
}
