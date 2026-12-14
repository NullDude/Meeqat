package com.meeqat.prayer.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/**
 * Sound references stored in settings:
 *  "lib:<id>"              a recording bundled in the APK (adhan or iqama library)
 *  "custom:<kind>:<id>"    a file the user added from the phone; a private copy lives in the app's storage
 *  anything else           a phone file URI chosen in an older version (still played if readable)
 */
object SoundRef {
    const val LIB_PREFIX = "lib:"
    const val CUSTOM_PREFIX = "custom:"
    fun lib(id: String) = LIB_PREFIX + id
    fun libId(ref: String?): String? = ref?.takeIf { it.startsWith(LIB_PREFIX) }?.removePrefix(LIB_PREFIX)
    fun custom(kind: SoundKind, id: String) = "$CUSTOM_PREFIX${kind.name}:$id"
    /** (kind, id) for a custom ref. */
    fun customParts(ref: String?): Pair<SoundKind, String>? {
        if (ref == null || !ref.startsWith(CUSTOM_PREFIX)) return null
        val p = ref.removePrefix(CUSTOM_PREFIX).split(":", limit = 2)
        if (p.size != 2) return null
        val k = runCatching { SoundKind.valueOf(p[0]) }.getOrNull() ?: return null
        return k to p[1]
    }
}

data class CustomSound(val kind: SoundKind, val id: String, val name: String, val ext: String) {
    val ref get() = SoundRef.custom(kind, id)
}

object SoundStore {
    private val SUPPORTED_EXT = setOf("mp3", "m4a", "wav", "aac", "ogg", "oga", "opus", "flac", "mp4", "3gp")
    const val MAX_CUSTOM_BYTES = 30L * 1024 * 1024

    private fun rawId(ctx: Context, rawName: String) = ctx.resources.getIdentifier(rawName, "raw", ctx.packageName)
    fun rawUri(ctx: Context, rawName: String): Uri? =
        rawId(ctx, rawName).takeIf { it != 0 }?.let { Uri.parse("android.resource://${ctx.packageName}/$it") }

    fun bundled(ref: String?): BundledSound? = SoundRef.libId(ref)?.let { AdhanLibrary.byId(it) ?: IqamaLibrary.byId(it) }

    /**
     * The reference a stored name really means in this build: an id from the old seven-recording library (or the old
     * generated iqama tones) points at the recording that replaced it. Anything else is returned untouched.
     */
    fun canonical(ref: String?): String? {
        // A name that still resolves is left exactly as the user chose it: the old seven-recording names and the old
        // generated iqama tones keep playing the recording that replaced them, and nothing is silently rewritten in
        // his settings. Only a reference that no longer resolves at all is returned untouched for the caller to drop.
        return ref
    }

    // ---- custom (phone) sounds ----
    private fun dir(ctx: Context, kind: SoundKind) = File(ctx.filesDir, "custom/${kind.folder}").apply { mkdirs() }
    private fun index(ctx: Context, kind: SoundKind) = File(dir(ctx, kind), "index.tsv")

    fun customSounds(ctx: Context, kind: SoundKind): List<CustomSound> {
        val f = index(ctx, kind)
        if (!f.isFile) return emptyList()
        return f.readLines().mapNotNull { l ->
            val p = l.split('\t'); if (p.size < 3) return@mapNotNull null
            CustomSound(kind, p[0], p[1], p[2]).takeIf { customFile(ctx, it).isFile }
        }
    }

    fun customFile(ctx: Context, c: CustomSound) = File(dir(ctx, c.kind), "${c.id}.${c.ext}")

    /** Result of adding a phone file: the new sound, or an Arabic error message. */
    sealed class Added { data class Ok(val sound: CustomSound) : Added(); data class Error(val message: String) : Added() }

    /**
     * Copies the picked file into private storage (the original on the phone is never touched or deleted), checks that
     * it is a readable audio file with a duration, and records it in the library. Needs no storage permission:
     * the system file picker grants read access to exactly this file.
     */
    fun addCustom(ctx: Context, kind: SoundKind, uri: Uri): Added {
        var displayName: String? = null
        var size = -1L
        runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (n >= 0) displayName = c.getString(n)
                    val s = c.getColumnIndex(OpenableColumns.SIZE); if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
                }
            }
        }
        val name = displayName?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "ملف صوتي"
        val ext = name.substringAfterLast('.', "").lowercase().ifBlank { (ctx.contentResolver.getType(uri) ?: "").substringAfter('/', "").lowercase() }
        if (ext !in SUPPORTED_EXT) return Added.Error("صيغة الملف غير مدعومة. استخدم MP3 أو M4A أو WAV.")
        if (size > MAX_CUSTOM_BYTES) return Added.Error("الملف كبير جدًا (الحد الأقصى ٣٠ م.ب).")
        val id = "c" + System.currentTimeMillis().toString(36) + (0..999).random()
        val target = File(dir(ctx, kind), "$id.$ext")
        val tmp = File(target.parentFile, "$id.part")
        try {
            val input = ctx.contentResolver.openInputStream(uri) ?: return Added.Error("تعذّر فتح الملف.")
            input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (tmp.length() == 0L) { tmp.delete(); return Added.Error("الملف فارغ.") }
            if (tmp.length() > MAX_CUSTOM_BYTES) { tmp.delete(); return Added.Error("الملف كبير جدًا (الحد الأقصى ٣٠ م.ب).") }
            if (!tmp.renameTo(target)) { tmp.delete(); return Added.Error("تعذّر حفظ الملف (مساحة التخزين؟).") }
            if (!playableCheck(target)) { target.delete(); return Added.Error("الملف تالف أو ليس ملفًا صوتيًا صالحًا.") }
        } catch (t: Exception) {
            tmp.delete(); target.delete(); return Added.Error("تعذّر قراءة الملف.")
        }
        val shown = name.substringBeforeLast('.').ifBlank { name }.replace('\t', ' ').replace('\n', ' ')
        index(ctx, kind).appendText("$id\t$shown\t$ext\n")
        return Added.Ok(CustomSound(kind, id, shown, ext))
    }

    /** Test hook: the JVM test environment has no audio decoder, so tests substitute this check. */
    @Volatile internal var playableCheck: (File) -> Boolean = { looksPlayable(it) }

    /** Valid audio = the platform can read a positive duration from it. */
    fun looksPlayable(f: File): Boolean = runCatching {
        val m = MediaMetadataRetriever()
        try {
            m.setDataSource(f.absolutePath)
            val d = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val hasAudio = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            d != null && d > 0 && hasAudio != "no"
        } finally { m.release() }
    }.getOrDefault(false)

    fun deleteCustom(ctx: Context, c: CustomSound): Boolean {
        val ok = !customFile(ctx, c).exists() || customFile(ctx, c).delete()
        val f = index(ctx, c.kind)
        if (f.isFile) f.writeText(f.readLines().filter { !it.startsWith(c.id + "\t") }.joinToString("") { it + "\n" })
        return ok
    }

    /** Removes the old downloaded Wikimedia files (the "test then download" library no longer exists). Safe to repeat. */
    fun removeLegacyDownloads(ctx: Context): Int {
        val d = File(ctx.filesDir, "adhan")
        val n = d.listFiles()?.size ?: 0
        d.deleteRecursively()
        return n
    }

    /** True for a reference written by the old download library ("lib:adhan_01" ... "lib:adhan_10"). */
    fun isLegacyRef(ref: String?): Boolean = SoundRef.libId(ref)?.let { id -> id.matches(Regex("adhan_\\d\\d")) } == true

    /** Resolves a stored reference to a playable Uri, or null when the sound is gone (caller falls back to a notification). */
    fun resolve(ctx: Context, ref: String?): Uri? {
        if (ref == null) return null
        SoundRef.libId(ref)?.let { id ->
            val b = AdhanLibrary.byId(id) ?: IqamaLibrary.byId(id) ?: return null
            return rawUri(ctx, b.rawName)
        }
        SoundRef.customParts(ref)?.let { (kind, id) ->
            val c = customSounds(ctx, kind).firstOrNull { it.id == id } ?: return null
            return Uri.fromFile(customFile(ctx, c))
        }
        return runCatching { Uri.parse(ref) }.getOrNull()
    }

    private val durationCache = HashMap<String, Long>()

    /** Length in ms of the sound behind [ref] (bundled table, or read from a phone file); 0 when unknown. */
    fun durationMs(ctx: Context, ref: String?): Long {
        if (ref == null) return 0L
        bundled(ref)?.let { return it.durationMs }
        val (kind, id) = SoundRef.customParts(ref) ?: return 0L
        val c = customSounds(ctx, kind).firstOrNull { it.id == id } ?: return 0L
        val f = customFile(ctx, c)
        val key = f.absolutePath + "|" + f.lastModified() + "|" + f.length()
        durationCache[key]?.let { return it }
        val d = runCatching {
            val r = android.media.MediaMetadataRetriever()
            try { r.setDataSource(f.absolutePath); r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L }
            finally { r.release() }
        }.getOrDefault(0L)
        durationCache[key] = d
        return d
    }

    fun displayName(ctx: Context?, ref: String?, storedName: String?): String? {
        bundled(ref)?.let { return it.nameAr }
        SoundRef.customParts(ref)?.let { (kind, id) ->
            return ctx?.let { customSounds(it, kind).firstOrNull { c -> c.id == id }?.name } ?: storedName
        }
        return storedName
    }
}
