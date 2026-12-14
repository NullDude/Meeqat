package com.meeqat.prayer

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.EgyptLocations
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.Place
import com.meeqat.prayer.data.PlacesDb
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Manual-selection test over the user's 19 Egyptian addresses, against the real bundled database. JVM/Robolectric (no device). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class ManualAddressReportTest {
    private data class Addr(val label: String, val gov: String, val unitContains: String, val villageName: String?, val queries: List<String>)

    private val addrs = listOf(
        Addr("الشرقية ← بلبيس ← أنشاص الرمل", "الشرقية", "بلبيس", "أنشاص الرمل", listOf("أنشاص الرمل", "انشاص الرمل", "انشاصالرمل", "إنشاص الرمل")),
        Addr("الشرقية ← الزقازيق", "الشرقية", "مركز الزقازيق", null, listOf("الزقازيق", "زقازيق")),
        Addr("الشرقية ← منيا القمح", "الشرقية", "مركز منيا القمح", null, listOf("منيا القمح", "منيا القمح")),
        Addr("الشرقية ← فاقوس", "الشرقية", "مركز فاقوس", null, listOf("فاقوس")),
        Addr("القاهرة ← مدينة نصر", "القاهرة", "أول مدينة نصر", null, listOf("مدينة نصر", "مدينه نصر")),
        Addr("القاهرة ← المعادي", "القاهرة", "المعادي", null, listOf("المعادي", "معادي")),
        Addr("القاهرة ← مصر الجديدة", "القاهرة", "مصر الجديدة", null, listOf("مصر الجديدة", "مصر الجديده")),
        Addr("الجيزة ← مدينة 6 أكتوبر", "الجيزة", "أول 6 أكتوبر", null, listOf("مدينة 6 أكتوبر", "6 أكتوبر", "السادس من اكتوبر".takeIf { false } ?: "6 اكتوبر")),
        Addr("الجيزة ← الهرم", "الجيزة", "الأهرام", null, listOf("الهرم", "الأهرام")),
        Addr("الجيزة ← العياط", "الجيزة", "مركز العياط", null, listOf("العياط", "عياط")),
        Addr("الإسكندرية ← مدينة الإسكندرية", "الإسكندرية", "", null, listOf("مدينة الإسكندرية", "الاسكندريه", "الإسكندرية")),
        Addr("الإسكندرية ← برج العرب", "الإسكندرية", "قسم برج العرب", null, listOf("برج العرب", "برجالعرب")),
        Addr("الدقهلية ← المنصورة", "الدقهلية", "مركز المنصورة", null, listOf("المنصورة", "المنصوره")),
        Addr("الغربية ← طنطا", "الغربية", "مركز طنطا", null, listOf("طنطا")),
        Addr("أسيوط ← أسيوط", "أسيوط", "مركز أسيوط", null, listOf("أسيوط", "اسيوط")),
        Addr("سوهاج ← سوهاج", "سوهاج", "مركز سوهاج", null, listOf("سوهاج")),
        Addr("أسوان ← أسوان", "أسوان", "مركز أسوان", null, listOf("أسوان", "اسوان")),
        Addr("شمال سيناء ← العريش", "شمال سيناء", "أول العريش", null, listOf("العريش")),
        Addr("مطروح ← مرسى مطروح", "مطروح", "مرسى مطروح", null, listOf("مرسى مطروح", "مرسي مطروح", "مطروح"))
    )

    private fun norm(s: String) = PlacesDb.normalize(s)
    private fun hhmm(z: java.time.ZonedDateTime) = "%02d:%02d".format(z.hour, z.minute)

    @Test fun manualSelectionReportForAllAddresses() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        PlacesDb.load(app)
        val date = LocalDate.of(2026, 12, 2)
        val cairo = PrayerCalculator.calculate(30.0444, 31.2357, date)
        val sb = StringBuilder("العنوان|قوائم|بحث|الاسم المعروض|الإحداثيات|داخل مصر|المواقيت (فجر/ظهر/عصر/مغرب/عشاء)|الاحتفاظ|ملاحظات\n")
        val seen = HashSet<Pair<Double, Double>>(); var ok = 0; var bad = 0
        var menu = 0; var search = 0
        for (a in addrs) {
            val notes = ArrayList<String>()
            // 1. menu path
            val g = PlacesDb.governorates().firstOrNull { norm(it.nameAr) == norm(a.gov) }
            var target: Place? = null
            if (g != null) {
                if (a.unitContains.isEmpty()) target = g
                else {
                    val d = PlacesDb.districts(g.id).filter { norm(it.nameAr).contains(norm(a.unitContains)) }.sortedBy { it.nameAr }
                    if (d.size > 1) notes.add("عدة وحدات: " + d.joinToString(" / ") { it.nameAr })
                    val unit = d.firstOrNull()
                    target = if (a.villageName != null && unit != null) PlacesDb.places(unit.id).firstOrNull { norm(it.nameAr) == norm(a.villageName) } else unit
                }
            }
            val menuOk = target != null && PlacesDb.governorateOf(target)?.id == g?.id
            // 2. search (every variant must find the target)
            val searchOk = target != null && a.queries.all { q -> PlacesDb.search(q).any { it.id == target.id } }
            if (!searchOk && target != null) notes.add("بحث: لم تجد بعض الصيغ: " + a.queries.filter { q -> PlacesDb.search(q).none { it.id == target.id } })
            if (menuOk) menu++; if (searchOk) search++
            if (target == null) { sb.append("${a.label}|فاشل|—|—|—|—|—|—|غير موجود في قاعدة البيانات\n"); bad++; continue }
            val loc = PlacesDb.toLocation(target)
            val inEgypt = EgyptLocations.isInEgypt(loc.latitude, loc.longitude)
            val fresh = seen.add(loc.latitude to loc.longitude)
            if (!fresh) notes.add("إحداثيات مكررة مع عنوان آخر (وحدات مختلفة قد تشترك في نفس المركز)")
            // 3. prayer times from the chosen coordinates, checked against longitude/latitude shift relative to Cairo
            val t = PrayerCalculator.calculate(loc.latitude, loc.longitude, date)
            val dDhuhr = (t.dhuhr.hour * 60 + t.dhuhr.minute) - (cairo.dhuhr.hour * 60 + cairo.dhuhr.minute)
            val expected = -4.0 * (loc.longitude - 31.2357)
            val timesOk = kotlin.math.abs(dDhuhr - expected) <= 2.5 && t.fajr.isBefore(t.sunrise) && t.dhuhr.isBefore(t.asr) && t.asr.isBefore(t.maghrib) && t.maghrib.isBefore(t.isha)
            if (!timesOk) notes.add("فرق الظهر $dDhuhr دقيقة عن القاهرة، المتوقع ${"%.1f".format(expected)}")
            // 4. persistence through the real settings store (fresh repository instance)
            runBlocking { SettingsRepository(app).update { it.copy(locationMode = LocationMode.MANUAL, manualLocation = loc) } }
            val back = runBlocking { SettingsRepository(app).current() }
            val keep = back.locationMode == LocationMode.MANUAL && back.manualLocation == loc && back.activeLocation == loc
            val ok1 = menuOk && searchOk && inEgypt && timesOk && keep
            if (ok1) ok++ else bad++
            val legacyName = mapOf("الشرقية ← الزقازيق" to "الزقازيق", "الشرقية ← منيا القمح" to "منيا القمح", "الشرقية ← فاقوس" to "فاقوس", "الجيزة ← العياط" to "العياط",
                "الإسكندرية ← مدينة الإسكندرية" to "الإسكندرية", "الإسكندرية ← برج العرب" to "برج العرب", "الدقهلية ← المنصورة" to "المنصورة", "الغربية ← طنطا" to "طنطا",
                "أسيوط ← أسيوط" to "أسيوط", "سوهاج ← سوهاج" to "سوهاج", "أسوان ← أسوان" to "أسوان", "شمال سيناء ← العريش" to "العريش", "مطروح ← مرسى مطروح" to "مرسى مطروح")[a.label]
            legacyName?.let { n -> EgyptLocations.all.firstOrNull { it.name == n }?.let { l ->
                val dk = EgyptLocations.distanceKm(l.latitude, l.longitude, loc.latitude, loc.longitude)
                notes.add("البعد عن إحداثيات المدينة في القائمة القديمة ${"%.1f".format(java.util.Locale.US, dk)} كم")
                assertTrue("${a.label}: $dk km from the known city point", dk < 20.0)
            } }
            val shown = listOf(loc.name, loc.district, loc.governorate).filter { it.isNotEmpty() }.distinct().joinToString("، ")
            sb.append("${a.label}|${if (menuOk) "ناجح" else "فاشل"}|${if (searchOk) "ناجح" else "فاشل"}|$shown|${"%.4f".format(java.util.Locale.US, loc.latitude)}, ${"%.4f".format(java.util.Locale.US, loc.longitude)}|${if (inEgypt) "نعم" else "لا"}|${hhmm(t.fajrStandard)}/${hhmm(t.dhuhr)}/${hhmm(t.asr)}/${hhmm(t.maghrib)}/${hhmm(t.isha)} ${if (timesOk) "ناجح" else "فاشل"}|${if (keep) "ناجح" else "فاشل"}|${notes.joinToString("؛ ")}\n")
        }
        sb.append("\nعدد العناوين: ${addrs.size} | ناجح كليًا: $ok | قوائم ناجحة: $menu | بحث ناجح: $search | فاشل/ناقص: $bad | إحداثيات فريدة: ${seen.size}\n")
        File("build/manual_location_report.txt").apply { parentFile.mkdirs() }.writeText(sb.toString())
        println(sb)
        assertEquals(addrs.size, ok)
    }

    @Test fun placesNotInDatabaseAreReportedAsMissingNotFaked() {
        // the database has to be loaded here too: this test must not depend on another test running first
        PlacesDb.load(ApplicationProvider.getApplicationContext<android.app.Application>())
        for (q in listOf("عزبة الاختبار الوهمية", "نجع القرية الخيالية", "كفر الشيخ المتخيل جدا", "xyzabc")) {
            val r = PlacesDb.search(q)
            assertTrue("'$q' must not match anything: ${r.map { it.nameAr }}", r.isEmpty())
            // alternatives, if any, are only similar names and are never returned by search() itself
            PlacesDb.suggestSimilar(q).forEach { assertTrue(it.kind != 'X') }
        }
        // a made-up hamlet inside a real governorate name: no result claims to be it, alternatives are admin places sharing a word
        val alt = PlacesDb.suggestSimilar("نجع الاختبار الشرقية")
        assertTrue(alt.all { PlacesDb.normalize(it.nameAr).contains("الشرقيه") || PlacesDb.normalize(it.nameEn).contains("الشرقيه") || PlacesDb.normalize(it.nameAr).contains("نجع") })
        // real small places exist where sources have them (GeoNames ezba, flagged), found by search
        val ezba = PlacesDb.search("عزبة الحناوي")
        assertTrue(ezba.isNotEmpty() && ezba.all { it.nameAr.contains("الحناوي") })
    }
}
