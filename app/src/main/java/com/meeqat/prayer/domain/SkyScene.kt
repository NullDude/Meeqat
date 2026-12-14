package com.meeqat.prayer.domain

import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * How the sky card moves the body. Both are built while the user chooses; the losing one is removed afterwards.
 *  - [ARC]: the v6 motion. Each body crosses the whole card from the east end to the west end over its own real
 *    period, and both are drawn whenever both are above the horizon.
 *  - [VERTICAL]: the body rises straight up the middle of the card from the horizon, is at the top at noon for the
 *    sun and at midnight for the Moon, and comes back down to the horizon at maghrib or moonset. One body at a time.
 */
enum class SkyStyle { ARC, VERTICAL }

/**
 * Everything the sky card draws.
 * [Placed.u] is the horizontal position across the card and [Placed.height] the climb, both 0..1, so the card only has
 * to map them to pixels. In [SkyStyle.ARC] u is the progress through the body's own period (0 = east end, 1 = west end)
 * and height is 4u(1-u). In [SkyStyle.VERTICAL] u is always the middle of the card and height runs 0 on the horizon to 1
 * at the top of the sky.
 * [Placed.clearance] is how much of the disc is above the horizon line: [MIN_SLIVER] while it is still behind it, 1
 * once the whole disc has cleared it. It comes from the body's real altitude, so the disc grows out of the horizon and
 * sinks behind it over exactly the real crossing, and no duration is written down anywhere. The floor is deliberate: he
 * asked that nothing appear or disappear in one step and that the sky is never empty, so a body that is below the line
 * keeps a small sliver above it and the visible part grows from that sliver instead of starting from nothing.
 * The background palette still follows the prayer times (sunrise to maghrib by day, maghrib to fajr by night).
 */
data class SkyScene(
    val bgIsDay: Boolean,
    val bgT: Float,
    /** How far the sun is through its own day, 0 at sunrise and 1 at maghrib. [bgT] is 0 while the sun is up, so the
     *  disc's colour needs this instead: his build fades the disc from #FF9B45 toward #FFF8DF with it, and at 07:43
     *  his disc renders #FFBF84 where ours stayed at the base colour. */
    val dayT: Float = 0f,
    val sun: Placed?,
    val moon: Placed?,
    val moonIllumination: Float,
    val moonWaxing: Boolean,
    /** Where the lit limb points, clockwise from straight up as seen from the ground. */
    val moonLimbDeg: Float = 0f,
    val style: SkyStyle = SkyStyle.ARC,
) {
    data class Placed(
        val u: Float,
        val height: Float,
        val altitudeDeg: Double,
        val azimuthDeg: Double,
        val clearance: Float = 1f,
    )

    companion object {
        /** The body rises and sets in the horizontal middle of the card in the vertical style. */
        const val VERTICAL_X = 0.5f

        /**
         * A disc of angular radius 0.833 degrees (the standard refraction and semi-diameter allowance that
         * [Astro.HORIZON_DEG] already uses) is fully behind the horizon line at -0.833 degrees of altitude and fully
         * clear of it at +0.833, so this maps the real altitude onto the fraction of the disc we can see.
         */
        fun clearanceFor(altitudeDeg: Double): Float =
            ((altitudeDeg - Astro.HORIZON_DEG) / (2.0 * -Astro.HORIZON_DEG)).coerceIn(0.0, 1.0).toFloat()

        /**
         * The least of a body that is ever drawn, as a fraction of the disc. A body under the horizon keeps this much
         * of itself above the line, so the sky always carries a piece of it and the visible part grows from here and
         * shrinks back to here rather than starting or ending at nothing.
         */
        const val MIN_SLIVER = 0.14f

        /** The visible fraction actually drawn: the real altitude, never less than [MIN_SLIVER]. */
        fun visible(clearance: Float): Float = clearance.coerceIn(MIN_SLIVER, 1f)

        /**
         * Whether the card draws a body at [clearance]. The old build skipped the body whenever clearance was below
         * 0.999, so a Moon that stayed behind the horizon all night left the card with nothing on it. The rule now is
         * that every body the scene carries is drawn: below the line it keeps [MIN_SLIVER] above it.
         */
        fun bodyVisible(clearance: Float): Boolean = visible(clearance) > 0f

        fun onArc(progress: Float, h: Astro.Horizontal, clearance: Float = 1f): Placed {
            val u = progress.coerceIn(0f, 1f)
            return Placed(u, 4f * u * (1f - u), h.altitudeDeg, h.azimuthDeg, visible(clearance))
        }

        fun onVertical(height: Float, h: Astro.Horizontal, clearance: Float = 1f): Placed =
            Placed(VERTICAL_X, height.coerceIn(0f, 1f), h.altitudeDeg, h.azimuthDeg, visible(clearance))

        private fun fraction(from: ZonedDateTime, to: ZonedDateTime, now: ZonedDateTime): Float {
            val total = Duration.between(from, to).seconds.toFloat()
            if (total <= 0f) return 0f
            return (Duration.between(from, now).seconds.toFloat() / total).coerceIn(0f, 1f)
        }

        /** 0 on the horizon at [rise], 1 at [top], and back to 0 at [set]. */
        fun climb(rise: ZonedDateTime, top: ZonedDateTime, set: ZonedDateTime, now: ZonedDateTime): Float =
            if (!now.isAfter(top)) fraction(rise, top, now) else 1f - fraction(top, set, now)

        /**
         * The top of the Moon's own path: midnight when midnight falls inside its period, which is the ordinary case
         * for the night it is up all through, and otherwise the middle of its period so a moon that rises after
         * midnight still climbs and then comes down instead of hanging at the top.
         */
        fun moonTop(rise: Instant, set: Instant, zone: java.time.ZoneId): Instant {
            val middle = Instant.ofEpochSecond((rise.epochSecond + set.epochSecond) / 2)
            val date = middle.atZone(zone).toLocalDate()
            val midnights = listOf(date.minusDays(1), date, date.plusDays(1))
                .map { it.atStartOfDay(zone).toInstant() }
                .minByOrNull { abs(Duration.between(middle, it).seconds) }!!
            val guard = 15 * 60L
            return if (midnights.epochSecond > rise.epochSecond + guard && midnights.epochSecond < set.epochSecond - guard)
                midnights else middle
        }

        fun at(
            now: ZonedDateTime, latDeg: Double, lonDeg: Double,
            yesterday: DayTimes, today: DayTimes, tomorrow: DayTimes,
            style: SkyStyle = SkyStyle.ARC,
        ): SkyScene {
            val bg = SkyPosition.at(now, yesterday, today, tomorrow)
            val inst = now.toInstant()
            val sunH = Astro.sun(inst, latDeg, lonDeg)
            val moonS = Astro.moon(inst, latDeg, lonDeg)
            val sunUp = bg.body == SkyPosition.Body.SUN
            val sunClear = clearanceFor(sunH.altitudeDeg)
            val moonClear = clearanceFor(moonS.horizontal.altitudeDeg)
            val period = Astro.moonPeriod(inst, latDeg, lonDeg)
            val moonUp = period != null
            // The arc the Moon is on whether or not it is up: its rise and set while it is above the horizon, and the
            // set it came down at and the rise it is waiting for while it is below it.
            val moonWindow = Astro.moonWindow(inst, latDeg, lonDeg)
            val limb = Astro.brightLimbFromZenith(sunH, moonS.horizontal)
            val dayT = run {
                val a = today.sunrise.toEpochSecond()
                val z = today.maghrib.toEpochSecond()
                if (z <= a) 0f else ((inst.epochSecond - a).toFloat() / (z - a)).coerceIn(0f, 1f)
            }

            if (style == SkyStyle.VERTICAL) {
                // One body at a time: the sun while it is up, otherwise the Moon. The Moon keeps its place on its own
                // path even when it is still behind the horizon, so it climbs out of the line at its real rise instead
                // of appearing from nowhere.
                val sun = if (sunUp) {
                    onVertical(climb(today.sunrise, today.dhuhr, today.maghrib, now), sunH, sunClear)
                } else null
                val moon = if (!sunUp) {
                    when {
                        period != null -> {
                            val rise = period.first.atZone(now.zone)
                            val set = period.second.atZone(now.zone)
                            val top = moonTop(period.first, period.second, now.zone).atZone(now.zone)
                            onVertical(climb(rise, top, set, now), moonS.horizontal, moonClear)
                        }
                        // Below the horizon: it waits at the line and climbs out at its real rise. Whether or not a
                        // window was found, the card still carries the Moon at its real place, because an empty sky
                        // is never acceptable.
                        else -> onVertical(0f, moonS.horizontal, moonClear)
                    }
                } else null
                return SkyScene(
                    bgIsDay = sunUp,
                    bgT = bg.fraction,
                    dayT = dayT,
                    sun = sun,
                    moon = moon,
                    moonIllumination = moonS.illumination.toFloat(),
                    moonWaxing = moonS.waxing,
                    moonLimbDeg = limb,
                    style = style,
                )
            }

            // How far along its own arc the Moon is. Above the horizon the arc runs rise to set, so it walks east to
            // west; below it the arc runs from the set it came down at to the rise it is waiting for, so the disc
            // creeps back toward the east end and is already in place when it climbs out of the line.
            val moonP = moonWindow?.let { (from, to) ->
                val total = (to.epochSecond - from.epochSecond).toFloat()
                if (total <= 0f) null else ((inst.epochSecond - from.epochSecond).toFloat() / total).coerceIn(0f, 1f)
            }
            return SkyScene(
                bgIsDay = sunUp,
                bgT = bg.fraction,
                dayT = dayT,
                sun = if (sunUp) onArc(bg.fraction, sunH, sunClear) else null,
                // Never with the sun: the Moon appears only after the sun has set. It is placed whether it is up or
                // not; its clearance is its real altitude, so while it is below the line it is drawn entirely under
                // it and cut away, and it grows out of the line only as it really crosses.
                moon = if (!sunUp) {
                    if (moonP != null) onArc(if (moonUp) moonP else 1f - moonP, moonS.horizontal, moonClear)
                    // No window found: keep the Moon on the card at its real place rather than leave the sky empty.
                    else onArc(0.5f, moonS.horizontal, moonClear)
                } else null,
                moonIllumination = moonS.illumination.toFloat(),
                moonWaxing = moonS.waxing,
                moonLimbDeg = limb,
                style = style,
            )
        }
    }
}
