package com.meeqat.prayer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.meeqat.prayer.R
import com.meeqat.prayer.data.ThemeMode

object MeeqatColors {
    val Teal = Color(0xFF0E4A47)
    /** His accent, read from his own v31 dex (0xff14496e appears once, 0xff14486c not at all): pills, accent text
     *  and the current-location label. An earlier value here, #14486C, was two units out because it came from a
     *  screenshot rather than from his code. */
    val Blue = Color(0xFF14496E)
    /** The colour of a permission dot that is already granted: his dex carries it as its own value beside the accent. */
    val DotGranted = Color(0xFF1E6A96)
    val TealDeep = Color(0xFF082E2C)
    val TealSoft = Color(0xFF1C6B66)
    val Ivory = Color(0xFFFBF6E9)
    val IvoryDim = Color(0xFFF1EAD6)
    val Gold = Color(0xFFC49A3A)
    val GoldLight = Color(0xFFE6C77A)
    val Ink = Color(0xFF14201F)

    // The home hero card in light mode: a cream panel with dark text. Before this the panel was TealDeep in both
    // themes, so the card still read dark in light mode. Every colour below was chosen against HeroLightBody and
    // its contrast ratio is recorded next to it (WCAG 2.1, normal text needs 4.5:1).
    val HeroLightBody = Color(0xFFF7F1E1)
    val HeroLightInk = Color(0xFF14201F)    // prayer name
    val HeroLightSub = Color(0xFF2C3835)    // prayer time
    val HeroLightMuted = Color(0xFF3C4A45)  // «متبقي»: was a pale olive that vanished on cream
    val HeroLightGold = Color(0xFF6A4708)   // countdown: one deep bronze, not the muddy olive-gold
    val HeroLightLabel = Color(0xFF4C3A0C)  // «الصلاة القادمة»
    val HeroLightDate = Color(0xFF35403C)   // the two date lines
    /** The hairline that separates a card from the page in the light theme; the dark theme keeps its own outline. */
    val LightCardLine = Color(0xFFDCCDAE)
}

private val LightScheme = lightColorScheme(
    // His build's own scheme: the accent is the dark blue #14496E, which is the value in his own v31 dex. The
    // onboarding pill «تحديد موقعي تلقائيًا», the location pill «استخدم موقعي الحالي», the «تحديد تلقائي (GPS)» text
    // and the «الموقع الحالي» label all render #14496E on his phone and on the emulator running his APK.
    // An earlier note here said #0E4A47 teal; that reading came from a run whose walk was stuck on one screen, so
    // both panels of the pair were the same build. This one is measured from his app alone.
    primary = MeeqatColors.Blue, onPrimary = MeeqatColors.Ivory,
    primaryContainer = MeeqatColors.TealSoft, onPrimaryContainer = MeeqatColors.Ivory,
    secondary = Color(0xFF8A6A1C), onSecondary = Color.White,
    tertiary = MeeqatColors.Gold,
    background = MeeqatColors.Ivory, onBackground = MeeqatColors.Ink,
    surface = Color(0xFFFFFDF6), onSurface = MeeqatColors.Ink,
    surfaceVariant = MeeqatColors.IvoryDim, onSurfaceVariant = Color(0xFF3F4B47),
    // A warm hairline rather than a cool grey: the card edges read against the ivory page without changing the palette.
    outline = Color(0xFFDCCDAE), error = Color(0xFFB3261E)
)

private val DarkScheme = darkColorScheme(
    // v31's dark scheme: gold on a blue-navy page (#06192B), surface #0B2740, container #123A55.
    primary = MeeqatColors.GoldLight, onPrimary = Color(0xFF082E47),
    primaryContainer = Color(0xFF1E6A96), onPrimaryContainer = MeeqatColors.Ivory,
    secondary = MeeqatColors.GoldLight, onSecondary = Color(0xFF082E47),
    tertiary = MeeqatColors.Gold,
    background = Color(0xFF06192B), onBackground = MeeqatColors.Ivory,
    surface = Color(0xFF0B2740), onSurface = MeeqatColors.Ivory,
    surfaceVariant = Color(0xFF123A55), onSurfaceVariant = Color(0xFFCBD3CF),
    outline = Color(0xFF6E8AA3), error = Color(0xFFF2B8B5)
)

@OptIn(ExperimentalTextApi::class)
private fun cairo(weight: FontWeight) = Font(
    R.font.cairo, weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

val CairoFamily = FontFamily(
    cairo(FontWeight.Normal), cairo(FontWeight.Medium), cairo(FontWeight.SemiBold), cairo(FontWeight.Bold)
)

private fun typography(): Typography {
    val base = Typography()
    fun TextStyle.c() = copy(fontFamily = CairoFamily)
    return Typography(
        displayLarge = base.displayLarge.c(), displayMedium = base.displayMedium.c(), displaySmall = base.displaySmall.c(),
        headlineLarge = base.headlineLarge.c(), headlineMedium = base.headlineMedium.c(), headlineSmall = base.headlineSmall.c(),
        titleLarge = base.titleLarge.c().copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.c().copy(fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.c(),
        bodyLarge = base.bodyLarge.c().copy(fontSize = 17.sp, lineHeight = 26.sp),
        bodyMedium = base.bodyMedium.c().copy(fontSize = 15.sp, lineHeight = 23.sp),
        bodySmall = base.bodySmall.c().copy(fontSize = 13.sp, lineHeight = 19.sp),
        labelLarge = base.labelLarge.c(), labelMedium = base.labelMedium.c(), labelSmall = base.labelSmall.c()
    )
}

/** Whether a stored mode means the dark palette right now; «حسب النظام» asks the phone. */
@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun MeeqatTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isDarkTheme(mode)) DarkScheme else LightScheme, typography = typography(), content = content)
}
