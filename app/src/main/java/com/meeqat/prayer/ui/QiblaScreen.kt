package com.meeqat.prayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.domain.Qibla
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.util.Locale

/**
 * What the compass knows right now.
 *
 * [heading] is degrees clockwise from true north and stays null until the first reading lands, so the screen can say
 * it is still reading instead of showing a made-up direction. [hasSensor] is false on a phone with no rotation
 * vector, which is the case the fallback line covers.
 */
data class CompassState(
    val heading: Float? = null,
    val accuracy: Int = SensorManager.SENSOR_STATUS_ACCURACY_HIGH,
    val hasSensor: Boolean = true
)

/**
 * The rotation-vector compass. Same sensor the shipped build listens to (TYPE_ROTATION_VECTOR, orientation azimuth),
 * read into degrees, settled so the needle does not twitch, and released when the screen leaves.
 */
@Composable
fun rememberCompass(): State<CompassState> {
    val ctx = LocalContext.current
    val state = remember { mutableStateOf(CompassState()) }
    DisposableEffect(ctx) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sm == null || sensor == null) {
            state.value = CompassState(hasSensor = false)
            return@DisposableEffect onDispose { }
        }
        val matrix = FloatArray(9)
        val orientation = FloatArray(3)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.values.size < 3) return
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, orientation)
                val sample = Qibla.normalize(Math.toDegrees(orientation[0].toDouble()))
                val settled = Qibla.settle(state.value.heading?.toDouble(), sample)
                state.value = state.value.copy(heading = settled.toFloat())
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                state.value = state.value.copy(accuracy = accuracy)
            }
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }
    return state
}

/** The line under the dial: one of the four states the shipped build shows, in its own words. */
fun qiblaStatusText(state: CompassState): String = when {
    !state.hasSensor -> "لا يوجد حساس اتجاه في هذا الهاتف؛ الاتجاه أعلاه محسوب من موقعك فقط"
    state.heading == null -> "جارٍ قراءة البوصلة…"
    state.accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW ->
        "دقة البوصلة ضعيفة: حرّك الهاتف على شكل ٨ لمعايرتها"
    else -> "البوصلة تعمل: أدِر الهاتف والسهم يتبع القبلة"
}

/**
 * The reading as the screen prints it: whole degrees.
 *
 * The number on this line is the live compass heading, and the emulator's virtual sensor sits just under a full
 * turn. Rounding that with %.0f gives 360, which is what our screen printed while his printed ٠° from the same
 * reading: a heading of 360 degrees is a heading of 0. Round first, then fold into 0 until 359, which is his logic.
 */
fun qiblaDegreesText(bearing: Double, arabicDigits: Boolean = true): String {
    val rounded = (Math.round(com.meeqat.prayer.domain.Qibla.normalize(bearing)) % 360L).toInt()
    return com.meeqat.prayer.domain.Formatting.digits(rounded.toString(), arabicDigits) + "°"
}

/**
 * The Kaaba mark v31 draws above the dial. Taken from its own drawing, not redrawn by eye: a full-width top bar, the
 * body as a square-cornered outline, the kiswa band across it, and the door standing on the bottom edge, all in
 * fractions of the mark's height.
 */
@Composable
fun KaabaMark(modifier: Modifier = Modifier, alignT: Float = 0f, dark: Boolean = true) {
    // v31 does not paint the mark one colour: it lerps from its resting grey, the theme's onSurfaceVariant at 45%
    // alpha (which lands on #5F6D75 over his dark page), to the theme's mark colour as the arrow comes onto the
    // qibla, the gold #C49A3A in the dark theme and the ink #14201F in the light one, and it grows by 6% at full
    // alignment.
    val t = alignT.coerceIn(0f, 1f)
    val color = androidx.compose.ui.graphics.lerp(
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
        if (dark) Color(0xFFC49A3A) else Color(0xFF14201F),
        t
    )
    Canvas(modifier.scale(1f + 0.06f * t)) {
        // His mark is seven flat rectangles with square corners: a full-width bar across the top, the body as four
        // edges, the kiswa band inside it, and the door standing on the bottom edge. Every fraction below comes from
        // fitting this shape to his own resting mark pixel by pixel, in his 46dp box, which is 92 px at this screen's
        // density: it lands on 3.07/255 of his pixels over the mark box and within 4% of his ink, where the rounded
        // outline this replaces was round-cornered and 12% light.
        val s = size.height
        fun rect(x0: Float, y0: Float, x1: Float, y1: Float) =
            drawRect(color, topLeft = Offset(s * x0, s * y0), size = Size(s * (x1 - x0), s * (y1 - y0)))
        val st = 0.0674f            // the stroke of the body's edges
        rect(0.0707f, 0.0870f, 0.9293f, 0.2174f)              // the top bar
        rect(0.0857f, 0.1848f, 0.0857f + st, 0.9103f)         // left edge
        rect(0.9130f - st, 0.1848f, 0.9130f, 0.9103f)         // right edge
        rect(0.0857f, 0.1848f, 0.9130f, 0.1848f + st)         // top edge
        rect(0.0857f, 0.9103f - st, 0.9130f, 0.9103f)         // bottom edge
        rect(0.0857f, 0.3152f, 0.9130f, 0.3152f + 0.0761f)    // the band across the body
        rect(0.6630f, 0.4755f, 0.6630f + 0.1277f, 0.8587f)    // the door
    }
}

/**
 * The Qibla tab: the bearing to the Kaaba from the location the app already uses, a compass dial that turns with the
 * phone, a needle that holds the qibla, and the one line that says whether the compass is reading, weak, or absent.
 */
@Composable
fun QiblaScreen(settings: AppSettings, compass: CompassState? = null) {
    val live = rememberCompass().value
    val state = compass ?: live
    val loc = settings.activeLocation
    val bearing = Qibla.bearing(loc.latitude, loc.longitude)
    val heading = if (state.hasSensor) state.heading?.toDouble() else null
    // His alignment ramp, read from KaabaMark: the mark reaches full colour inside 2 degrees of the bearing and is
    // back to plain grey by 5, so t = coerceIn(1 - (|delta| - 2) / 3, 0, 1). It only runs while a heading exists,
    // which is his own gate: with no compass reading his mark stays grey.
    val delta = heading?.let { h -> val d = Math.abs(Qibla.normalize(bearing - h)); Math.min(d, 360.0 - d).toFloat() }
    val alignT = if (delta == null) 0f else (1f - (delta - 2f) / 3f).coerceIn(0f, 1f)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 14.dp, end = 14.dp, top = 36.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        Text("القبلة", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        // His title ink starts at y101 and his mark at y230; ours sat 52 px high on the mark, so the gap between the
        // two carries the difference and the title stays where his is.
        Spacer(Modifier.height(26.dp))
        // His dial centre sits 561 px down the screen, which at this grid puts the canvas top 115.5 dp down and
        // leaves 36.5 dp for the mark and its two gaps. Ours measured 94 px low with a 44 dp mark and 40 dp of gaps.
        Spacer(Modifier.height(2.dp))
        // v31 draws the Kaaba mark above the dial, in its own two-stroke drawing.
        KaabaMark(modifier = Modifier.size(46.dp), alignT = alignT, dark = dark)
        // v31 sizes the dial at a fixed 330dp rather than stretching it.
        CompassDial(
            bearing = bearing,
            heading = heading,
            modifier = Modifier.size(330.dp)
        )
        // His readout sits 267 px below the foot of the ring; ours sat 191 px below it.
        Spacer(Modifier.height(30.dp))
        Text(qiblaDegreesText(heading ?: bearing, settings.arabicDigits), fontSize = 40.sp, color = MaterialTheme.colorScheme.onSurface)
        Text(
            "من الشمال الحقيقي",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        // The place the bearing is measured from, under the readout, as v31 shows it.
        Text(
            loc.name,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(18.dp))
        Text(
            qiblaStatusText(state),
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * The dial: a ring, its four cardinal words, and a needle that points at the qibla. The ring turns with the phone
 * while the needle holds the qibla; with no compass reading the ring stays north-up and the needle simply shows the
 * qibla from true north.
 */
@Composable
private fun CompassDial(bearing: Double, heading: Double?, modifier: Modifier = Modifier) {
    val ring = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    // His ticks measure #B8C2C1 on the dial face #0B2740, which is the muted grey at 0.90, not 0.6.
    val tick = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.90f)
    // His arrow is a solid #C49A3A, 3,966 px in the capture; the primary colour we used was the dark glow #E6C77A.
    val needleColor = Color(0xFFC49A3A)
    // His cardinal words are #CBD3CF, the muted grey, not the cream onSurface.
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val dialFill = MaterialTheme.colorScheme.surface
    Canvas(modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        // His ring measures 428 px across on the 720 px grid (radius 214 px of the 660 px box = 0.324), ours 398 at
        // 0.30. His ring centre sits 638 px down the screen; ours sat at 567, so the mark above it is 46 dp, not 32.
        val radius = size.minDimension * 0.324f
        // v31 fills the dial with the card colour, so the ring reads as a face rather than an outline on the page.
        drawCircle(dialFill, radius = radius, center = center)
        drawCircle(ring, radius = radius, center = center, style = Stroke(width = 1.5.dp.toPx()))

        // The ring and its cardinal words turn by the compass heading; with no heading they stay north-up.
        // The same folded reading the line above prints, so the ring and the number can never disagree.
        rotate(degrees = -(com.meeqat.prayer.domain.Qibla.normalize(heading ?: 0.0)).toFloat(), pivot = center) {
            // His dial carries a tick every 10 degrees, the 30-degree ones longer: on the 214 px ring the long
            // marks run r175..208 (0.818..0.973) and the short ones r191..208 (0.893..0.973), 5 px and 2 px wide.
            for (deg in 0 until 360 step 10) {
                val long = deg % 30 == 0
                val inner = radius * if (long) 0.818f else 0.893f
                val outer = radius * 0.973f
                val a = Math.toRadians(deg.toDouble())
                val dx = kotlin.math.sin(a).toFloat()
                val dy = -kotlin.math.cos(a).toFloat()
                drawLine(
                    color = tick,
                    start = Offset(center.x + dx * inner, center.y + dy * inner),
                    end = Offset(center.x + dx * outer, center.y + dy * outer),
                    strokeWidth = if (long) 2.dp.toPx() else 1.dp.toPx()
                )
            }
            val paint = android.graphics.Paint().apply {
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
                // His شمال is 46x23 px; ours at 0.09 of the box was 105x47.
                // His شمال box is 48x45 px, ours at 0.045 of the box measured 53x46.
                textSize = size.minDimension * 0.041f
                color = labelColor.toArgb()
            }
            // His cardinal words sit outside the ring: on the dial's centre row his ink has separate marks 236 px
            // from the centre with his ring ending at 214, and his dial's ink reaches 253 px above and below the
            // centre. At 0.83 of the radius they were inside and left the dial 39 px narrower than his.
            // At 1.15 his words sat 5 px further out than his: his شمال box top is y385, 253 px above the dial
            // centre, and the box is 45 px tall.
            val labelRadius = radius * 1.13f
            // His cardinal words turn with the dial rather than standing upright: شرق and غرب read sideways and
            // جنوب upside down, so each word is rotated by its own angle about its place on the ring.
            listOf(0.0 to "شمال", 90.0 to "شرق", 180.0 to "جنوب", 270.0 to "غرب").forEach { (deg, label) ->
                val a = Math.toRadians(deg)
                val x = center.x + (kotlin.math.sin(a) * labelRadius).toFloat()
                val y = center.y - (kotlin.math.cos(a) * labelRadius).toFloat()
                rotate(degrees = deg.toFloat(), pivot = Offset(x, y)) {
                    drawContext.canvas.nativeCanvas.drawText(label, x, y + paint.textSize / 3f, paint)
                }
            }
        }

        // The needle: a thin shaft from the centre, and a wide gold head at its far end, with a pale dot at the centre.
        rotate(degrees = Qibla.needleDegrees(bearing, heading ?: 0.0).toFloat(), pivot = center) {
            val tip = radius * 0.95f
            val neck = radius * 0.52f
            val half = radius * 0.13f
            drawLine(
                color = needleColor,
                start = center,
                end = Offset(center.x, center.y - neck),
                strokeWidth = 3.dp.toPx()
            )
            val head = Path().apply {
                moveTo(center.x, center.y - tip)
                lineTo(center.x - half, center.y - neck)
                lineTo(center.x + half, center.y - neck)
                close()
            }
            drawPath(head, color = needleColor)
            drawCircle(Color(0xFFFBF6E9), radius = 4.dp.toPx(), center = center)
        }
    }
}
