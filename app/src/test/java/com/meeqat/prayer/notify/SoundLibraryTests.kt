package com.meeqat.prayer.notify

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.data.AdhanLibrary
import com.meeqat.prayer.data.AlertSound
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.data.IqamaLibrary
import com.meeqat.prayer.data.PrayerAlert
import com.meeqat.prayer.data.SettingsRepository
import com.meeqat.prayer.data.SoundKind
import com.meeqat.prayer.data.SoundRef
import com.meeqat.prayer.data.SoundStore
import com.meeqat.prayer.domain.FajrMode
import com.meeqat.prayer.domain.Prayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class SoundLibraryTests {
    private lateinit var app: Application

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { SettingsRepository(app).reset() }
        File(app.filesDir, "custom").deleteRecursively()
    }

    @Test fun theLibraryCarriesEveryRecordingOfTheNewSetAndKeepsTheFajrOnesApart() {
        // Exactly the 25 recordings v31 ships (24 Opus files and the محمد رفعت mp3), in v31's own order.
        assertEquals(25, AdhanLibrary.all.map { it.id }.distinct().size)
        assertEquals(3, AdhanLibrary.fajr.map { it.id }.distinct().size)
        AdhanLibrary.all.forEach { assertFalse(it.nameAr, it.nameAr.contains("العوام")) }
        // every Fajr recording says «الصلاة خير من النوم» and none of them appears in the ordinary list
        AdhanLibrary.fajr.forEach { assertTrue(it.nameAr, it.note.contains("خير من النوم")) }
        assertTrue(AdhanLibrary.all.none { it.id.startsWith("fajr_") })
        // the Fajr recordings are offered for the two Fajr rows, and for no other prayer
        assertTrue(AdhanLibrary.forPrayer(Prayer.FAJR).containsAll(AdhanLibrary.fajr))
        assertTrue(AdhanLibrary.forPrayer(Prayer.FAJR_STANDARD).containsAll(AdhanLibrary.fajr))
        Prayer.entries.filter { it != Prayer.FAJR && it != Prayer.FAJR_STANDARD }.forEach { p ->
            assertEquals(p.name, AdhanLibrary.all, AdhanLibrary.forPrayer(p))
        }
    }

    @Test fun anOldStoredNameStillPlaysTheRecordingThatReplacedIt() {
        // Dropping an old name silently would leave that prayer with a plain notification and no adhan at all.
        assertNotNull(SoundStore.resolve(app, SoundRef.lib("adhan_mulla")))
        assertNotNull(SoundStore.resolve(app, SoundRef.lib("adhan_refaat")))
        assertNotNull(SoundStore.resolve(app, SoundRef.lib("adhan_minshawi")))
        assertEquals("adh_41", AdhanLibrary.canonicalId("adhan_refaat"))   // v31 sends the old name to مصطفى إسماعيل
        assertEquals("adh_37", AdhanLibrary.canonicalId("adhan_husary"))   // the reciter who is still in the library
        // The stored name is left exactly as the user chose it; what matters is that it still resolves to the
        // recording that replaced it, and that the length used for the iqama wait is that recording's.
        assertEquals(SoundRef.lib("adhan_husary"), SoundStore.canonical(SoundRef.lib("adhan_husary")))
        assertEquals(AdhanLibrary.byId("adh_37")!!.durationMs, SoundStore.durationMs(app, SoundRef.lib("adhan_husary")))
        assertNull(SoundStore.resolve(app, SoundRef.lib("does_not_exist")))
    }

    @Test fun everyRecordingIsInsideTheApkAsAReadableOpusFile() {
        val rawDir = File("src/main/res/raw")
        (AdhanLibrary.all + AdhanLibrary.fajr).forEach { b ->
            assertNotNull("raw resource ${b.rawName} must be packaged", SoundStore.rawUri(app, b.rawName))
            val f = rawDir.listFiles()!!.single { it.nameWithoutExtension == b.rawName }
            val bytes = f.readBytes()
            // Every recording is the file he supplied: the 24 Opus ones, and محمد رفعت as the mp3 v31 ships.
            if (b.sourceFile.endsWith(".mp3")) {
                assertTrue(b.nameAr + " must be the mp3 he supplied",
                    String(bytes.copyOfRange(0, 3)) == "ID3" || bytes[0] == 0xFF.toByte())
            } else {
                assertEquals(b.nameAr, "OggS", String(bytes.copyOfRange(0, 4)))
            }
            assertTrue(b.nameAr, f.length() > 100_000)
            assertTrue(b.nameAr, b.durationMs > 60_000)
            assertNotNull(SoundStore.resolve(app, SoundRef.lib(b.id)))
        }
    }

    @Test fun iqamaLibraryHasTheTwoRealRecordingsAndNoHorn() {
        val rawDir = File("src/main/res/raw")
        assertEquals(listOf("قد قامت الصلاة", "حي على الصلاة، حي على الفلاح، قد قامت الصلاة"), IqamaLibrary.all.map { it.nameAr })
        assertEquals(2, IqamaLibrary.all.map { it.id }.distinct().size)
        // the horn (instrument imitation) is removed: not listed, not selectable, not resolvable even if an old setting still stores the id
        assertNull(IqamaLibrary.byId("iqama_horn"))
        assertNull(SoundStore.resolve(app, SoundRef.lib("iqama_horn")))
        IqamaLibrary.all.forEach { b ->
            assertFalse(b.nameAr, b.nameAr.contains("نغمة تجريبية"))
            val f = rawDir.listFiles()!!.single { it.nameWithoutExtension == b.rawName }
            assertTrue(f.length() > 10_000)
            assertEquals("OggS", String(f.readBytes().copyOfRange(0, 4)))
            assertNotNull(SoundStore.resolve(app, SoundRef.lib(b.id)))
        }
        assertNotNull("the default recording stays selectable", IqamaLibrary.byId(IqamaLibrary.DEFAULT_ID))
        // the four generated tones are gone; an old setting naming one lands on the default instead of going silent
        assertEquals(IqamaLibrary.DEFAULT_ID, IqamaLibrary.byId("iqama_chime")!!.id)
        assertEquals(SoundRef.lib("iqama_bird"), SoundStore.canonical(SoundRef.lib("iqama_bird")))
        assertEquals(IqamaLibrary.DEFAULT_ID, IqamaLibrary.byId("iqama_bird")!!.id)
    }

    @Test fun noOldDownloadSystemRemains() {
        assertTrue(File("src/main/AndroidManifest.xml").readText().none { false } && !File("src/main/AndroidManifest.xml").readText().contains("INTERNET"))
        assertTrue(SoundStore.isLegacyRef("lib:adhan_03"))
        assertFalse(SoundStore.isLegacyRef(SoundRef.lib("adhan_mulla")))
    }

    @Test fun oldDownloadedReferencesAreClearedAndOldFilesRemovedOnUpdate() {
        val old = File(app.filesDir, "adhan"); old.mkdirs(); File(old, "adhan_03.ogg").writeBytes(ByteArray(10))
        assertEquals(1, SoundStore.removeLegacyDownloads(app))
        assertFalse(old.exists())
        // a settings store written by 1.2.x with old library references: references are dropped, everything else kept
        runBlocking { SettingsRepository(app).update { it.copy(adhanUri = "lib:adhan_03", adhanName = "x", use24Hour = true,
            alerts = it.alerts + (Prayer.DHUHR to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = "lib:adhan_05", audioName = "y", reminderMinutes = 10))) } }
        val back = runBlocking { SettingsRepository(app).current() }
        assertNull(back.adhanUri); assertNull(back.alertFor(Prayer.DHUHR).audioUri)
        assertTrue(back.use24Hour); assertEquals(10, back.alertFor(Prayer.DHUHR).reminderMinutes)
        assertEquals(AlertSound.ADHAN, back.alertFor(Prayer.DHUHR).sound)
        // new fields default correctly for an old store
        assertFalse(back.alertFor(Prayer.DHUHR).iqamaEnabled); assertEquals(10, back.alertFor(Prayer.DHUHR).iqamaWaitMinutes)
    }

    @Test fun differentAdhanPerPrayerIsIndependentAndSurvivesRestartAndFajrModeChanges() {
        val pick = mapOf(Prayer.FAJR_STANDARD to "adhan_tablawi", Prayer.FAJR to "adhan_refaat", Prayer.DHUHR to "adhan_minshawi",
            Prayer.ASR to "adhan_naqshabandi", Prayer.MAGHRIB to "adhan_husary", Prayer.ISHA to "adhan_mulla")
        runBlocking {
            val repo = SettingsRepository(app)
            repo.update { it.copy(fajrMode = FajrMode.BOTH) }
            pick.forEach { (p, id) -> repo.update { st -> st.copy(alerts = st.alerts + (p to st.alertFor(p).copy(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = SoundRef.lib(id)))) } }
            // changing one prayer must not touch the others
            repo.update { st -> st.copy(alerts = st.alerts + (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(audioUri = SoundRef.lib("adhan_zahrani")))) }
            repo.update { it.copy(fajrMode = FajrMode.SADIQ_ONLY) }; repo.update { it.copy(fajrMode = FajrMode.STANDARD_ONLY) }
        }
        val back = runBlocking { SettingsRepository(app).current() }   // a fresh repository = app restart
        val expected = pick + (Prayer.DHUHR to "adhan_zahrani")
        expected.forEach { (p, id) -> assertEquals(p.name, SoundRef.lib(id), back.alertFor(p).audioUri) }
        // back to the general sound
        runBlocking { SettingsRepository(app).update { it.copy(adhanUri = SoundRef.lib("adhan_mulla"), alerts = it.alerts + (Prayer.ASR to it.alertFor(Prayer.ASR).copy(audioUri = null))) } }
        val b2 = runBlocking { SettingsRepository(app).current() }
        assertEquals(SoundRef.lib("adhan_mulla"), b2.audioUriFor(Prayer.ASR))
        assertEquals(SoundRef.lib("adhan_zahrani"), b2.audioUriFor(Prayer.DHUHR))
    }

    // ---- sounds added from the phone ----
    private fun fileUri(name: String, bytes: ByteArray, withDuration: Boolean): Uri {
        val f = File(app.cacheDir, name); f.writeBytes(bytes)
        if (withDuration) {
            org.robolectric.shadows.ShadowMediaMetadataRetriever.addMetadata(f.absolutePath, android.media.MediaMetadataRetriever.METADATA_KEY_DURATION, "5000")
        }
        return Uri.fromFile(f)
    }

    @Test fun phoneFileIsCopiedListedResolvedAndPersistsWhileOriginalStays() {
        val uri = fileUri("my_adhan.mp3", ByteArray(4000) { 5 }, true)
        SoundStore.playableCheck = { it.length() > 0 }
        val r0 = try { SoundStore.addCustom(app, SoundKind.ADHAN, uri) } finally { SoundStore.playableCheck = { f -> SoundStore.looksPlayable(f) } }; assertTrue(r0.toString(), r0 is SoundStore.Added.Ok); val r = r0 as SoundStore.Added.Ok
        assertEquals("my_adhan", r.sound.name)
        assertTrue(File(uri.path!!).exists())                      // original untouched
        assertEquals(1, SoundStore.customSounds(app, SoundKind.ADHAN).size)
        assertEquals(0, SoundStore.customSounds(app, SoundKind.IQAMA).size)   // adhan and iqama libraries are separate
        assertNotNull(SoundStore.resolve(app, r.sound.ref))
        assertEquals("my_adhan", SoundStore.displayName(app, r.sound.ref, null))
        // "restart": a fresh listing from disk finds it again
        assertEquals(r.sound.id, SoundStore.customSounds(app, SoundKind.ADHAN).single().id)
        assertTrue(SoundStore.deleteCustom(app, r.sound))
        assertNull(SoundStore.resolve(app, r.sound.ref))
    }

    @Test fun resetDeletedSoundRevertsOnlyTheSettingsThatUsedItToTheirDefaults() {
        // the approved automatic cleanup: every setting that used the deleted file goes back to its default —
        // the bundled bird tone for the iqama, no special file for the adhan; everything else stays untouched
        val ref = SoundRef.custom(SoundKind.ADHAN, "x1")
        val st = AppSettings(
            adhanUri = ref, adhanName = "x",
            iqamaGeneralEnabled = true, iqamaGeneralSound = ref,
            alerts = Prayer.alertables.associateWith { PrayerAlert() } +
                (Prayer.DHUHR to PrayerAlert(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = ref, audioName = "x", iqamaSound = ref)) +
                (Prayer.ASR to PrayerAlert(audioUri = SoundRef.lib("adhan_mulla"), iqamaSound = SoundRef.lib("iqama_whistle"))))
        val (clean, used) = st.resetDeletedSound(ref)
        assertTrue(used)
        assertNull(clean.adhanUri); assertNull(clean.adhanName)                        // adhan default: no special file
        assertEquals(SoundRef.lib(IqamaLibrary.DEFAULT_ID), clean.iqamaGeneralSound)   // iqama default: the bird tone
        assertEquals(SoundRef.lib(IqamaLibrary.DEFAULT_ID), clean.alertFor(Prayer.DHUHR).iqamaSound)
        assertNull(clean.alertFor(Prayer.DHUHR).audioUri); assertNull(clean.alertFor(Prayer.DHUHR).audioName)
        // settings that never used the deleted sound stay exactly as they were
        assertEquals(SoundRef.lib("adhan_mulla"), clean.alertFor(Prayer.ASR).audioUri)
        assertEquals(SoundRef.lib("iqama_whistle"), clean.alertFor(Prayer.ASR).iqamaSound)
        assertTrue(clean.iqamaGeneralEnabled)
        // a sound nobody uses changes nothing and reports so
        val (same, used2) = st.resetDeletedSound(SoundRef.custom(SoundKind.IQAMA, "unused"))
        assertFalse(used2); assertEquals(st, same)
    }

    @Test fun deletingAnInUseImportedSoundThroughTheViewModelResetsEveryReferenceAndTheRestStays() {
        SoundStore.playableCheck = { it.length() > 0 }
        val adhanFile = (try { SoundStore.addCustom(app, SoundKind.ADHAN, fileUri("in_use_adhan.mp3", ByteArray(4000) { 3 }, true)) } finally { SoundStore.playableCheck = { f -> SoundStore.looksPlayable(f) } }) as SoundStore.Added.Ok
        SoundStore.playableCheck = { it.length() > 0 }
        val iqamaFile = (try { SoundStore.addCustom(app, SoundKind.IQAMA, fileUri("in_use_iqama.mp3", ByteArray(4000) { 4 }, true)) } finally { SoundStore.playableCheck = { f -> SoundStore.looksPlayable(f) } }) as SoundStore.Added.Ok
        runBlocking {
            SettingsRepository(app).update { st -> st.copy(iqamaGeneralSound = iqamaFile.sound.ref,
                alerts = st.alerts + (Prayer.DHUHR to st.alertFor(Prayer.DHUHR).copy(sound = AlertSound.ADHAN, soundIsCustom = true, audioUri = adhanFile.sound.ref, audioName = "in_use_adhan")) +
                    (Prayer.ASR to st.alertFor(Prayer.ASR).copy(iqamaSound = iqamaFile.sound.ref))) }
        }
        val vm = com.meeqat.prayer.ui.MainViewModel(app)
        vm.deleteCustom(iqamaFile.sound)
        // the cleanup runs on the view model scope; idle the main looper until the settings reflect it
        val back = runBlocking {
            val repo = SettingsRepository(app)
            var s = repo.current()
            var n = 0
            while (s.iqamaGeneralSound == iqamaFile.sound.ref && n++ < 200) {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(10)
                s = repo.current()
            }
            s
        }
        // every iqama setting that used the deleted file reverted to the bundled bird tone
        assertEquals(SoundRef.lib(IqamaLibrary.DEFAULT_ID), back.iqamaGeneralSound)
        assertEquals(SoundRef.lib(IqamaLibrary.DEFAULT_ID), back.alertFor(Prayer.ASR).iqamaSound)
        // adhan settings referenced a different file and stay untouched
        assertEquals(adhanFile.sound.ref, back.alertFor(Prayer.DHUHR).audioUri)
        assertNull(SoundStore.resolve(app, iqamaFile.sound.ref))
    }

    @Test fun unsupportedAndCorruptFilesAreRejectedWithMessage() {
        val txt = SoundStore.addCustom(app, SoundKind.ADHAN, fileUri("notes.txt", ByteArray(100), true))
        assertTrue(txt is SoundStore.Added.Error)
        val bad = SoundStore.addCustom(app, SoundKind.IQAMA, fileUri("broken.mp3", ByteArray(100) { 1 }, false))
        assertTrue(bad is SoundStore.Added.Error)
        assertTrue((bad as SoundStore.Added.Error).message.contains("تالف"))
        val empty = SoundStore.addCustom(app, SoundKind.ADHAN, fileUri("empty.wav", ByteArray(0), true))
        assertTrue(empty is SoundStore.Added.Error)
        assertEquals(0, SoundStore.customSounds(app, SoundKind.ADHAN).size + SoundStore.customSounds(app, SoundKind.IQAMA).size)
    }

    @Test fun legacyPhoneUriReferencesStillResolve() {
        assertEquals("content://x/y.mp3", SoundStore.resolve(app, "content://x/y.mp3").toString())
        assertNull(SoundStore.resolve(app, null))
        assertNull(SoundStore.resolve(app, SoundRef.lib("does_not_exist")))
    }
}
