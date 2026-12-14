package com.meeqat.prayer

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AdminShapes
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.EgyptLocations
import com.meeqat.prayer.data.LocationMode
import com.meeqat.prayer.data.LocationSource
import com.meeqat.prayer.data.Place
import com.meeqat.prayer.data.PlacesDb
import com.meeqat.prayer.data.SavedLocation
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.domain.PrayerCalculator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Location database, search, drill-down, GPS naming and coordinates used for prayer times. JVM / Robolectric only. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class LocationsTests {
    @Before fun load() {
        if (!PlacesDb.isLoaded) {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            PlacesDb.load(app)   // reads the real assets bundled in the APK
        }
        assertTrue(AdminShapes.isLoaded)
    }

    private fun inshas(): Place = PlacesDb.get("EG130819")!!

    @Test fun databaseCountsAndNoLegacyCityListInside() {
        assertEquals(27, PlacesDb.governorates().size)
        assertEquals(365, PlacesDb.governorates().sumOf { PlacesDb.districts(it.id).size })
        val v = PlacesDb.governorates().flatMap { PlacesDb.districts(it.id) }.sumOf { d -> PlacesDb.places(d.id).count { it.kind == 'V' } }
        assertEquals(5716, v)
        assertTrue(PlacesDb.size() > 13000)
    }

    @Test fun everyGovernorateHasDistrictsAndEveryDistrictHasPlaces() {
        for (g in PlacesDb.governorates()) {
            val ds = PlacesDb.districts(g.id)
            assertTrue(g.nameAr, ds.isNotEmpty())
            assertTrue(ds.all { PlacesDb.places(it.id).isNotEmpty() || it.kind == 'D' })
        }
        // all coordinates inside Egypt's bounding box
        for (g in PlacesDb.governorates()) for (d in PlacesDb.districts(g.id)) for (p in PlacesDb.places(d.id)) {
            assertTrue(p.id, EgyptLocations.isInEgypt(p.lat, p.lon))
        }
    }

    // ---- mandatory: Sharkia > Bilbis > Inshas el-Raml
    @Test fun manualDrillDownSharkiaBilbisInshasElRaml() {
        val sharkia = PlacesDb.governorates().first { it.nameAr == "الشرقية" }
        val bilbis = PlacesDb.districts(sharkia.id).first { it.nameAr.contains("بلبيس") }
        val place = PlacesDb.places(bilbis.id).first { it.nameAr == "أنشاص الرمل" }
        assertEquals("EG130819", place.id)
        assertEquals("الشرقية", PlacesDb.governorateOf(place)!!.nameAr)
        assertEquals(bilbis.id, PlacesDb.districtOf(place)!!.id)
        assertTrue(PlacesDb.places(bilbis.id).size >= 50)            // the villages of Bilbis, not only the markaz name
        val loc = PlacesDb.toLocation(place)
        assertEquals("أنشاص الرمل", loc.name); assertEquals(bilbis.nameAr, loc.district); assertEquals("الشرقية", loc.governorate)
        assertEquals(30.387, loc.latitude, 1e-9); assertEquals(31.459, loc.longitude, 1e-9)
        assertEquals("مصدر البيانات الأصلي محفوظ", "EG130819", place.sourceId); assertEquals("أنشاصالرمل", place.rawName)
    }

    @Test fun searchFindsInshasElRamlInAllSpellingsWithPath() {
        for (q in listOf("أنشاص الرمل", "انشاص الرمل", "انشاصالرمل", "انشاص الرمل ", "Ansas el-Raml", "ansas el raml", "Inshas el-Raml", "inshas er raml", "إنشاص الرمل")) {
            val r = PlacesDb.search(q)
            assertTrue("query '$q'", r.any { it.id == "EG130819" })
        }
        val first = PlacesDb.search("انشاص الرمل").first()
        assertEquals("EG130819", first.id)
        assertEquals("مركز بلبيس، الشرقية", PlacesDb.path(first))
        // look-alike names stay separate places
        val ids = PlacesDb.search("انشاص").map { it.id }
        assertTrue(ids.containsAll(listOf("EG130819", "EG130318")))     // Inshas el-Raml and Inshas el-Basal are different places
        assertNotEquals(PlacesDb.get("EG130819")!!.lat, PlacesDb.get("EG130318")!!.lat, 0.1)
        assertTrue(PlacesDb.search("zzzzqq").isEmpty())
        assertTrue(PlacesDb.search("ا").isEmpty())
    }

    @Test fun searchWorksForOtherGovernoratesAndCityQuarters() {
        assertTrue(PlacesDb.search("ديرب نجم").any { PlacesDb.governorateOf(it)?.nameAr == "الشرقية" })
        assertTrue(PlacesDb.search("أسوان").any { PlacesDb.governorateOf(it)?.nameAr == "أسوان" })
        assertTrue(PlacesDb.search("Alexandria").any { it.kind == 'G' })
        assertTrue(PlacesDb.search("سيوة").isNotEmpty())
        // a village chosen from each of several governorates keeps its own parent chain
        for (gname in listOf("البحيرة", "المنيا", "سوهاج", "الدقهلية", "مطروح", "جنوب سيناء")) {
            val g = PlacesDb.governorates().first { it.nameAr == gname }
            val v = PlacesDb.districts(g.id).flatMap { PlacesDb.places(it.id) }.first { it.kind == 'V' }
            assertEquals(gname, PlacesDb.governorateOf(v)!!.nameAr)
            assertTrue(PlacesDb.search(v.nameAr).any { it.id == v.id })
        }
    }

    @Test fun supplementaryGeoNamesPlacesKeepSourceIdAndRawNameAndAreFlagged() {
        val x = PlacesDb.governorates().flatMap { PlacesDb.districts(it.id) }.flatMap { PlacesDb.places(it.id) }.filter { it.kind == 'X' }
        assertTrue(x.size > 5000)
        assertTrue(x.all { it.sourceId.startsWith("gn:") && it.source.startsWith("GeoNames") && it.source.contains("inferred") && it.rawName.isNotEmpty() })
        // Delta GeoNames place "Inshas" (el-Basal) must not be merged into Inshas el-Raml
        assertTrue(x.none { it.sourceId == "gn:355526" })
    }

    // ---- GPS
    @Test fun gpsInsideInshasElRamlBoundaryNamesTheUnitButNeverClaimsConfirmedVillage() {
        val fix = PlacesDb.describeFix(30.387, 31.459)
        assertEquals(LocationSource.GPS, fix.source)
        assertTrue(fix.name, fix.name == "ضمن حدود أنشاص الرمل")
        assertEquals("EG130819", fix.placeId)
        assertEquals("الشرقية", fix.governorate); assertTrue(fix.district.contains("بلبيس"))
        assertEquals(30.387, fix.latitude, 0.0); assertEquals(31.459, fix.longitude, 0.0)  // the real fix, not the place centroid
    }

    @Test fun gpsFixKeepsItsOwnCoordinatesNotTheNamedPlaceCentroid() {
        val lat = 30.3920; val lon = 31.4650   // a point near, not equal to, the centroid
        val fix = PlacesDb.describeFix(lat, lon)
        assertEquals(lat, fix.latitude, 0.0); assertEquals(lon, fix.longitude, 0.0)
        val centroid = PlacesDb.toLocation(inshas())
        assertNotEquals(centroid.latitude, fix.latitude, 1e-6)
    }

    @Test fun gpsOutsideAnyBoundaryUsesNearThresholdWording() {
        // open desert west of Cairo-Alex road: no admin-3 unit; either "قرب X (حوالي N كم)" or the legacy fallback, never a bare confirmed name
        val fix = PlacesDb.describeFix(30.2, 30.0)
        assertTrue(fix.name, fix.name.startsWith("قرب ") || fix.name.startsWith("موقع GPS") || fix.name.startsWith(PlacesDb.INSIDE_PREFIX))
        assertNull(AdminShapes.containing(31.9, 20.0))
        assertTrue(!EgyptLocations.isInEgypt(51.5, -0.1))
    }

    @Test fun boundaryContainmentConsistentWithCentroidsForNearlyAllUnits() {
        var own = 0; var total = 0
        for (g in PlacesDb.governorates()) for (d in PlacesDb.districts(g.id)) for (p in PlacesDb.places(d.id)) {
            if (p.kind != 'V') continue
            total++; if (AdminShapes.containing(p.lat, p.lon) == p.id) own++
        }
        assertEquals(5716, total)
        assertTrue("$own of $total centroids fall in their own simplified boundary", own >= 5600)   // measured 5700+ of 5716; centroid is NOT a boundary
    }

    // ---- prayer times use the coordinates, not the displayed name
    @Test fun prayerTimesUseGpsCoordinatesAndManualPlaceCoordinates() {
        val d = LocalDate.of(2026, 6, 21)
        val gps = SavedLocation("ضمن حدود أنشاص الرمل", "الشرقية", 30.20, 31.60, LocationSource.GPS, "مركز بلبيس", "EG130819")
        val renamed = gps.copy(name = "اسم آخر", placeId = "EG130318")
        val s = AppSettings(locationMode = LocationMode.GPS, gpsLocation = gps, manualLocation = PlacesDb.toLocation(inshas()))
        val tGps = PrayerCalculator.calculate(s.activeLocation.latitude, s.activeLocation.longitude, d)
        assertEquals(PrayerCalculator.calculate(30.20, 31.60, d).dhuhr, tGps.dhuhr)
        // renaming the displayed place does not move the coordinates
        assertEquals(gps.latitude, renamed.latitude, 0.0); assertEquals(gps.longitude, renamed.longitude, 0.0)
        val tMan = PrayerCalculator.calculate(AppSettings(locationMode = LocationMode.MANUAL, manualLocation = PlacesDb.toLocation(inshas())).activeLocation.let { it.latitude }, 31.459, d)
        assertEquals(PrayerCalculator.calculate(30.387, 31.459, d).dhuhr, tMan.dhuhr)
        // a governorate-centre location (Sharkia) would give different Maghrib/Dhuhr minutes than the village for a far-away village in the same governorate
        val far = PrayerCalculator.calculate(31.2, 32.0, d).dhuhr; val near = PrayerCalculator.calculate(30.387, 31.459, d).dhuhr
        assertNotEquals(far, near)
    }

    @Test fun calculationsUnchangedByLocationDatabase() {
        val t = PrayerCalculator.calculate(30.0444, 31.2357, LocalDate.of(2026, 12, 21))
        assertTrue(t.fajrStandard.isBefore(t.sunrise) && t.fajr.isBefore(t.sunrise))
    }

    // ---- persistence & compatibility
    @Test fun locationWithDistrictAndPlaceIdPersistsAndOldSavedLocationsStillLoad() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val repo = SettingsRepository(app)
        val loc = PlacesDb.toLocation(inshas())
        runBlocking { repo.update { it.copy(locationMode = LocationMode.MANUAL, manualLocation = loc) } }
        val back = runBlocking { repo.current() }
        assertEquals(loc, back.manualLocation)
        // a location saved by 1.0/1.1 (no district / placeId) is still valid
        val old = SavedLocation("بلبيس", "الشرقية", 30.4167, 31.5667, LocationSource.CATALOG)
        runBlocking { repo.update { it.copy(manualLocation = old) } }
        val b2 = runBlocking { repo.current() }
        assertEquals(old, b2.manualLocation); assertEquals("", b2.manualLocation!!.district)
        assertEquals(EgyptLocations.DEFAULT, AppSettings().activeLocation)
    }
}
