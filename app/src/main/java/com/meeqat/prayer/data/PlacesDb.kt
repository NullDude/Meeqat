package com.meeqat.prayer.data

import android.content.Context
import java.io.InputStream
import kotlin.math.cos

/**
 * Offline Egypt places database (assets/egypt_places.tsv, built by tools/build_places.py, see docs/LOCATIONS.md).
 *  G governorate, D district (markaz / city / qism), V village or city quarter (repo "shiyakha"),
 *  X supplementary place (GeoNames / OpenStreetMap: ezab, villages, hamlets), parent inferred from position.
 * Coordinates are one centroid per place (about 100 m to 1 km accuracy), not boundaries.
 */
data class Place(
    val kind: Char, val id: String, val parentId: String,
    val nameAr: String, val nameEn: String,
    val lat: Double, val lon: Double,
    val keys: List<String>, val source: String,
    val normName: String,
    /** Id in the original source (COD-AB p-code, "gn:<geonameid>") and the name exactly as the source wrote it. */
    val sourceId: String = "", val rawName: String = "",
    val normEn: String = ""
)

data class NearestPlace(val place: Place, val distanceKm: Double)

object PlacesDb {
    @Volatile private var loaded: List<Place>? = null
    private var byId: Map<String, Place> = emptyMap()
    private var kids: Map<String, List<Place>> = emptyMap()

    fun load(context: Context) {
        if (loaded != null) return
        synchronized(this) {
            if (loaded != null) return
            context.applicationContext.assets.open("egypt_places.tsv").use { install(parse(it)) }
            runCatching { context.applicationContext.assets.open("egypt_admin3_shapes.bin").use { AdminShapes.install(it.readBytes()) } }
        }
    }

    fun parse(input: InputStream): List<Place> = input.bufferedReader(Charsets.UTF_8).useLines { lines ->
        lines.filter { it.isNotBlank() }.map { line ->
            val c = line.split('\t')
            val n = normalize(c[3])
            Place(c[0][0], c[1], c[2], c[3], c[4], c[5].toDouble(), c[6].toDouble(),
                if (c.size > 7 && c[7].isNotEmpty()) c[7].split(',') else emptyList(), c.getOrElse(8) { "" }, n,
                c.getOrElse(9) { "" }, c.getOrElse(10) { "" }, normalize(c[4]))
        }.toList()
    }

    fun install(places: List<Place>) {
        byId = places.associateBy { it.id }
        kids = places.filter { it.parentId.isNotEmpty() }.groupBy { it.parentId }
        loaded = places
    }

    val isLoaded get() = loaded != null
    private fun all(): List<Place> = loaded ?: error("PlacesDb not loaded")
    fun size() = all().size

    /** Same folding as before plus: no spaces/punctuation (the source data has glued words), Latin lower-case. */
    fun normalize(s: String): String = buildString {
        for (ch in s.trim()) {
            when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> append('ا')
                'ى' -> append('ي')
                'ة' -> append('ه')
                'ؤ' -> append('و')
                'ئ' -> append('ي')
                in '\u064B'..'\u0652', '\u0640' -> {}
                else -> if (ch.isLetterOrDigit()) append(ch.lowercaseChar())
            }
        }
    }

    fun get(id: String): Place? { all(); return byId[id] }
    fun governorates(): List<Place> = all().filter { it.kind == 'G' }.sortedBy { it.nameAr }
    fun districts(govId: String): List<Place> = (kids[govId] ?: emptyList()).filter { it.kind == 'D' }.sortedBy { it.nameAr }
    /** Villages / quarters first, then supplementary places (ezab, hamlets) of one district. */
    fun places(districtId: String): List<Place> = (kids[districtId] ?: emptyList()).sortedWith(compareBy({ it.kind != 'V' }, { it.nameAr }))
    /** Supplementary places GeoNames/OSM place in a governorate whose nearest district could not be confirmed. */
    fun governorateOnlyPlaces(govId: String): List<Place> = (kids[govId] ?: emptyList()).filter { it.kind == 'X' }.sortedBy { it.nameAr }

    fun governorateOf(p: Place): Place? = when (p.kind) {
        'G' -> p
        'D' -> byId[p.parentId]
        else -> byId[p.parentId]?.let { if (it.kind == 'G') it else byId[it.parentId] }
    }
    fun districtOf(p: Place): Place? = when (p.kind) {
        'V', 'X' -> byId[p.parentId]?.takeIf { it.kind == 'D' }
        'D' -> p
        else -> null
    }

    fun toLocation(p: Place): SavedLocation = SavedLocation(
        p.nameAr, governorateOf(p)?.nameAr ?: "", p.lat, p.lon, LocationSource.CATALOG,
        districtOf(p)?.takeIf { it.id != p.id }?.nameAr ?: "", p.id
    )

    /** One line "village، مركز X، محافظة" used in search results. */
    fun path(p: Place): String = listOfNotNull(
        districtOf(p)?.takeIf { it.id != p.id }?.nameAr, governorateOf(p)?.takeIf { it.id != p.id }?.nameAr
    ).joinToString("، ")

    fun kindLabel(p: Place) = when (p.kind) { 'G' -> "محافظة"; 'D' -> "مركز / مدينة / قسم"; 'V' -> "قرية / حي"; else -> "تابع / مكان آخر" }

    /** Search by Arabic or English name or alias; ignores hamza, ta marbuta, diacritics, spaces and case. */
    fun search(query: String, limit: Int = 80): List<Place> {
        val q = normalize(query)
        if (q.length < 2) return emptyList()
        val scored = ArrayList<Pair<Int, Place>>()
        for (p in all()) {
            val s = when {
                p.normName == q || p.normEn == q -> 0
                p.normName.startsWith(q) || p.normEn.startsWith(q) -> 1
                p.keys.any { it == q } -> 2
                p.normName.contains(q) || p.normEn.contains(q) -> 3
                p.keys.any { it.startsWith(q) } -> 4
                p.keys.any { it.contains(q) } -> 5
                else -> -1
            }
            if (s >= 0) scored.add(s * 4 + (when (p.kind) { 'V' -> 0; 'D' -> 1; 'G' -> 0; else -> 2 }) to p)
        }
        if (scored.isNotEmpty()) return scored.sortedWith(compareBy({ it.first }, { it.second.nameAr })).take(limit).map { it.second }
        return wordSearch(query, limit)
    }

    private val generic = setOf("مدينه", "قسم", "مركز", "قريه", "محافظه", "city", "center", "centre", "markaz", "qism", "village")

    /** Fallback when the whole text matches nothing: every meaningful word (generic words like مدينة/قسم/مركز ignored) must match. */
    private fun wordSearch(query: String, limit: Int): List<Place> {
        val words = query.trim().split(Regex("[\\s\\-_،,]+")).map { normalize(it) }.filter { it.length >= 2 && it !in generic }
        if (words.isEmpty()) return emptyList()
        return all().filter { p -> words.all { w -> p.normName.contains(w) || p.normEn.contains(w) || p.keys.any { it.contains(w) } } }
            .sortedWith(compareBy({ it.kind == 'X' }, { it.nameAr })).take(limit)
    }

    /**
     * Possible alternatives for a name that is not in the database: places matching ANY meaningful word.
     * These are similar names, not the requested place; the UI must say so.
     */
    fun suggestSimilar(query: String, limit: Int = 12): List<Place> {
        val words = query.trim().split(Regex("[\\s\\-_،,]+")).map { normalize(it) }.filter { it.length >= 3 && it !in generic }
        if (words.isEmpty()) return emptyList()
        return all().filter { p -> p.kind != 'X' && words.any { w -> p.normName.contains(w) || p.normEn.contains(w) } }
            .sortedWith(compareBy({ it.kind != 'D' && it.kind != 'G' }, { it.nameAr })).take(limit)
    }

    /** Nearest village / quarter / supplementary place / district centre to a coordinate. */
    fun nearest(lat: Double, lon: Double): NearestPlace? {
        var best: Place? = null; var bd = Double.MAX_VALUE
        val k = cos(Math.toRadians(lat))
        for (p in all()) {
            if (p.kind == 'G') continue
            val dy = (p.lat - lat) * 111.0; val dx = (p.lon - lon) * 111.0 * k
            val d = dx * dx + dy * dy
            if (d < bd) { bd = d; best = p }
        }
        return best?.let { NearestPlace(it, kotlin.math.sqrt(bd)) }
    }

    /**
     * Display name for a GPS fix. The coordinates of the returned location are ALWAYS the fix itself.
     * 1. inside the boundary of a COD-AB admin-3 unit -> that unit is named as "ضمن حدود" (boundaries are 2017, simplified,
     *    never field-tested, so it is not presented as a confirmed village);
     * 2. otherwise the nearest known place is shown as "قرب X (حوالي N كم)" within NEAR_KM;
     * 3. otherwise the nearest district centre / city from the legacy list.
     */
    const val NEAR_KM = 8.0
    const val INSIDE_PREFIX = "ضمن حدود "
    fun describeFix(lat: Double, lon: Double): SavedLocation {
        val inside = AdminShapes.containing(lat, lon)?.let { byId[it] }
        if (inside != null) {
            val gov = governorateOf(inside)?.nameAr ?: ""
            val dist = districtOf(inside)?.takeIf { it.id != inside.id }?.nameAr ?: ""
            return SavedLocation(INSIDE_PREFIX + inside.nameAr, gov, lat, lon, LocationSource.GPS, dist, inside.id)
        }
        val n = nearest(lat, lon)
        if (n == null || n.distanceKm > NEAR_KM) {
            val legacy = EgyptLocations.describeFix(lat, lon)
            return SavedLocation(legacy.first, legacy.second, lat, lon, LocationSource.GPS)
        }
        val gov = governorateOf(n.place)?.nameAr ?: ""
        val dist = districtOf(n.place)?.takeIf { it.id != n.place.id }?.nameAr ?: ""
        val name = "قرب ${n.place.nameAr} (حوالي ${"%.1f".format(java.util.Locale.US, n.distanceKm)} كم)"
        return SavedLocation(name, gov, lat, lon, LocationSource.GPS, dist, n.place.id)
    }
}

/** Simplified COD-AB admin-3 boundaries (assets/egypt_admin3_shapes.bin, built by tools/build_places.py). */
object AdminShapes {
    private class Part(val id: String, val xs: List<DoubleArray>, val ys: List<DoubleArray>, val minX: Double, val minY: Double, val maxX: Double, val maxY: Double)
    private var parts: List<Part> = emptyList()
    private var cells: Map<Long, List<Part>> = emptyMap()
    val isLoaded get() = parts.isNotEmpty()
    val partCount get() = parts.size

    fun install(bytes: ByteArray) {
        var pos = 4
        require(bytes[0] == 'N'.code.toByte() && bytes[1] == 'S'.code.toByte() && bytes[2] == 'H'.code.toByte() && bytes[3] == '1'.code.toByte())
        fun u8() = bytes[pos++].toInt() and 0xff
        fun varint(): Long { var r = 0L; var sh = 0; while (true) { val b = u8(); r = r or ((b and 0x7f).toLong() shl sh); if (b and 0x80 == 0) break; sh += 7 }; return r }
        fun unz(v: Long) = (v ushr 1) xor -(v and 1)
        val n = ((u8() shl 24) or (u8() shl 16) or (u8() shl 8) or u8())
        val list = ArrayList<Part>(n)
        repeat(n) {
            val idLen = u8(); val id = String(bytes, pos, idLen, Charsets.UTF_8); pos += idLen
            val nr = u8(); val xs = ArrayList<DoubleArray>(); val ys = ArrayList<DoubleArray>()
            var mnx = 1e9; var mny = 1e9; var mxx = -1e9; var mxy = -1e9
            repeat(nr) { ri ->
                val m = varint().toInt(); val rx = DoubleArray(m); val ry = DoubleArray(m); var px = 0L; var py = 0L
                for (i in 0 until m) {
                    px += unz(varint()); py += unz(varint()); rx[i] = px / 1e5; ry[i] = py / 1e5
                    if (ri == 0) { mnx = minOf(mnx, rx[i]); mxx = maxOf(mxx, rx[i]); mny = minOf(mny, ry[i]); mxy = maxOf(mxy, ry[i]) }
                }
                xs.add(rx); ys.add(ry)
            }
            list.add(Part(id, xs, ys, mnx, mny, mxx, mxy))
        }
        val c = HashMap<Long, MutableList<Part>>()
        for (p in list) for (cx in (p.minX * 10).toInt()..(p.maxX * 10).toInt()) for (cy in (p.minY * 10).toInt()..(p.maxY * 10).toInt())
            c.getOrPut(cx.toLong() * 100000 + cy) { ArrayList() }.add(p)
        parts = list; cells = c
    }

    /** Id of the admin-3 unit whose (simplified) boundary contains the point, or null. */
    fun containing(lat: Double, lon: Double): String? {
        val key = (lon * 10).toInt().toLong() * 100000 + (lat * 10).toInt()
        for (p in cells[key] ?: return null) {
            if (lon < p.minX || lon > p.maxX || lat < p.minY || lat > p.maxY) continue
            var c = false
            for (r in p.xs.indices) {
                val rx = p.xs[r]; val ry = p.ys[r]; var j = rx.size - 1
                for (i in rx.indices) {
                    if ((ry[i] > lat) != (ry[j] > lat) && lon < (rx[j] - rx[i]) * (lat - ry[i]) / (ry[j] - ry[i]) + rx[i]) c = !c
                    j = i
                }
            }
            if (c) return p.id
        }
        return null
    }
}
