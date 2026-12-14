package com.meeqat.prayer.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.domain.Formatting
import com.meeqat.prayer.domain.NextTarget
import com.meeqat.prayer.domain.Prayer
import com.meeqat.prayer.domain.PrayerCalculator
import com.meeqat.prayer.domain.SkyPosition
import com.meeqat.prayer.notify.AlarmScheduler
import com.meeqat.prayer.notify.NotificationHelper
import com.meeqat.prayer.ui.theme.MeeqatColors
import kotlinx.coroutines.delay
import java.time.ZonedDateTime

/** Ticks once per second, only while the screen is visible (STARTED), so no background work is done. */
@Composable
fun rememberNow(): State<ZonedDateTime> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember { mutableStateOf(ZonedDateTime.now(PrayerCalculator.CAIRO)) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val n = ZonedDateTime.now(PrayerCalculator.CAIRO)
                state.value = n
                delay(1000L - (n.nano / 1_000_000L))
            }
        }
    }
    return state
}

@Composable
fun HomeScreen(
    s: AppSettings,
    onLocation: () -> Unit, onSettings: () -> Unit, onNotifications: () -> Unit, onFajr: () -> Unit,
    /** Writes the user's own Hijri correction (whole days, -2..+2) after he taps the date on the card. */
    onHijriOffset: (Int) -> Unit = {},
    /**
     * The moment the screen draws. Null is the phone's own clock, which is what ships; a test passes a fixed moment to
     * photograph the same screen on a Friday and on an ordinary day.
     */
    nowOverride: java.time.ZonedDateTime? = null
) {
    val ticking by rememberNow()
    val now = nowOverride ?: ticking
    // Tapping the dates opens his own correction of the Hijri day; the card itself stays plain text.
    var showHijriDialog by remember { mutableStateOf(false) }
    val loc = s.activeLocation
    // Pure arithmetic (microseconds); recomputed every tick so the switch to the next prayer is exact.
    // The countdown points at the next of the seven times, sunrise included, so the screen and the widget agree.
    val next = NextTarget.compute(loc.latitude, loc.longitude, now, s.asr)
    val today = next.today
    val dg = s.arabicDigits
    // The sky walks the full arc from real times. Yesterday's table matters because after midnight
    // the current night began at yesterday's maghrib; one shared position function (SkyPosition.at)
    // drives this card now and the home-screen widgets later.
    val yesterday = remember(today.date) {
        PrayerCalculator.calculate(loc.latitude, loc.longitude, today.date.minusDays(1), PrayerCalculator.CAIRO, s.asr)
    }
    val tomorrow = remember(today.date) {
        PrayerCalculator.calculate(loc.latitude, loc.longitude, today.date.plusDays(1), PrayerCalculator.CAIRO, s.asr)
    }
    // The sky is computed once a minute, not on every tick: astronomy has no place in a per-frame draw, and a
    // minute of drift is invisible on the card. Crossing midnight or coming back from the background picks up at once.
    val skyMinute = now.withSecond(0).withNano(0)
    val skyScene = remember(skyMinute, loc.latitude, loc.longitude, s.skyStyle, today.date) {
        com.meeqat.prayer.domain.SkyScene.at(skyMinute, loc.latitude, loc.longitude, yesterday, today, tomorrow, s.skyStyle)
    }
    val remaining = java.time.Duration.between(now, next.at).let { if (it.isNegative) java.time.Duration.ZERO else it }

    // v31 flips the whole hero card at 40% scroll: dark blue while the page sits at the top, cream once it moves.
    val scroll = rememberScrollState()
    val nearTop = scroll.maxValue == 0 || scroll.value.toFloat() / scroll.maxValue < 0.4f
    Column(
        // The system-bar insets are the shell's job now (MeeqatShell pads for the status bar and the navigation area),
        // so this screen only pads its own content. His capture draws the title 48 px below the status bar, which is
        // what the shell's top inset produces on the phone.
        Modifier.fillMaxSize()
            .verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header: v31 shows only the word «ميقات», centred across the top, in the same gold as the rest of its
        // accents (#C59A3B on his dark theme), 10dp above and 2dp below.
        Text("ميقات", modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
            color = androidx.compose.ui.graphics.Color(0xFFC59A3B), fontSize = 32.sp,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge)

        // Stop button: visible only while an adhan/iqama sound is playing. Stops the sound only; schedule and settings stay.
        val adhanPlaying by com.meeqat.prayer.notify.AdhanPlayState.playing.collectAsState()
        if (adhanPlaying) {
            val hctx = androidx.compose.ui.platform.LocalContext.current
            Button(onClick = {
                runCatching {
                    hctx.startService(Intent(hctx, com.meeqat.prayer.notify.AdhanService::class.java)
                        .setAction(com.meeqat.prayer.notify.NotificationHelper.ACTION_STOP_ADHAN))
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("إيقاف الأذان الآن") }
        }

        PermissionBanners(onNotifications)

        // The card he drew: one rounded card. The title sits at its top right inside the card, over the sky; the sky
        // takes the top of the card; the coming prayer is centred under it; and the two dates sit at the bottom of the
        // card, Hijri on the right and Gregorian on the left. There is no location line on the card any more.
        // His own capture of v31, at the top of the home page, in the light theme: the card body under the sky is
        // cream #F7F1E1 with near-black text, not the dark blue this used to switch to while the page sat at the top.
        // Measured on that capture: body #F7F1E1, and the dark set is kept only for the dark theme.
        val darkHero = com.meeqat.prayer.ui.theme.isDarkTheme(s.theme)
        val heroBody = if (darkHero) Color(0xFF082E47) else Color(0xFFF7F1E1)
        val heroName = if (darkHero) Color(0xFFFBF6E9) else Color(0xFF14201F)
        val heroTime = if (darkHero) Color(0xFFFBF6E9).copy(alpha = 0.95f) else Color(0xFF2C3835)
        val heroLabel = if (darkHero) Color(0xFFE6C77A) else Color(0xFF4C3A0C)
        val heroGold = if (darkHero) Color(0xFFE6C77A) else Color(0xFF6A4708)
        val heroMuted = if (darkHero) Color(0xFFFBF6E9).copy(alpha = 0.75f) else Color(0xFF3C4A45)
        val heroDate = if (darkHero) Color(0xFFFBF6E9).copy(alpha = 0.9f) else Color(0xFF35403C)
        // «ميقات» sits on the sky itself, so its colour follows the sky, not the card: dark ink on a light sky,
        // cream on a dark one.
        val heroTitle = if (skyTopColor(skyScene, nearTop).luminance() > 0.4f) Color(0xFF14201F) else Color(0xFFFBF6E9)

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(heroBody).testTag("hero_card")
        ) {
            Box(Modifier.fillMaxWidth()) {
                SkyCard(
                    scene = skyScene,
                    modifier = Modifier.fillMaxWidth(), height = 128.dp, fadeTo = heroBody
                )
                Text(
                    "ميقات",
                    color = heroTitle,
                    style = MaterialTheme.typography.titleMedium,
                    // TopStart, not TopEnd: the app lays out right to left, so start is the physical right, which is
                    // where the drawing puts the title. TopEnd would put it on the left in this layout direction.
                    modifier = Modifier.align(Alignment.TopStart).padding(14.dp).testTag("brand_label")
                )
            }
            Column(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("الصلاة القادمة", color = heroLabel, style = MaterialTheme.typography.bodyMedium)
                Text(next.prayer.displayName(now), color = heroName,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp))
                Text(
                    Formatting.time(next.at, s.use24Hour, dg) + if (next.isTomorrow) " (غدًا)" else "",
                    color = heroTime,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp)
                )
                if (s.showCountdown) {
                    Spacer(Modifier.size(4.dp))
                    Text(
                        Formatting.countdown(remaining, dg), color = heroGold,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 30.sp, fontWeight = FontWeight.Bold),
                        textAlign = TextAlign.Center
                    )
                    Text("متبقي", color = heroMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
            // The two dates at the bottom of the card: Hijri on the right, Gregorian on the left, plain text with no box.
            Row(
                Modifier.fillMaxWidth()
                    .clickable { showHijriDialog = true }
                    .testTag("hero_dates")
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    Formatting.hijri(now.toLocalDate(), dg, s.hijriOffsetDays) ?: "التاريخ الهجري غير متاح",
                    color = heroDate, style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.weight(1f))
                Text(
                    Formatting.gregorian(now.toLocalDate(), dg),
                    color = heroDate, style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // Daily schedule
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        ) {
            Column(Modifier.padding(vertical = 6.dp)) {
                // v31's highlighted row is one gold wash in both themes: its palette gold #C49A3A at 18% alpha,
                // which is what the smali does (copy(alpha = 0.18f) on a()), landing on #F4EBD4 over his light card
                // #FFFDF6 and on #2C3C3E over his dark one #0B2740. The name and the time are the theme's own
                // colours, the ink #14201F and the gold #8A6A1C in light, the cream #FBF6E9 and the light gold
                // #E6C77A in dark, so the wash is the only part that changes. The dot is the gold #C49A3A in both.
                // Hardcoding the light cream is what left his name near white on cream in the dark theme.
                val rowFill = Color(0xFFC49A3A).copy(alpha = 0.18f)
                for (p in Prayer.entries) {
                    val highlighted = !next.isTomorrow && p == next.prayer
                    // v31's row: 10dp padding all round, a 10dp dot in the primary colour for the current
                    // prayer and nothing at all otherwise, no row background, name at 19sp.
                    Row(
                        // His time starts 4 px further in and his name ends 4 px further out, which is 2 dp a
                        // side: 20 dp of inset, not 18. His rows are also 8 px taller: row 1 starts at y1034 and
                        // row 2 at y1204, 170 px apart, against our 162, so the vertical padding is 4 dp.
                        // His highlighted fill also reaches 4 px (2 dp) closer to the card on every side than
                        // ours did: his box is x48-670 y994-1112 against our x52-666 y998-1108. The 2 dp moved
                        // out of the outer padding and into the inner one, so the fill grows and the text, the
                        // time and the dot stay exactly where they measured.
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                            .testTag("prayer_row_${p.name}")
                            .clip(RoundedCornerShape(14.dp))
                            // The gold wash above with the gold dot #C49A3A, both read from his v31.
                            .background(if (highlighted) rowFill else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable(enabled = p == Prayer.FAJR || p == Prayer.FAJR_STANDARD, onClick = onFajr)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(
                                if (highlighted) Color(0xFFC49A3A) else androidx.compose.ui.graphics.Color.Transparent
                            )
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                // Friday: the Dhuhr row reads «الجمعة», from today's real date.
                                p.displayName(now),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    // His «الفجر» ink is 75x64 px and «الفجر الصادق» 189x64; ours at 19sp measured
                                    // 83x72 and 211x72, so the name is 17sp. The time stays 19sp, it already
                                    // measured the same 120x72 on both.
                                    fontSize = 17.sp,
                                    fontWeight = if (p == Prayer.SUNRISE) FontWeight.Normal else FontWeight.SemiBold
                                ),
                                color = if (p == Prayer.SUNRISE && !highlighted) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.onSurface
                            )
                            if (p == Prayer.FAJR || p == Prayer.FAJR_STANDARD) {
                                Text(
                                    if (s.alertActive(p)) "التنبيه والأذان: مفعّل" else "التنبيه والأذان: متوقف",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            Formatting.time(today[p], s.use24Hour, dg),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp),
                            color = if (highlighted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Spacer(Modifier.size(12.dp))
    }
    if (showHijriDialog) {
        val shown = Formatting.hijri(now.toLocalDate(), s.arabicDigits, s.hijriOffsetDays) ?: ""
        AlertDialog(
            onDismissRequest = { showHijriDialog = false },
            title = { Text("التاريخ الهجري") },
            text = {
                Column {
                    Text("التاريخ الآن: $shown", style = MaterialTheme.typography.bodyMedium)
                    Text("إن كان تاريخ بلدك يختلف يومًا عن حساب أم القرى فصحّحه من هنا. التصحيح يظهر في الرئيسية وفي الويدجت.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { showHijriDialog = false }) { Text("تم") }
            },
            dismissButton = {
                Column {
                    listOf(-2 to "قبل يومين", -1 to "قبل يوم", 0 to "اليوم", 1 to "بعد يوم", 2 to "بعد يومين").forEach { (d, label) ->
                        TextButton(onClick = { onHijriOffset(d); showHijriDialog = false }) {
                            Text(label + if (s.hijriOffsetDays == d) " ✓" else "")
                        }
                    }
                }
            }
        )
    }
}

@Composable
fun PermissionBanners(onNotifications: () -> Unit) {
    val ctx = LocalContext.current
    val canNotify = NotificationHelper.canPost(ctx)
    val exact = AlarmScheduler(ctx).canScheduleExact()
    if (!canNotify || !exact) {
        Card(
            Modifier.fillMaxWidth().clickable(onClick = onNotifications),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("التنبيهات تحتاج إعدادًا", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (!canNotify) "إذن الإشعارات غير ممنوح، فلن تصلك تنبيهات الصلاة. اضغط للإعداد."
                    else "إذن المنبّهات الدقيقة غير ممنوح، وقد تتأخر التنبيهات. اضغط للإعداد.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
