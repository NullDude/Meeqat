package com.meeqat.prayer.data

import com.meeqat.prayer.domain.Prayer

/**
 * A recording that ships inside the APK (res/raw). Nothing is downloaded; everything works offline.
 * [nameAr] is the name shown in the interface. [sourceFile] is the original file name in the library he supplied,
 * kept for the audit trail. [rawName] is the resource name inside the APK: plain ASCII, because a resource name
 * cannot carry Arabic.
 */
data class BundledSound(
    val id: String,
    val nameAr: String,
    val rawName: String,
    val sourceFile: String,
    val note: String = "",
    /** Length of the recording in milliseconds (0 when unknown); used to start the iqama wait after the adhan ends. */
    val durationMs: Long = 0L
)

/**
 * The ordinary bundled adhan recordings, one entry per recording, all converted to Opus 24 kbps mono.
 * Every recording is kept as it came: nothing was trimmed, renamed by content, or re-recorded. A reciter with more than
 * one recording gets a numbered name so the two can be told apart in the list.
 */
object AdhanLibrary {
    /** The default when nothing is chosen: محمد رفعت, the recording v31 ships as its default. One word from him changes it. */
    const val DEFAULT_ID = "adh_refaat"

    val all: List<BundledSound> = listOf(
        BundledSound("adh_35", "محمد محمود رمضان", "adh_35", "adh_35.ogg", durationMs = 234331L),
        BundledSound("adh_39", "مشاري العفاسي", "adh_39", "adh_39.ogg", durationMs = 195147L),
        BundledSound("adh_02", "أحمد العجمي", "adh_02", "adh_02.ogg", durationMs = 131664L),
        BundledSound("adh_03", "أحمد النفيس", "adh_03", "adh_03.ogg", durationMs = 214071L),
        BundledSound("adh_09", "إسلام صبحي", "adh_09", "adh_09.ogg", durationMs = 173111L),
        BundledSound("adh_34", "محمد عمران", "adh_34", "adh_34.ogg", durationMs = 185418L),
        BundledSound("adh_23", "عبد المجيد السريحي", "adh_23", "adh_23.ogg", durationMs = 256385L),
        BundledSound("adh_16", "شريف مصطفى", "adh_16", "adh_16.ogg", durationMs = 213356L),
        BundledSound("adh_26", "عبد الناصر حرك", "adh_26", "adh_26.ogg", durationMs = 218196L),
        BundledSound("adh_45", "هزاع البلوشي", "adh_45", "adh_45.ogg", durationMs = 175110L),
        BundledSound("adh_14", "سعد الغامدي", "adh_14", "adh_14.ogg", durationMs = 115705L),
        BundledSound("adh_46", "وديع اليمني", "adh_46", "adh_46.ogg", durationMs = 200131L),
        BundledSound("adh_22", "عبد الله الزيلعي", "adh_22", "adh_22.ogg", durationMs = 248449L),
        BundledSound("adh_07", "إبراهيم الطيب", "adh_07", "adh_07.ogg", durationMs = 267703L),
        BundledSound("adh_01", "أبو العينين شعيشع", "adh_01", "adh_01.ogg", durationMs = 235030L),
        BundledSound("adh_06", "أحمد نعينع", "adh_06", "adh_06.ogg", durationMs = 181218L),
        BundledSound("adh_08", "إدريس أبكر", "adh_08", "adh_08.ogg", durationMs = 125726L),
        BundledSound("adh_10", "الحرم المكي", "adh_10", "adh_10.ogg", durationMs = 202168L),
        BundledSound("adh_11", "المسجد الأقصى (القدس)", "adh_11", "adh_11.ogg", durationMs = 182202L),
        BundledSound("adh_12", "المسجد النبوي", "adh_12", "adh_12.ogg", durationMs = 187756L),
        BundledSound("adh_13", "راغب مصطفى غلوش", "adh_13", "adh_13.ogg", durationMs = 133309L),
        BundledSound("adh_32", "محمد الطبلاوي", "adh_32", "adh_32.ogg", durationMs = 188793L),
        BundledSound("adh_37", "محمود خليل الحصري", "adh_37", "adh_37.ogg", durationMs = 127446L),
        BundledSound("adh_41", "مصطفى إسماعيل", "adh_41", "adh_41.ogg", durationMs = 183987L),
        BundledSound("adh_refaat", "محمد رفعت", "adh_refaat", "adh_refaat.mp3", durationMs = 232660L),
    )

    /**
     * The Fajr recordings: each carries «الصلاة خير من النوم». They appear in the Fajr lists only, so the phrase is
     * never heard at a prayer that does not say it.
     */
    val fajr: List<BundledSound> = listOf(
        BundledSound("fajr_01", "خالد الجهيم (فجر)", "fajr_01", "fajr_01.ogg", durationMs = 238766L, note = "فيه «الصلاة خير من النوم»."),
        BundledSound("fajr_02", "مشاري العفاسي (فجر)", "fajr_02", "fajr_02.ogg", durationMs = 229605L, note = "فيه «الصلاة خير من النوم»."),
        BundledSound("fajr_03", "مشاري العفاسي (فجر ٢)", "fajr_03", "fajr_03.ogg", durationMs = 168522L, note = "فيه «الصلاة خير من النوم»."),
    )

    /** What the picker offers for one prayer: the Fajr recordings first for the two Fajr rows, then the ordinary ones. */
    fun forPrayer(p: Prayer): List<BundledSound> =
        if (p == Prayer.FAJR || p == Prayer.FAJR_STANDARD) fajr + all else all

    /**
     * The ids of the seven recordings that shipped before the library: a setting written by an older build still names
     * one of them, and dropping the name would silently switch that prayer to a plain notification. Each one resolves
     * exactly where v31 resolves it, so an install coming from v31 keeps the same voice.
     */
    private val legacy = mapOf(
        // v31 sends these five old names to مصطفى إسماعيل, so an install coming from v31 keeps the same voice.
        "adhan_mulla" to "adh_41",
        "adhan_naqshabandi" to "adh_41",
        "adhan_refaat" to "adh_41",
        "adhan_minshawi" to "adh_41",
        "adhan_tablawi" to "adh_32",
        "adhan_husary" to "adh_37",
        "adhan_zahrani" to "adh_41"
    )

    /** The id a stored name really means in this build. */
    fun canonicalId(id: String): String = legacy[id] ?: id

    fun byId(id: String): BundledSound? {
        val c = canonicalId(id)
        return all.firstOrNull { it.id == c } ?: fajr.firstOrNull { it.id == c }
    }
}

/**
 * The bundled iqama sounds. The stored setting is the stable [BundledSound.id], never a resource
 * number, so a choice survives an update that renumbers resources.
 */
object IqamaLibrary {
    /** The bundled recording every iqama default resolves to. */
    const val DEFAULT_ID = "iq_01"

    /**
     * The name the untouched default is stored under: the tone from the old generated set that v31 kept as its
     * default. It resolves to [DEFAULT_ID], so an old install and a new one play exactly the same sound.
     */
    const val DEFAULT_STORED_ID = "iqama_bird"

    val all: List<BundledSound> = listOf(
        BundledSound("iq_01", "قد قامت الصلاة", "iq_01", "iq_01.ogg", durationMs = 9261L),
        BundledSound("iq_02", "حي على الصلاة، حي على الفلاح، قد قامت الصلاة", "iq_02", "iq_02.ogg", durationMs = 8645L),
    )

    /** The four generated tones that shipped before: an old setting naming one of them lands on the default. */
    private val legacy = mapOf(
        "iqama_bird" to DEFAULT_ID, "iqama_whistle" to DEFAULT_ID,
        "iqama_chime" to DEFAULT_ID, "iqama_beep" to DEFAULT_ID
    )

    fun canonicalId(id: String): String = legacy[id] ?: id

    fun byId(id: String): BundledSound? {
        val c = canonicalId(id)
        return all.firstOrNull { it.id == c }
    }
}

enum class SoundKind(val folder: String) { ADHAN("adhan"), IQAMA("iqama") }
