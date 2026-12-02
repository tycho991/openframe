package io.github.tycho991.openframe.core.places

import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.readFully
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.text.Normalizer
import java.util.Locale
import java.util.PriorityQueue
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Names the place of a position offline (spec `photo-library`, "Place name from the position") and finds places by
 * their name (spec `place-search`), from the GeoNames places of `cities500` under `places/` on the class path. The
 * format is described in `scripts/build-places.py`.
 *
 * The base loads on the first lookup or search into flat arrays, about 7 MB of heap without one object per place; a
 * frame that never asks for a place never loads it. Name packs load per language on first use.
 */
class PlaceIndex(
    private val log: AppLog,
    private val open: (String) -> InputStream? = { PlaceIndex::class.java.getResourceAsStream("/places/$it") },
) {
    private val base: Base? by lazy { loadBase() }
    private val packs = HashMap<String, NamePack?>()

    /** The nearest place within [MAX_DISTANCE_KM] of the position, or `null`. */
    fun nearest(
        lat: Double,
        lon: Double,
    ): Place? {
        val b = base ?: return null
        val cosLat = cos(Math.toRadians(lat))
        var best = -1
        var bestDistance = MAX_DISTANCE_KM * MAX_DISTANCE_KM
        val rowFrom = max(cellRow(lat - SEARCH_DEGREES), 0)
        val rowTo = min(cellRow(lat + SEARCH_DEGREES), ROWS - 1)
        // Longitude degrees shrink towards the poles: the width that still covers 50 km in the row nearest a pole.
        val edgeLat = max(abs(lat - SEARCH_DEGREES), abs(lat + SEARCH_DEGREES)).coerceAtMost(90.0)
        val edgeCos = cos(Math.toRadians(edgeLat))
        val lonDegrees = if (edgeCos * 180 <= SEARCH_DEGREES) 180.0 else SEARCH_DEGREES / edgeCos
        val colFrom = floor(lon - lonDegrees).toInt() + 180
        val colTo = if (lonDegrees >= 180) colFrom + COLUMNS - 1 else floor(lon + lonDegrees).toInt() + 180
        for (row in rowFrom..rowTo) {
            val rowLat = (row - 90).toDouble()
            for (c in colFrom..min(colTo, colFrom + COLUMNS - 1)) {
                val col = Math.floorMod(c, COLUMNS)
                val colLon = (col - 180).toDouble()
                val cell = row * COLUMNS + col
                for (i in b.cells[cell] until b.cells[cell + 1]) {
                    val dLat = rowLat + b.lat[i] / UNITS - lat
                    var dLon = colLon + b.lon[i] / UNITS - lon
                    if (dLon > 180) {
                        dLon -= 360
                    } else if (dLon < -180) {
                        dLon += 360
                    }
                    // Equirectangular: exact enough for 50 km.
                    val y = dLat * KM_PER_DEGREE
                    val x = dLon * KM_PER_DEGREE * cosLat
                    val d = x * x + y * y
                    // Equally far: the lower index, so the answer does not depend on the order of the cells.
                    if (d < bestDistance || (d == bestDistance && (best < 0 || i < best))) {
                        best = i
                        bestDistance = d
                    }
                }
            }
        }
        if (best < 0) return null
        return Place(best, b.name(best), b.countries[b.country[best].toInt() and 0xFF])
    }

    /**
     * "Place, country" in [locale] for the position, or `null` without a place within 50 km (spec "Language of the
     * place name"). The place takes the name of the language's pack if it has one; a country the platform cannot
     * name, for which [Locale.getDisplayCountry] returns the code itself, is left out.
     */
    fun placeName(
        lat: Double,
        lon: Double,
        locale: Locale,
    ): String? {
        val place = nearest(lat, lon) ?: return null
        return label(pack(locale.language)?.nameOf(place.index) ?: place.name, place.country, locale)
    }

    /**
     * Places whose GeoNames name or name in [locale]'s pack starts with [query] under [fold] (spec `place-search`),
     * at most [limit]: exact matches first, then larger places, then by folded name and index. A place counts once.
     * Walks the matches of the two search orders and keeps only the best [limit] of them.
     */
    fun search(
        query: String,
        locale: Locale,
        limit: Int,
    ): List<PlaceHit> {
        val b = base ?: return emptyList()
        val q = fold(query)
        if (q.isEmpty() || limit <= 0) return emptyList()
        val pack = pack(locale.language)
        // The pack's matches first: few, and a place found by both names must count once with the better of both.
        val packMatches = HashMap<Int, Candidate>()
        pack?.let { p ->
            walk(q, p.size, { p.name(p.order[it]) }) { k, folded ->
                val i = p.place(p.order[k])
                val c = Candidate(i, folded == q, b.population(i), folded)
                val seen = packMatches[i]
                if (seen == null || RANK.compare(c, seen) < 0) packMatches[i] = c
            }
        }
        // Worst at the head, so that a better candidate replaces it.
        val best = PriorityQueue(limit + 1, WORST_FIRST)

        fun offer(c: Candidate) {
            best.add(c)
            if (best.size > limit) best.poll()
        }
        walk(q, b.size, { b.name(b.order[it]) }) { k, folded ->
            val i = b.order[k]
            val own = Candidate(i, folded == q, b.population(i), folded)
            val viaPack = packMatches.remove(i)
            val c = if (viaPack != null && RANK.compare(viaPack, own) < 0) viaPack else own
            val worst = best.peek()
            if (best.size < limit || worst == null || RANK.compare(c, worst) < 0) offer(c)
        }
        packMatches.values.forEach(::offer)
        return best.sortedWith(RANK).map { hit(b, pack, it.index, locale) }
    }

    /**
     * The first place where the search order of the base or of [language]'s pack is not sorted under [fold], or `null`
     * if both are. A difference between the script's fold and this one would make the binary search miss places.
     */
    internal fun unsortedSearchOrder(language: String): String? {
        val b = base ?: return "no place data"

        fun check(
            what: String,
            size: Int,
            name: (Int) -> String,
        ): String? {
            var previous = ""
            for (k in 0 until size) {
                val folded = fold(name(k))
                if (folded < previous) return "$what: \"$folded\" after \"$previous\" at $k"
                previous = folded
            }
            return null
        }
        return check("base", b.size) { b.name(b.order[it]) }
            ?: pack(language)?.let { p -> check("pack $language", p.size) { p.name(p.order[it]) } }
    }

    /**
     * The most characters of a place or region name in the base and in [language]'s pack, so that every search result
     * fits the frame's place (design decision 7 of `sun-dimming`).
     */
    internal fun longestName(language: String): Int {
        val b = base ?: return 0

        fun length(s: String) = s.codePointCount(0, s.length)
        var longest = maxOf((0 until b.size).maxOfOrNull { length(b.name(it)) } ?: 0, b.regions.maxOfOrNull(::length) ?: 0)
        pack(language)?.let { p ->
            longest = maxOf(longest, (0 until p.size).maxOfOrNull { length(p.name(it)) } ?: 0, p.regionNames.maxOfOrNull(::length) ?: 0)
        }
        return longest
    }

    /**
     * Calls [match] with the position and folded name of every entry of a search order of [size] entries whose folded
     * name starts with [q]: a binary search for the first entry not below [q], then a walk while the prefix holds.
     */
    private inline fun walk(
        q: String,
        size: Int,
        name: (Int) -> String,
        match: (Int, String) -> Unit,
    ) {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (fold(name(mid)) < q) lo = mid + 1 else hi = mid
        }
        var k = lo
        while (k < size) {
            val folded = fold(name(k))
            if (!folded.startsWith(q)) break
            match(k, folded)
            k++
        }
    }

    private fun hit(
        b: Base,
        pack: NamePack?,
        i: Int,
        locale: Locale,
    ): PlaceHit {
        val code = b.countries[b.country[i].toInt() and 0xFF]
        val region = b.region(i)
        return PlaceHit(
            name = pack?.nameOf(i) ?: b.name(i),
            region = if (region < 0) null else pack?.regionName(region) ?: b.regions[region],
            country = countryName(code, locale),
            countryCode = code.ifEmpty { null },
            latitude = b.latitude(i),
            longitude = b.longitude(i),
        )
    }

    private fun pack(language: String): NamePack? {
        val b = base ?: return null
        return synchronized(packs) { packs.getOrPut(language) { loadPack(language, b.datasetId) } }
    }

    private fun loadBase(): Base? =
        try {
            val stream = read("base.bin")
            if (stream == null) {
                log.w(TAG, "No place data on the class path")
                return null
            }
            stream.use { input ->
                expect(input, BASE_MAGIC)
                val datasetId = input.readLong()
                val n = input.readInt()
                val countryCount = input.readUnsignedShort()
                val countries =
                    Array(countryCount) {
                        val code = ByteArray(2).also { input.readFully(it) }
                        if (code[0] == 0.toByte()) "" else String(code, Charsets.US_ASCII)
                    }
                val cells = ints(input, CELLS + 1)
                val lat = shorts(input, n)
                val lon = shorts(input, n)
                val country = ByteArray(n).also { input.readFully(it) }
                val nameOffsets = ints(input, n)
                val pool = ByteArray(input.readInt()).also { input.readFully(it) }
                val regions = Array(input.readUnsignedShort()) { string(input) }
                val region = shorts(input, n)
                val population = bytes(input, n)
                val order = ints(input, n)
                if (cells[CELLS] != n) throw IOException("cell table ends at ${cells[CELLS]}, not at $n")
                log.i(TAG, "Loaded $n places and ${regions.size} regions")
                Base(datasetId, countries, cells, lat, lon, country, nameOffsets, pool, regions, region, population, order)
            }
        } catch (e: OtherVersion) {
            log.w(TAG, "Place data ${e.message}; there are no places")
            null
        } catch (e: IOException) {
            log.e(TAG, "Place data could not be read", e)
            null
        } catch (e: RuntimeException) {
            // Data that does not fit its own sizes; without places rather than failing every lookup.
            log.e(TAG, "Place data is damaged", e)
            null
        }

    private fun loadPack(
        language: String,
        datasetId: Long,
    ): NamePack? =
        try {
            read("names-$language.bin")?.use { input ->
                expect(input, PACK_MAGIC)
                val id = input.readLong()
                val code = ByteArray(2).also { input.readFully(it) }
                if (id != datasetId) {
                    log.w(TAG, "Name pack $language belongs to dataset ${hex(id)}, not ${hex(datasetId)}; it is ignored")
                    return@use null
                }
                val m = input.readInt()
                val indices = IntArray(m)
                val offsets = IntArray(m + 1)
                val pool = ByteArrayOutputStream()
                for (k in 0 until m) {
                    indices[k] = input.readInt()
                    val bytes = ByteArray(input.readUnsignedShort()).also { input.readFully(it) }
                    pool.write(bytes)
                    offsets[k + 1] = pool.size()
                }
                val r = input.readUnsignedShort()
                val regionIndices = IntArray(r)
                val regionNames =
                    Array(r) {
                        regionIndices[it] = input.readUnsignedShort()
                        string(input)
                    }
                val order = ints(input, m)
                log.i(TAG, "Loaded $m names and $r region names for ${String(code, Charsets.US_ASCII)}")
                NamePack(indices, offsets, pool.toByteArray(), regionIndices, regionNames, order)
            }
        } catch (e: OtherVersion) {
            log.w(TAG, "Name pack $language ${e.message}; it is ignored")
            null
        } catch (e: IOException) {
            log.e(TAG, "Name pack $language could not be read", e)
            null
        } catch (e: RuntimeException) {
            log.e(TAG, "Name pack $language is damaged", e)
            null
        }

    private fun read(file: String): DataInputStream? = open(file)?.let { DataInputStream(BufferedInputStream(GZIPInputStream(it, BUFFER))) }

    private fun expect(
        input: DataInputStream,
        magic: String,
    ) {
        val bytes = ByteArray(magic.length).also { input.readFully(it) }
        if (String(bytes, Charsets.US_ASCII) != magic) throw IOException("not a $magic file")
        val version = input.readUnsignedShort()
        if (version != FORMAT_VERSION) throw OtherVersion("has format version $version, this app reads $FORMAT_VERSION")
    }

    private fun string(input: DataInputStream): String = String(bytes(input, input.readUnsignedShort()), Charsets.UTF_8)

    private fun ints(
        input: InputStream,
        count: Int,
    ): IntArray = IntArray(count).also { ByteBuffer.wrap(bytes(input, count * 4)).asIntBuffer().get(it) }

    private fun shorts(
        input: InputStream,
        count: Int,
    ): ShortArray = ShortArray(count).also { ByteBuffer.wrap(bytes(input, count * 2)).asShortBuffer().get(it) }

    private fun bytes(
        input: InputStream,
        count: Int,
    ): ByteArray {
        val buf = ByteArray(count)
        if (input.readFully(buf) != count) throw IOException("place data ends early")
        return buf
    }

    /** A place of the base: its index, GeoNames' own name and the country code (empty without one). */
    data class Place(
        val index: Int,
        val name: String,
        val country: String,
    )

    /** A search result (spec `place-search` › Content of a result), named in the language of the search. */
    data class PlaceHit(
        val name: String,
        val region: String?,
        val country: String?,
        val countryCode: String?,
        val latitude: Double,
        val longitude: Double,
    )

    private class Candidate(
        val index: Int,
        val exact: Boolean,
        val population: Int,
        val folded: String,
    )

    /** A data file of another format version: an older or newer APK's, not damage. */
    private class OtherVersion(
        message: String,
    ) : IOException(message)

    private class Base(
        val datasetId: Long,
        val countries: Array<String>,
        val cells: IntArray,
        val lat: ShortArray,
        val lon: ShortArray,
        val country: ByteArray,
        val nameOffsets: IntArray,
        val pool: ByteArray,
        val regions: Array<String>,
        private val regionOf: ShortArray,
        private val populationClass: ByteArray,
        val order: IntArray,
    ) {
        val size: Int get() = order.size

        fun name(i: Int): String {
            val end = if (i + 1 < nameOffsets.size) nameOffsets[i + 1] else pool.size
            return String(pool, nameOffsets[i], end - nameOffsets[i], Charsets.UTF_8)
        }

        /** The index into [regions], or -1 without a region. */
        fun region(i: Int): Int = (regionOf[i].toInt() and 0xFFFF).let { if (it == NO_REGION) -1 else it }

        fun population(i: Int): Int = populationClass[i].toInt() and 0xFF

        fun latitude(i: Int): Double = degrees(cellOf(i) / COLUMNS - 90, lat[i])

        fun longitude(i: Int): Double = degrees(cellOf(i) % COLUMNS - 180, lon[i])

        private fun degrees(
            cellStart: Int,
            offset: Short,
        ): Double = Math.round(cellStart * UNITS + offset) / UNITS

        /** The cell of place [i]: the last cell whose start is at or before [i] (empty cells share their start). */
        private fun cellOf(i: Int): Int {
            var lo = 0
            var hi = CELLS - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (cells[mid] <= i) lo = mid else hi = mid - 1
            }
            return lo
        }
    }

    private class NamePack(
        private val indices: IntArray,
        private val offsets: IntArray,
        private val pool: ByteArray,
        private val regionIndices: IntArray,
        val regionNames: Array<String>,
        val order: IntArray,
    ) {
        val size: Int get() = order.size

        /** The place index of entry [k]. */
        fun place(k: Int): Int = indices[k]

        /** The name of entry [k]. */
        fun name(k: Int): String = String(pool, offsets[k], offsets[k + 1] - offsets[k], Charsets.UTF_8)

        /** The name of [place] in this language, or `null` where it is GeoNames' own. */
        fun nameOf(place: Int): String? {
            val k = indices.binarySearch(place)
            return if (k < 0) null else name(k)
        }

        fun regionName(region: Int): String? {
            val k = regionIndices.binarySearch(region)
            return if (k < 0) null else regionNames[k]
        }
    }

    companion object {
        const val MAX_DISTANCE_KM = 50.0

        /** The length of a search query after trimming (spec `place-search` › Invalid searches). */
        val QUERY_LENGTH = 2..100

        /** The number of results a search may ask for, and the default. */
        val LIMIT = 1..20
        const val DEFAULT_LIMIT = 10

        private const val KM_PER_DEGREE = 6371.0 * Math.PI / 180
        private const val SEARCH_DEGREES = 0.45
        private const val UNITS = 10_000.0
        private const val ROWS = 180
        private const val COLUMNS = 360
        private const val CELLS = ROWS * COLUMNS
        private const val NO_REGION = 0xFFFF
        private const val FORMAT_VERSION = 2
        private const val BASE_MAGIC = "OFPB"
        private const val PACK_MAGIC = "OFPN"
        private const val BUFFER = 64 * 1024
        private const val TAG = "places"

        /** Exact first, then the larger place, then by folded name, then by index. */
        private val RANK: Comparator<Candidate> =
            compareByDescending<Candidate> { it.exact }
                .thenByDescending { it.population }
                .thenBy { it.folded }
                .thenBy { it.index }

        // Not RANK.reversed(): Comparator's default methods need API 24.
        private val WORST_FIRST = Comparator<Candidate> { a, b -> RANK.compare(b, a) }

        /** Letters that NFD does not take apart (design decision 2 of `place-search`). */
        private val LETTERS =
            mapOf('ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'ł' to "l", 'đ' to "d", 'ð' to "d", 'þ' to "th", 'ı' to "i")

        /**
         * Folds a name for the search, by the rule of `scripts/build-places.py`: lowercase, NFD without combining
         * marks, [LETTERS] replaced, everything but letters and decimal digits a space, spaces collapsed and trimmed.
         */
        fun fold(name: String): String {
            val out = StringBuilder(name.length)
            var space = false

            fun gap() {
                if (space && out.isNotEmpty()) out.append(' ')
                space = false
            }
            if (name.all { it < '\u0080' }) {
                // Plain ASCII, most names: no normalizer needed.
                for (ch in name) {
                    when (ch) {
                        in 'a'..'z', in '0'..'9' -> {
                            gap()
                            out.append(ch)
                        }

                        in 'A'..'Z' -> {
                            gap()
                            out.append(ch + 32)
                        }

                        else -> {
                            space = true
                        }
                    }
                }
                return out.toString()
            }
            val decomposed = Normalizer.normalize(name.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            var i = 0
            while (i < decomposed.length) {
                val cp = decomposed.codePointAt(i)
                i += Character.charCount(cp)
                if (Character.getType(cp) == Character.NON_SPACING_MARK.toInt()) continue
                val mapped = if (cp < 0x10000) LETTERS[cp.toChar()] else null
                when {
                    mapped != null -> {
                        gap()
                        out.append(mapped)
                    }

                    Character.isLetter(cp) || Character.getType(cp) == Character.DECIMAL_DIGIT_NUMBER.toInt() -> {
                        gap()
                        out.appendCodePoint(cp)
                    }

                    else -> {
                        space = true
                    }
                }
            }
            return out.toString()
        }

        /** "[name], country" with the country of [code] named in [locale]; [name] alone if there is no such name. */
        fun label(
            name: String,
            code: String,
            locale: Locale,
        ): String = countryName(code, locale)?.let { "$name, $it" } ?: name

        /** The country of [code] in [locale], or `null` without a code or for one the platform cannot name. */
        fun countryName(
            code: String,
            locale: Locale,
        ): String? {
            if (code.isEmpty()) return null
            val country = Locale("", code).getDisplayCountry(locale)
            return if (country.isEmpty() || country.equals(code, ignoreCase = true)) null else country
        }

        private fun cellRow(lat: Double) = floor(lat).toInt() + 90

        private fun hex(id: Long) = java.lang.Long.toHexString(id)
    }
}
