package com.meeqat.prayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.domain.Formatting
import com.meeqat.prayer.domain.PrayerCalculator
import com.meeqat.prayer.domain.SadiqMode

/**
 * The screen behind «شرح طريقة الحساب»: v31's own short card and nothing else — one card titled «حساب اليوم» with the
 * place name in brackets, and five rows in its order: الشهر الميلادي، اليوم، طريقة الحساب، الشروق المحلي، الفجر الصادق.
 *
 * It used to carry the deduction-table explanation, the worked example and the full 36-value table. The owner replaced
 * that method with the 16.3-degree angle on 7 Dec 2026, so those sections are gone with it.
 */
@Composable
fun FajrInfoScreen(s: AppSettings, onBack: () -> Unit) {
    val now by rememberNow()
    val loc = s.activeLocation
    val today = PrayerCalculator.calculate(loc.latitude, loc.longitude, now.toLocalDate(), PrayerCalculator.CAIRO, s.asr)
    val dg = s.arabicDigits
    fun d(x: String) = Formatting.digits(x, dg)
    val angle = kotlin.math.abs(SadiqMode.angleBelowHorizon ?: SadiqMode.DEFAULT_ANGLE_BELOW_HORIZON)

    Scaffold(topBar = { MeeqatTopBar("الفجر والفجر الصادق في ميقات", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionCard("حساب اليوم (${loc.name})") {
                KeyValue("الشهر الميلادي", Formatting.monthName(today.date.monthValue))
                KeyValue("اليوم", d(today.date.dayOfMonth.toString()))
                KeyValue("طريقة الحساب", "زاوية " + d(String.format(java.util.Locale.US, "%.1f", angle)) + "° تحت الأفق")
                KeyValue("الشروق المحلي", Formatting.time(today.sunrise, s.use24Hour, dg))
                KeyValue("الفجر الصادق", Formatting.time(today.fajr, s.use24Hour, dg))
            }
        }
    }
}
