package com.meeqat.prayer.widget

import android.content.Context
import android.content.res.Configuration
import com.meeqat.prayer.R
import com.meeqat.prayer.data.ThemeMode

/**
 * The colours of one widget card, chosen by the widget's own theme setting.
 *
 * RemoteViews cannot follow a setting through resources: a colour written in the layout follows the SYSTEM's night mode,
 * never the app's choice. So every colour the card draws is handed to the view at render time from here, and the card
 * follows [ThemeMode] whichever way the phone itself is set.
 *
 * The two palettes are one design in two lights. The light card does not reuse the dark gold: #E6C77A is 1.6:1 on the
 * ivory card and unreadable as text, so the light card keeps a deeper gold for text and the warmer gold for the star,
 * which is a mark and not words.
 */
class WidgetPalette(
    /** True for the dark card: the icon set and the star are drawn in the matching colours. */
    val dark: Boolean,
    /** The card's rounded shape, set as the root view's background resource. */
    val card: Int,
    /** Times, the countdown and the card's strongest text. */
    val on: Int,
    /** Names, labels, «ص/م» and the location. */
    val soft: Int,
    /** The coming prayer's name, time and meridiem, and the Hijri date. */
    val gold: Int,
    /** The hairline above the seven rows of the tall card. */
    val divider: Int,
    /** The four-pointed star under the last adhan that was called. */
    val star: Int,
    /** The countdown track's unfilled bar, its gold fill and the dot at the fill's head, one drawable per palette. */
    val track: Int,
    val fill: Int,
    val dot: Int,
    /** The seven prayer icons, plain and gold, in the card's order. */
    val icons: IntArray,
    val iconsGold: IntArray
) {
    companion object {
        private val PLAIN = intArrayOf(
            R.drawable.ic_p_fajr, R.drawable.ic_p_sadiq, R.drawable.ic_p_shuruq, R.drawable.ic_p_dhuhr,
            R.drawable.ic_p_asr, R.drawable.ic_p_maghrib, R.drawable.ic_p_isha
        )
        private val PLAIN_GOLD = intArrayOf(
            R.drawable.ic_p_fajr_gold, R.drawable.ic_p_sadiq_gold, R.drawable.ic_p_shuruq_gold,
            R.drawable.ic_p_dhuhr_gold, R.drawable.ic_p_asr_gold, R.drawable.ic_p_maghrib_gold, R.drawable.ic_p_isha_gold
        )
        private val PLAIN_LIGHT = intArrayOf(
            R.drawable.ic_p_fajr_lt, R.drawable.ic_p_sadiq_lt, R.drawable.ic_p_shuruq_lt, R.drawable.ic_p_dhuhr_lt,
            R.drawable.ic_p_asr_lt, R.drawable.ic_p_maghrib_lt, R.drawable.ic_p_isha_lt
        )
        private val PLAIN_LIGHT_GOLD = intArrayOf(
            R.drawable.ic_p_fajr_ltgold, R.drawable.ic_p_sadiq_ltgold, R.drawable.ic_p_shuruq_ltgold,
            R.drawable.ic_p_dhuhr_ltgold, R.drawable.ic_p_asr_ltgold, R.drawable.ic_p_maghrib_ltgold,
            R.drawable.ic_p_isha_ltgold
        )

        private val DARK = WidgetPalette(
            dark = true,
            card = R.drawable.widget_bg_dark,
            on = 0xFFFBF6E9.toInt(),
            soft = 0xFFB9C6C2.toInt(),
            gold = 0xFFE6C77A.toInt(),
            divider = 0x22E6C77A,
            star = R.drawable.ic_star4,
            track = R.drawable.w_track_dk,
            fill = R.drawable.w_fill_dk,
            dot = R.drawable.w_dot_dk,
            icons = PLAIN,
            iconsGold = PLAIN_GOLD
        )

        private val LIGHT = WidgetPalette(
            dark = false,
            card = R.drawable.widget_bg_light,
            on = 0xFF14201F.toInt(),
            soft = 0xFF4A5654.toInt(),
            gold = 0xFF8A6A1C.toInt(),
            divider = 0x268A6A1C,
            star = R.drawable.ic_star4_lt,
            track = R.drawable.w_track_lt,
            fill = R.drawable.w_fill_lt,
            dot = R.drawable.w_dot_lt,
            icons = PLAIN_LIGHT,
            iconsGold = PLAIN_LIGHT_GOLD
        )

        /** The palette for a stored mode; «حسب النظام» is read from the phone at the moment of drawing. */
        fun of(ctx: Context, mode: ThemeMode): WidgetPalette = if (isDark(ctx, mode)) DARK else LIGHT

        fun isDark(ctx: Context, mode: ThemeMode): Boolean = when (mode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }
}
