package com.meeqat.prayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * «عن التطبيق»: one page for what the app is, how it counts, and where its place data comes from. The three cards
 * used to sit at the bottom of Settings; their content is unchanged, only one level down, so Settings stays about
 * what the user changes and this page about what the app is.
 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(topBar = { MeeqatTopBar("عن التطبيق", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionCard("معلومات الحساب") {
                Text(
                    "الفجر الصادق: زاوية الشمس ١٦٫٣° تحت الأفق، تُحسب على جهازك مباشرة (بدون خدمة خارجية).\n" +
                        "الشروق والمغرب: مركز الشمس تحت الأفق بـ ٠٫٨٣٣°.\n" +
                        "العشاء: زاوية ١٧٫٥° (الهيئة المصرية العامة للمساحة).\n" +
                        "الظهر: الزوال + دقيقة احتياط.\n" +
                        "المنطقة الزمنية: Africa/Cairo مع التوقيت الصيفي تلقائيًا.\n" +
                        "كل الحسابات تتم على جهازك بدون إنترنت.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            SectionCard("عن التطبيق") {
                KeyValue("الإصدار", com.meeqat.prayer.BuildConfig.VERSION_NAME)
                Text("لا حسابات ولا إعلانات ولا تتبع. الإعدادات محفوظة على جهازك فقط. الخط: Cairo (رخصة SIL OFL).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionCard(com.meeqat.prayer.data.Credits.LOCATION_DATA_TITLE) {
                Text(com.meeqat.prayer.data.Credits.LOCATION_DATA, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
