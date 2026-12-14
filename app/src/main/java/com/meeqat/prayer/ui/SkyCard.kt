package com.meeqat.prayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.meeqat.prayer.ui.theme.MeeqatColors
import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The wide, shallow sky that sits above the next-prayer text on the home screen.
 *
 * The position of each body comes from SkyScene.at: the sun walks the whole arc from sunrise to
 * maghrib, the moon from its real moonrise to its real moonset, and each is drawn only while it is
 * really above the horizon. The disc is drawn at its arc position and everything below the horizon
 * line is cut away, so a body comes out as a growing sliver and sinks piece by piece through the
 * fifteen minutes around its rise and its set (SkyScene.Placed.emerge).
 * Both bodies are drawn as perfect circles (equal x/y radii; the moon's terminator is an ellipse
 * inside the circle), and everything is drawn with vectors at runtime: no images, no assets, no
 * network, no extra work in the background (the caller already ticks once a second while the screen
 * is visible).
 */
@Composable
private fun isDarkSky(): Boolean =
    androidx.compose.material3.MaterialTheme.colorScheme.background.luminanceIsLow()

private fun Color.luminanceIsLow(): Boolean = (red * 0.299f + green * 0.587f + blue * 0.114f) < 0.4f

// ---------------------------------------------------------------- palettes (top to horizon)
/** Where the horizon sits, and its gentle curve: the body is cut by the same curve the ground is drawn with. */
private const val HORIZON = 0.78f

private fun skyRegion(w: Float, h: Float): Path {
    val hz = h * HORIZON
    return Path().apply {
        moveTo(0f, hz + 7f)
        quadraticBezierTo(w / 2f, hz - 9f, w, hz + 7f)
        lineTo(w, 0f)
        lineTo(0f, 0f)
        close()
    }
}

/** The light card's sky: near-black at the top, lightening to grey at the horizon. */
private val LIGHT_SKY_BLACK = Color(0xFF101214)
private val LIGHT_SKY_GREY = Color(0xFFB9BDBF)
/** The light card's ground: a natural grass green, lighter at the horizon and deeper at the foot, so it has depth. */
private val LIGHT_GROUND_TOP = Color(0xFF6FA24C)
private val LIGHT_GROUND_BOTTOM = Color(0xFF3C6A2C)
/** The dark card's ground: the same shape in the dark palette's own teal. */
private val DARK_GROUND_TOP = Color(0xFF13453E)
private val DARK_GROUND_BOTTOM = Color(0xFF07211F)

private val LIGHT_SUNRISE = listOf(0xFF2F4C6B, 0xFF6E8FA6, 0xFFC2BEAC, 0xFFEBC891, 0xFFF7DDB0)
private val LIGHT_DHUHR = listOf(0xFF4E93B4, 0xFF84B9CB, 0xFFBFD8DB, 0xFFE6F0EE, 0xFFFBF6E9)
private val LIGHT_MAGHRIB = listOf(0xFF202944, 0xFF54395C, 0xFFA45756, 0xFFDD8A5B, 0xFFF4BC7C)
private val LIGHT_NIGHT = listOf(0xFF060B1A, 0xFF0D182D, 0xFF152339, 0xFF1A2E43, 0xFF1E3A44)
private val LIGHT_FAJR = listOf(0xFF1B2440, 0xFF3A3A5E, 0xFF7C5570, 0xFFC98A6B, 0xFFF2C88C)

private val DARK_SUNRISE = listOf(0xFF0A111E, 0xFF1A2234, 0xFF38363F, 0xFF6A523E, 0xFF9C7750)
private val DARK_DHUHR = listOf(0xFF0B282C, 0xFF114747, 0xFF1C6B66, 0xFF2C8B80, 0xFF45B0A1)
private val DARK_MAGHRIB = listOf(0xFF070B16, 0xFF221927, 0xFF482831, 0xFF7A3F2F, 0xFFA85C36)
private val DARK_NIGHT = listOf(0xFF04070D, 0xFF090F1C, 0xFF0F1A2B, 0xFF152537, 0xFF1A2E3E)
private val DARK_FAJR = listOf(0xFF070B16, 0xFF131227, 0xFF2A1E36, 0xFF4A2E3C, 0xFF7C5236)

private fun ramp(list: List<Long>): List<Color> = list.map { Color(it) }

private fun blend(a: List<Long>, b: List<Long>, f: Float): List<Color> =
    a.indices.map { lerp(Color(a[it]), Color(b[it]), f.coerceIn(0f, 1f)) }

// ---------------------------------------------------------------- sky
private fun dayStops(t: Float, dark: Boolean): List<Color> = if (dark) {
    if (t < 0.55f) blend(DARK_SUNRISE, DARK_DHUHR, t / 0.55f) else blend(DARK_DHUHR, DARK_MAGHRIB, (t - 0.55f) / 0.45f)
} else {
    if (t < 0.55f) blend(LIGHT_SUNRISE, LIGHT_DHUHR, t / 0.55f) else blend(LIGHT_DHUHR, LIGHT_MAGHRIB, (t - 0.55f) / 0.45f)
}

private fun nightStops(t: Float, dark: Boolean): List<Color> = when {
    t < 0.22f -> if (dark) blend(DARK_MAGHRIB, DARK_NIGHT, t / 0.22f) else blend(LIGHT_MAGHRIB, LIGHT_NIGHT, t / 0.22f)
    t > 0.80f -> if (dark) blend(DARK_NIGHT, DARK_FAJR, (t - 0.80f) / 0.20f) else blend(LIGHT_NIGHT, LIGHT_FAJR, (t - 0.80f) / 0.20f)
    dark -> ramp(DARK_NIGHT)
    else -> ramp(LIGHT_NIGHT)
}

private fun DrawScope.drawDaySky(t: Float, dark: Boolean, at: Offset? = null, bg: Boolean = true, body: Boolean = true, clearance: Float = 1f, apexY: Float, fadeTo: Color = MeeqatColors.TealDeep, coreT: Float = t, skyT: Float = t) {
    // The stops follow the sun's own day, sunrise to maghrib. They used to be fed bgT, whose own comment says it is
    // zero while the sun is up, so our card sat on the sunrise palette from sunrise to sunset: at 07:58 and again at
    // 08:41 it read #171F30 #232837 #38363F at the same three rows while his moved to #14373D #1D464A #2C5C5B.
    val stops = dayStops(skyT, dark)
    // The glow follows the same clock as the disc. His build's glow at 08:13 is the pale cream stop, while ours
    // was still the peach one because it was reading the night fraction, which is 0 all day.
    val glow = when {
        dark && coreT < 0.15f -> Color(0xFFE8B36A)
        dark && coreT < 0.6f -> Color(0xFFE6C77A)
        dark -> Color(0xFFD97A3A)
        coreT < 0.15f -> Color(0xFFFFD79A)
        coreT < 0.6f -> Color(0xFFFFF0C9)
        else -> Color(0xFFFFB073)
    }
    if (bg) base(stops, stars = 0f, fadeTo = fadeTo, dark = dark)
    val w = size.width
    val h = size.height
    val hz = h * HORIZON
    val apex = apexY
    val xs = w * 0.845f
    val xm = w * 0.155f
    val cx = if (at != null) xs + (xm - xs) * at.x else xs + (xm - xs) * t
    if (!body) return
    // Every body the scene carries is drawn. Below the horizon line the disc keeps a sliver above it, so the card is
    // never left without a Moon: the old build returned here below 0.999 and drew nothing at all.
    if (!com.meeqat.prayer.domain.SkyScene.bodyVisible(clearance)) return
    val r = (w * 0.043f).coerceAtLeast(9f) * 1.45f
    // The disc rides the arc and the part of it below the horizon line is cut away. While the body is
    // crossing the horizon the disc is placed so that exactly the part the real altitude says is up stays
    // visible, so it grows out of the line and sinks behind it over the real crossing, with no duration
    // written anywhere. clearance is 0 while the disc is still fully behind the line, 1 once it is clear.
    val arcY = if (at != null) hz - (hz - apex) * at.y else hz - 4f * (hz - apex) * t * (1f - t)
    val cy = if (at != null) arcY + (1f - clearance.coerceIn(0f, 1f)) * (r + (hz - arcY)) else arcY
    val core = lerp(Color(0xFFFF9B45), Color(0xFFFFF8DF), (sin(Math.PI * coreT).toFloat() * 1.15f).coerceIn(0f, 1f))
    clipPath(skyRegion(w, h)) {
    // twelve short rays around the disc; the disc itself stays a perfect circle
    var ray = 0
    while (ray < 12) {
        val a = Math.toRadians((ray * 30).toDouble())
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        drawLine(
            glow.copy(alpha = 0.55f),
            Offset(cx + ca * r * 1.18f, cy + sa * r * 1.18f),
            Offset(cx + ca * r * 1.72f, cy + sa * r * 1.72f),
            strokeWidth = r * 0.09f, cap = StrokeCap.Round
        )
        ray++
    }
    drawCircle(
        Brush.radialGradient(listOf(glow.copy(alpha = 0.50f), Color.Transparent), center = Offset(cx, cy), radius = r * 5.4f),
        radius = r * 5.4f, center = Offset(cx, cy)
    )
    drawCircle(
        Brush.radialGradient(
            listOf(glow.copy(alpha = 0.85f), glow.copy(alpha = 0.25f), Color.Transparent),
            center = Offset(cx, cy), radius = r * 2.6f
        ),
        radius = r * 2.6f, center = Offset(cx, cy)
    )
    drawCircle(core, radius = r, center = Offset(cx, cy))
    }
}

private fun DrawScope.drawNightSky(t: Float, day: Int, dark: Boolean, at: Offset? = null, bg: Boolean = true, body: Boolean = true, kOverride: Float? = null, waxingOverride: Boolean? = null, limbOverride: Float? = null, clearance: Float = 1f, apexY: Float, fadeTo: Color = MeeqatColors.TealDeep) {
    val stops = nightStops(t, dark)
    val glow = if (dark) Color(0xFF8FC6CC) else Color(0xFF9FD3D8)
    if (bg) base(stops, stars = 0.35f + t * 0.65f, fadeTo = fadeTo, dark = dark)

    val w = size.width
    val h = size.height
    val hz = h * HORIZON
    val apex = apexY
    val xs = w * 0.845f
    val xm = w * 0.155f
    val cx = if (at != null) xs + (xm - xs) * at.x else xs + (xm - xs) * t
    if (!body) return
    // Every body the scene carries is drawn. Below the horizon line the disc keeps a sliver above it, so the card is
    // never left without a Moon: the old build returned here below 0.999 and drew nothing at all.
    if (!com.meeqat.prayer.domain.SkyScene.bodyVisible(clearance)) return
    val r = (w * 0.043f).coerceAtLeast(9f) * 1.45f
    val arcY = if (at != null) hz - (hz - apex) * at.y else hz - 4f * (hz - apex) * t * (1f - t)
    val cy = if (at != null) arcY + (1f - clearance.coerceIn(0f, 1f)) * (r + (hz - arcY)) else arcY
    val k = kOverride ?: phaseFraction(day)
    val waxing = waxingOverride ?: (day <= 15)
    // The lit limb points at the sun, which is not "always right when waxing": the angle comes from the real sky.
    val limb = limbOverride ?: if (waxing) 90f else 270f

    clipPath(skyRegion(w, h)) {
    drawCircle(
        Brush.radialGradient(listOf(glow.copy(alpha = 0.42f), Color.Transparent), center = Offset(cx, cy), radius = r * 2.9f),
        radius = r * 2.9f, center = Offset(cx, cy)
    )
    drawCircle(Color(0xFFC9D6D2).copy(alpha = 0.10f), radius = r, center = Offset(cx, cy))
    // Drawn with the lit limb pointing right, then turned to the real direction: (limb - 90) because the canonical
    // shape's limb sits at 3 o'clock while the angle is measured clockwise from 12 o'clock.
    withTransform({ rotate(limb - 90f, pivot = Offset(cx, cy)) }) {
        val p = Path().apply {
            moveTo(cx, cy - r)
            arcTo(Rect(cx - r, cy - r, cx + r, cy + r), 270f, 180f, false)
            val rx = (r * abs(1f - 2f * k)).coerceAtLeast(0.6f)
            arcTo(Rect(cx - rx, cy - r, cx + rx, cy + r), 90f, if (k < 0.5f) -180f else 180f, false)
            close()
        }
        drawPath(
            p,
            Brush.radialGradient(
                listOf(Color(0xFFFFFDF6), Color(0xFFF4EEDA), Color(0xFFDCD2B6)),
                center = Offset(cx - r * 0.35f, cy - r * 0.35f), radius = r * 1.7f
            )
        )
        // surface: fixed craters clipped inside the lit limb, so the phase reveals or hides them;
        // the disc stays a perfect circle and the terminator an ellipse inside it
        clipPath(p) {
            listOf(
                Triple(-0.38f, -0.15f, 0.14f), Triple(0.10f, -0.42f, 0.10f), Triple(0.30f, 0.25f, 0.17f),
                Triple(-0.15f, 0.38f, 0.11f), Triple(0.45f, -0.15f, 0.08f), Triple(-0.05f, 0.05f, 0.07f)
            ).forEach { (ox, oy, cr) ->
                drawCircle(Color(0xFF8F8672).copy(alpha = 0.30f), radius = r * cr, center = Offset(cx + ox * r, cy + oy * r))
                drawCircle(
                    Color(0xFFFFFDF6).copy(alpha = 0.18f), radius = r * cr * 0.55f,
                    center = Offset(cx + (ox - 0.04f) * r, cy + (oy - 0.05f) * r)
                )
            }
        }
    }
    }
}

/** The sky from real astronomy: each body is drawn only while it is above the horizon, so both can be on screen. */
@Composable
fun SkyCard(scene: com.meeqat.prayer.domain.SkyScene, modifier: Modifier = Modifier, height: Dp = 128.dp, fadeTo: Color = MeeqatColors.TealDeep) {
    val dark = isDarkSky()
    Canvas(modifier.fillMaxWidth().height(height)) {
        val sunAt = scene.sun?.let { Offset(it.u, it.height) }
        val moonAt = scene.moon?.let { Offset(it.u, it.height) }
        val sunClear = scene.sun?.clearance ?: 1f
        val moonClear = scene.moon?.clearance ?: 1f
        val k = scene.moonIllumination
        val wax = scene.moonWaxing
        // Where the top of the body's path sits. In the sideways style it is the old arc's apex; in the vertical
        // style the body climbs to one and a half disc radii below the top edge, so the disc keeps real sky above it
        // and the travel still uses most of the card.
        val r = (size.width * 0.043f).coerceAtLeast(9f) * 1.45f
        val hzNow = size.height * HORIZON
        val apexY = if (scene.style == com.meeqat.prayer.domain.SkyStyle.VERTICAL) 1.6f * r else hzNow - hzNow * 0.42f
        val limb = scene.moonLimbDeg
        if (scene.bgIsDay) {
            drawDaySky(scene.bgT, dark, sunAt, bg = true, body = sunAt != null, clearance = sunClear, apexY = apexY, fadeTo = fadeTo, coreT = scene.dayT, skyT = scene.dayT)
            if (moonAt != null) drawNightSky(scene.bgT, 15, dark, moonAt, bg = false, body = true, kOverride = k, waxingOverride = wax, limbOverride = limb, clearance = moonClear, apexY = apexY, fadeTo = fadeTo)
        } else {
            drawNightSky(scene.bgT, 15, dark, moonAt, bg = true, body = moonAt != null, kOverride = k, waxingOverride = wax, limbOverride = limb, clearance = moonClear, apexY = apexY, fadeTo = fadeTo)
            if (sunAt != null) drawDaySky(scene.bgT, dark, sunAt, bg = false, body = true, clearance = sunClear, apexY = apexY, fadeTo = fadeTo, coreT = scene.dayT, skyT = scene.dayT)
        }
    }
}

/** The colour at the very top of the sky for this scene: what a label sitting on the sky has to be read against. */
internal fun skyTopColor(scene: com.meeqat.prayer.domain.SkyScene, dark: Boolean): Color =
    (if (scene.bgIsDay) dayStops(scene.dayT, dark) else nightStops(scene.bgT, dark)).first()

/** Shared background: vertical gradient, horizon glow, stars, arc guide, horizon lines. */
private fun DrawScope.base(stops: List<Color>, stars: Float, fadeTo: Color, dark: Boolean) {
    val w = size.width
    val h = size.height
    // The horizon is a gentle curve, and its apex sits a little above the ends, away from the sun/moon arc so the two
    // never read as the same line.
    val hz = h * HORIZON
    val curve = Path().apply {
        moveTo(0f, hz + 7f)
        quadraticBezierTo(w / 2f, hz - 9f, w, hz + 7f)
        lineTo(w, h)
        lineTo(0f, h)
        close()
    }
    if (!dark) {
        // Light: black to grey sky, then grass green ground. One drawing pass each, no horizon lines and no glow band.
        drawRect(
            Brush.verticalGradient(
                0.00f to LIGHT_SKY_BLACK, 0.30f to Color(0xFF3A3D3F), 0.56f to Color(0xFF6E7274),
                0.74f to LIGHT_SKY_GREY, 1.00f to Color(0xFFCFD2D3)
            )
        )
        drawPath(
            curve,
            Brush.verticalGradient(
                listOf(LIGHT_GROUND_TOP, Color(0xFF578438), LIGHT_GROUND_BOTTOM),
                startY = hz - 9f, endY = h
            )
        )
        return
    }
    // Dark: its own palette, the same geometry: the sky's stops, then the ground in the dark teal.
    drawRect(Brush.verticalGradient(stops, startY = 0f, endY = h))
    if (stars > 0f) {
        var x = 4242
        repeat(24) { i ->
            x = (x * 9301 + 49297) % 233280
            val px = (x / 233280f) * w
            x = (x * 9301 + 49297) % 233280
            val py = (x / 233280f) * h * 0.55f
            val rr = 0.5f + ((i * 29) % 7) * 0.16f
            val a = ((0.18f + ((i * 41) % 8) / 14f) * stars).coerceAtMost(0.8f)
            drawCircle(Color(0xFFFBF6E9).copy(alpha = a), radius = rr, center = Offset(px, py))
        }
    }
    drawPath(
        curve,
        Brush.verticalGradient(
            listOf(DARK_GROUND_TOP, DARK_GROUND_BOTTOM, fadeTo),
            startY = hz - 9f, endY = h
        )
    )
}

// ---------------------------------------------------------------- moon phase
/** Illuminated fraction of the moon for a Hijri day: 0 = new, 0.5 = half, 1 = full. */
internal fun phaseFraction(day: Int, length: Int = 30): Float {
    val p = (day.coerceIn(1, length) - 1).toDouble() / (length - 1)
    return ((1 - cos(2 * Math.PI * p)) / 2).toFloat()
}

/** Hijri day of [date] from the same Umm al-Qura source as Formatting.hijri; falls back to a full moon. */
internal fun hijriDayOf(date: LocalDate): Int = runCatching {
    HijrahDate.from(date).get(ChronoField.DAY_OF_MONTH)
}.getOrDefault(15)
