package io.github.tycho991.openframe.core.places

import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.log.LogLevel
import io.github.tycho991.openframe.core.settings.FramePlace
import io.github.tycho991.openframe.core.testing.TestClock
import io.github.tycho991.openframe.core.testing.bestOfMs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Spec `photo-library`, "Place name from the position" and "Language of the place name", and spec `place-search`. */
class PlaceIndexTest {
    private val log = AppLog(TestClock())
    private val places = PlaceIndex(log)

    @Test
    fun `Photo from Siena is named Siena, Italy in English`() {
        assertEquals("Siena, Italy", places.placeName(43.3188, 11.3308, Locale.ENGLISH))
    }

    @Test
    fun `Photo on the open sea has no place name`() {
        assertNull(places.nearest(30.0, -40.0))
        assertNull(places.placeName(30.0, -40.0, Locale.ENGLISH))
    }

    @Test
    fun `Milan in German is Mailand, Italien`() {
        assertEquals("Mailand, Italien", places.placeName(45.4643, 9.1895, Locale.GERMAN))
    }

    @Test
    fun `Milan in English is Milan, Italy`() {
        assertEquals("Milan, Italy", places.placeName(45.4643, 9.1895, Locale.ENGLISH))
    }

    @Test
    fun `A language without a pack uses GeoNames' own names and the country in that language`() {
        assertEquals("Milan, Italie", places.placeName(45.4643, 9.1895, Locale.FRENCH))
    }

    @Test
    fun `The nearest place is found in the next cell`() {
        // Longyearbyen lies at 78.2233° N, 15.6469° E, about 19 km away and one cell further west, where a degree of
        // longitude is only 23 km wide.
        assertEquals("Longyearbyen", places.nearest(78.22, 16.5)?.name)
    }

    @Test
    fun `The search crosses the date line`() {
        // Egvekinot lies at 66.3232° N, 179.1184° W, about 42 km east of the position across the date line.
        assertEquals("Egvekinot", places.nearest(66.3, 179.95)?.name)
    }

    @Test
    fun `Nothing farther than 50 km counts`() {
        // Savusavu (16.7794° S, 179.3356° E) is the nearest place, about 71 km away.
        assertNull(places.nearest(-16.8, 179.999))
    }

    @Test
    fun `The poles and the edges of the grid do not fail`() {
        assertNull(places.nearest(90.0, 0.0))
        places.nearest(-90.0, 180.0)
        places.nearest(0.0, -180.0)
        places.nearest(89.99, 179.99)
    }

    @Test
    fun `A pack of another dataset is ignored and logged`() {
        val other =
            PlaceIndex(log) { file ->
                val bytes = resource(file)
                if (file == "names-de.bin") ByteArrayInputStream(withOtherDatasetId(bytes)) else ByteArrayInputStream(bytes)
            }
        assertEquals("Milan, Italien", other.placeName(45.4643, 9.1895, Locale.GERMAN))
        assertTrue(log.recent(100).any { it.level == LogLevel.WARN && it.message.contains("Name pack de belongs to dataset") })
    }

    @Test
    fun `Without place data there are no place names`() {
        val none = PlaceIndex(log) { null }
        assertNull(none.placeName(45.4643, 9.1895, Locale.GERMAN))
    }

    @Test
    fun `Damaged place data gives no place names instead of failing every lookup`() {
        // A header that fits, then a negative number of places.
        val negative =
            ByteArrayOutputStream()
                .also { out ->
                    GZIPOutputStream(out).use { gz ->
                        java.io.DataOutputStream(gz).apply {
                            writeBytes("OFPB")
                            writeShort(2)
                            writeLong(1)
                            writeInt(-5)
                            writeShort(0)
                            repeat(180 * 360 + 1) { writeInt(0) }
                        }
                    }
                }.toByteArray()
        for (data in listOf(negative, "not gzip".toByteArray())) {
            val damaged = PlaceIndex(log) { if (it == "base.bin") ByteArrayInputStream(data) else null }
            assertNull(damaged.placeName(45.4643, 9.1895, Locale.GERMAN))
            assertNull(damaged.placeName(45.4643, 9.1895, Locale.GERMAN), "the second lookup does not throw either")
        }
    }

    @Test
    fun `10,000 lookups take under one second`() {
        places.nearest(0.0, 0.0)
        // The fastest of three runs of the same lookups, so a GC pause or a busy CI runner does not fail the test.
        val ms =
            bestOfMs(3) {
                val random = java.util.Random(7)
                repeat(10_000) {
                    // Mostly Europe, where the places are densest.
                    places.nearest(35 + random.nextDouble() * 25, -10 + random.nextDouble() * 40)
                }
            }
        assertTrue(ms < 1000, "10,000 lookups took $ms ms in the fastest of three runs")
    }

    @Test
    fun `Place data of format version 1 gives no places and a warning`() {
        val v1 =
            gzip {
                writeBytes("OFPB")
                writeShort(1)
                writeLong(1)
            }
        val old = PlaceIndex(log) { if (it == "base.bin") ByteArrayInputStream(v1) else null }
        assertNull(old.placeName(45.4643, 9.1895, Locale.GERMAN))
        assertEquals(emptyList<PlaceIndex.PlaceHit>(), old.search("kassel", Locale.ENGLISH, 10))
        assertTrue(log.recent(100).any { it.level == LogLevel.WARN && it.message.contains("format version 1") })
    }

    // --- place-search

    @Test
    fun `Folding drops case, accents and punctuation`() {
        val cases =
            mapOf(
                "São Paulo" to "sao paulo",
                "Łódź" to "lodz",
                "Straße" to "strasse",
                "Saint-Étienne" to "saint etienne",
                "  Frankfurt (Oder) " to "frankfurt oder",
                "Ærøskøbing" to "aeroskobing",
                "ISTANBUL" to "istanbul",
            )
        cases.forEach { (name, folded) -> assertEquals(folded, PlaceIndex.fold(name), name) }
    }

    @Test
    fun `The shipped search orders are sorted under the Kotlin fold`() {
        assertNull(places.unsortedSearchOrder("de"))
    }

    /** A search result can be sent unchanged as the frame's place (design decision 7 of `sun-dimming`). */
    @Test
    fun `Every shipped name fits the frame's place`() {
        val longest = places.longestName("de")
        assertTrue(longest in 1..FramePlace.NAME_MAX_LENGTH, "longest name: $longest characters")
    }

    /** › Search by name › Start of a name. */
    @Test
    fun `Searching frankf finds both Frankfurts`() {
        val names = names("frankf", Locale.ENGLISH)
        assertTrue("Frankfurt am Main" in names && "Frankfurt (Oder)" in names, names.toString())
    }

    /** › Search by name › Without accents. */
    @Test
    fun `Searching munchen in a German frame finds München`() {
        assertTrue("München" in names("munchen", Locale.GERMAN))
    }

    /** › Search by name › Only the start counts. */
    @Test
    fun `Searching main does not find Frankfurt am Main`() {
        assertTrue("Frankfurt am Main" !in names("main", Locale.ENGLISH, 20))
    }

    /** › Names in the frame's language › German name in a German frame. */
    @Test
    fun `Searching mailand in a German frame finds Mailand in Lombardei, Italien`() {
        val hit = places.search("mailand", Locale.GERMAN, 10).first { it.name == "Mailand" }
        assertEquals("Lombardei", hit.region)
        assertEquals("Italien", hit.country)
    }

    /** › Names in the frame's language › Own name in a German frame. */
    @Test
    fun `Searching milan in a German frame finds the same place named Mailand`() {
        val hit = places.search("milan", Locale.GERMAN, 10).first { it.countryCode == "IT" }
        assertEquals("Mailand", hit.name)
    }

    /** › Names in the frame's language › English frame. */
    @Test
    fun `Searching mailand in an English frame does not find Milan`() {
        assertTrue(places.search("mailand", Locale.ENGLISH, 20).none { it.name == "Milan" && it.countryCode == "IT" })
    }

    /** › Names in the frame's language › Own name with a different name in the pack. */
    @Test
    fun `Searching munich in a German frame finds München`() {
        assertTrue("München" in names("munich", Locale.GERMAN))
    }

    /** › Content of a result › Place with region. */
    @Test
    fun `Kassel in an English frame carries Hesse, Germany and its position`() {
        val hit = places.search("kassel", Locale.ENGLISH, 10).first { it.name == "Kassel" }
        assertEquals("Hesse", hit.region)
        assertEquals("Germany", hit.country)
        assertEquals("DE", hit.countryCode)
        assertEquals(51.3, hit.latitude, 0.1)
        assertEquals(9.5, hit.longitude, 0.1)
    }

    /** › Order of the results › Larger place first. */
    @Test
    fun `Frankfurt am Main comes before Frankfurt (Oder)`() {
        val names = names("frankfurt", Locale.ENGLISH)
        assertTrue(names.indexOf("Frankfurt am Main") in 0 until names.indexOf("Frankfurt (Oder)"), names.toString())
    }

    /** › Order of the results › Exact name first, › Equal names told apart. */
    @Test
    fun `Every Neustadt comes before the longer names, larger first, each with region and country`() {
        val hits = places.search("neustadt", Locale.ENGLISH, 20)
        val exact = hits.takeWhile { PlaceIndex.fold(it.name) == "neustadt" }
        assertTrue(exact.size >= 2, hits.toString())
        assertTrue(hits.drop(exact.size).none { PlaceIndex.fold(it.name) == "neustadt" }, hits.toString())
        exact.forEach {
            assertTrue(it.region != null && it.country != null, it.toString())
        }
        assertEquals(exact.size, exact.map { it.latitude to it.longitude }.distinct().size, "each place once")
    }

    @Test
    fun `Among equal names the larger place comes first`() {
        val hits = places.search("neustadt", Locale.ENGLISH, 20).filter { PlaceIndex.fold(it.name) == "neustadt" }
        assertEquals(hits, places.search("neustadt", Locale.ENGLISH, 20).take(hits.size))
    }

    @Test
    fun `A place found by both names counts once`() {
        // München matches "mun" by its German name and Munich does not; "m" names in the pack and the base both match "m".
        val hits = places.search("mu", Locale.GERMAN, 20)
        assertEquals(hits.size, hits.map { it.latitude to it.longitude }.distinct().size, hits.toString())
    }

    /** › Number of results › Default number, › Nothing found. */
    @Test
    fun `A search answers at most limit results and none for an unknown name`() {
        assertEquals(10, places.search("san", Locale.ENGLISH, PlaceIndex.DEFAULT_LIMIT).size)
        assertEquals(20, places.search("san", Locale.ENGLISH, 20).size)
        assertEquals(emptyList<PlaceIndex.PlaceHit>(), places.search("xqzzy", Locale.ENGLISH, 10))
    }

    /** › Search speed (JVM side; the 300 ms on the Lenovo is a device row). */
    @Test
    fun `Searches over every two-letter prefix take under 20 ms each`() {
        places.search("ka", Locale.GERMAN, 10)
        val prefixes = ('a'..'z').flatMap { a -> ('a'..'z').map { b -> "$a$b" } }
        val ms = bestOfMs(3) { prefixes.forEach { places.search(it, Locale.GERMAN, 10) } }
        assertTrue(ms / prefixes.size < 20, "${prefixes.size} searches took $ms ms in the fastest of three runs")
    }

    private fun names(
        query: String,
        locale: Locale,
        limit: Int = 10,
    ): List<String> = places.search(query, locale, limit).map { it.name }

    private fun gzip(write: java.io.DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { java.io.DataOutputStream(it).write() } }.toByteArray()

    private fun resource(file: String): ByteArray = PlaceIndex::class.java.getResourceAsStream("/places/$file")!!.use { it.readBytes() }

    /** The pack with a different dataset ID in its header (magic 4 bytes, version 2 bytes, then the ID). */
    private fun withOtherDatasetId(gzip: ByteArray): ByteArray {
        val raw = GZIPInputStream(ByteArrayInputStream(gzip)).use { it.readBytes() }
        raw[6] = (raw[6].toInt() xor 0xFF).toByte()
        return ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(raw) } }.toByteArray()
    }
}
