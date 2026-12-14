package com.meeqat.prayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke

/** One tab of the bar, in the order and wording the shipped build uses. */
data class BarItem(val route: String, val label: String)

/**
 * «الرئيسية», «القبلة», «التنبيهات», «الإعدادات» — the four tabs, qibla second. The first one used to read
 * «الصفحة الرئيسية», which does not fit a quarter of a 320dp bar and wrapped and clipped on his 32-bit phone.
 */
val BarItems = listOf(
    BarItem(Routes.HOME, "الرئيسية"),
    BarItem(Routes.QIBLA, "القبلة"),
    BarItem(Routes.NOTIFICATIONS, "التنبيهات"),
    BarItem(Routes.SETTINGS, "الإعدادات")
)

/**
 * The bar that carries the four tabs. v31's shape, read from its code: a 1dp divider at 45% across
 * the top, a 72dp row, four equal cells, the selected one tinted gold (#7E5F25 in light, #E1C28C in
 * dark) and the rest in onSurfaceVariant. No Material indicator pill.
 */
@Composable
fun HomeBottomBar(current: String?, onSelect: (String) -> Unit, bottomInset: Dp = 0.dp) {
    // The theme, not the accent: our light theme's primary is the blue #14486C, whose luminance is low enough to
    // read as a dark theme here, which painted the active tab in the dark theme's tan on a cream bar.
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    val selectedTint = if (dark) androidx.compose.ui.graphics.Color(0xFFE1C28C) else androidx.compose.ui.graphics.Color(0xFF7E5F25)
    // The bar sits above the system navigation area: the shell passes the height of that area in, so the on-screen
    // back/home buttons or the gesture pill can never land on top of the labels.
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .testTag("bottom_bar")
    ) {
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
        // 72dp is the floor, not the size: on a phone with a large system font the labels need more room, and a fixed
        // height would cut them. The row takes the tallest cell instead.
        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp)) {
            BarItems.forEach { item ->
                val selected = current == item.route
                val tint = if (selected) selectedTint else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier.weight(1f).heightIn(min = 72.dp).testTag("tab_${item.route}").clickable { onSelect(item.route) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    when (item.route) {
                        Routes.HOME -> HomeMark(24.dp, tint)
                        Routes.QIBLA -> QiblaMark(24.dp, tint, tint)
                        // The label under the icon is already read out, so the icon carries no description of its
                        // own: with one, every tab was announced twice.
                        Routes.NOTIFICATIONS -> Icon(Icons.Filled.Notifications, contentDescription = null, tint = tint)
                        else -> Icon(Icons.Filled.Settings, contentDescription = null, tint = tint)
                    }
                    // His tab item carries a 4 dp gap between the mark and the label: measured on his capture the
                    // icon sits 29 px below the bar top and the label 36 px above its foot, and without the gap
                    // ours read 33 and 40.
                    Spacer(Modifier.height(4.dp))
                    Text(
                        item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                    )
                }
            }
        }
        if (bottomInset > 0.dp) Spacer(Modifier.height(bottomInset))
    }
}

/**
 * The home tab's mark, read out of v31 (HomeBar.kt:123, drawn on a Canvas): a roof from (0.10,0.46)
 * up to (0.50,0.14) and down to (0.90,0.46), and a box from (0.22,0.44) down to 0.84 and across to
 * (0.78,0.44), both stroked at 0.09 of the canvas width with round ends.
 */
@Composable
fun HomeMark(size: Dp = 24.dp, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        // His mark carries more ink than v31's 0.09 stroke does through this renderer: 483 px against 376 at the
        // same 45x64 box, so the stroke is scaled to match the ink rather than the note.
        val stroke = Stroke(width = 0.098f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val roof = Path().apply {
            moveTo(0.10f * s, 0.46f * s); lineTo(0.50f * s, 0.14f * s); lineTo(0.90f * s, 0.46f * s)
        }
        drawPath(roof, tint, style = stroke)
        val walls = Path().apply {
            moveTo(0.22f * s, 0.44f * s); lineTo(0.22f * s, 0.84f * s)
            lineTo(0.78f * s, 0.84f * s); lineTo(0.78f * s, 0.44f * s)
        }
        drawPath(walls, tint, style = stroke)
    }
}

/**
 * The qibla tab's mark, read out of v31 (HomeBar.kt:144): a circle at 0.42 of the canvas width
 * stroked at 0.06, four ticks from the circle inward to 0.72 of that radius at 0, 90, 180 and 270
 * degrees, and a filled diamond needle reaching 0.66 of the radius up and down and 0.22 sideways.
 */
@Composable
fun QiblaMark(size: Dp = 24.dp, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant, needle: androidx.compose.ui.graphics.Color = tint) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val c = Offset(s / 2f, s / 2f)
        val r = 0.42f * s
        val w = 0.06f * s
        drawCircle(tint, radius = r, center = c, style = Stroke(width = w))
        for (a in listOf(0f, 90f, 180f, 270f)) {
            rotate(a, c) {
                drawLine(tint, Offset(c.x, c.y - r), Offset(c.x, c.y - 0.72f * r), strokeWidth = w, cap = StrokeCap.Round)
            }
        }
        val p = Path().apply {
            moveTo(c.x, c.y - 0.66f * r); lineTo(c.x + 0.22f * r, c.y); lineTo(c.x, c.y + 0.66f * r); close()
        }
        drawPath(p, needle)
    }
}
