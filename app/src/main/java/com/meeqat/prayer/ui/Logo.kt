package com.meeqat.prayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.meeqat.prayer.ui.theme.MeeqatColors

/** ميقات mark: a half sun rising over a horizon line with three light rays. Same geometry as the launcher icon. */
@Composable
fun MeeqatMark(size: Dp = 40.dp, sun: Color = MeeqatColors.Ivory, gold: Color = MeeqatColors.GoldLight, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 56f  // design grid 56 x 56
        val cx = 28f * u
        val horizonY = 38f * u
        val r = 14f * u
        val path = Path().apply {
            moveTo(cx - r, horizonY - 2f * u)
            arcTo(androidx.compose.ui.geometry.Rect(cx - r, horizonY - 2f * u - r, cx + r, horizonY - 2f * u + r), 180f, 180f, false)
            close()
        }
        drawPath(path, sun)
        val sw = 2.6f * u
        fun ray(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(gold, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), strokeWidth = sw, cap = StrokeCap.Round)
        ray(28f, 14f, 28f, 8f)
        ray(40.5f, 21f, 45f, 16.5f)
        ray(15.5f, 21f, 11f, 16.5f)
        drawLine(gold, Offset(8f * u, horizonY + 1.2f * u), Offset(48f * u, horizonY + 1.2f * u), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(gold.copy(alpha = 0.55f), Offset(17f * u, horizonY + 7f * u), Offset(39f * u, horizonY + 7f * u), strokeWidth = sw, cap = StrokeCap.Round)
    }
}
