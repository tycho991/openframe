package io.github.tycho991.openframe.core.library

import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.platform.GeoPoint
import io.github.tycho991.openframe.core.platform.MediaType
import io.github.tycho991.openframe.core.platform.SkipReason
import io.github.tycho991.openframe.core.store.JsonStore
import io.github.tycho991.openframe.core.store.StoreJson
import io.github.tycho991.openframe.core.testing.TestClock
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PhotoIndexStoreTest {
    @TempDir
    lateinit var dir: File

    private val log = AppLog(TestClock())

    private fun store() = PhotoIndexStore(JsonStore(File(dir, "index.json"), StoredIndex.serializer(), TestScope(), log)).also { it.load() }

    private fun entry(
        path: String,
        taken: Long = 0,
        hidden: Boolean = false,
    ) = PhotoEntry(PhotoEntry.idFor("local", path), "local", path, 4, 3, taken, 10, 1, 1, hidden)

    /** Design decision 4 of `library-performance`: one notification when photos leave the index. */
    @Test
    fun `The listener gets exactly the entries that left the index`() {
        val reports = mutableListOf<List<PhotoEntry>>()
        val s = PhotoIndexStore(JsonStore(File(dir, "index.json"), StoredIndex.serializer(), TestScope(), log)) { reports += it }
        s.load()
        val a = entry("a.jpg")
        val b = entry("b.jpg")
        val c = entry("c.jpg")
        s.edit {
            it.put(a)
            it.put(b)
            it.put(c)
        }
        assertEquals(emptyList<List<PhotoEntry>>(), reports, "nothing left")
        s.edit { it.put(b.copy(version = 2)) }
        assertEquals(emptyList<List<PhotoEntry>>(), reports, "a new version is no removal")
        s.edit { it.remove(a.id) }
        assertEquals(listOf(listOf(a)), reports)
        s.edit { it.skip(SkippedFile("local", "b.jpg", SkipReason.CORRUPT, 1, 2)) }
        assertEquals(listOf(b.copy(version = 2)), reports.last(), "skipped, with the entry as it was")
        s.edit {
            it.remove(c.id)
            it.put(c)
        }
        assertEquals(2, reports.size, "removed and put back is no removal")
        s.edit { it.remove("local-unknown") }
        s.edit { }
        assertEquals(2, reports.size, "an edit without a change reports nothing")
    }

    /** An applied edit stays applied when the cleanup after it fails (review of `library-performance`). */
    @Test
    fun `A failing listener does not make an applied edit fail`() {
        val log = AppLog(TestClock())
        val s = PhotoIndexStore(JsonStore(File(dir, "index.json"), StoredIndex.serializer(), TestScope(), log), log) { error("closed") }
        s.load()
        val a = entry("a.jpg")
        s.edit { it.put(a) }
        val result = s.edit { it.remove(a.id) }
        assertEquals(a, result)
        assertFalse(
            s.library.value.photos
                .containsKey(a.id),
        )
        assertTrue(log.recent(10).any { it.message.startsWith("Cleaning up after 1 removed photos failed") })
    }

    @Test
    fun `A new entry gets a version above every earlier one`() {
        val s = store()
        s.edit { it.put(entry("a.jpg")) }
        s.edit { it.remove(entry("a.jpg").id) }
        val version = s.edit { it.newVersion }
        assertEquals(s.library.value.version + 1, version.toLong())
        assertTrue(version > 1)
        s.edit { edit -> assertEquals(edit.newVersion, edit.versionFor(null)) }
        s.edit { edit -> assertEquals(8, edit.versionFor(entry("x.jpg").copy(version = 7))) }
    }

    @Test
    fun `Round trip and restart`() =
        runBlocking {
            val s = store()
            s.edit {
                it.put(entry("holiday/a.jpg", 2))
                it.put(entry("b.jpg", 1))
                it.setAlbumHidden("family", true)
                it.skip(SkippedFile("local", "x.heic", SkipReason.UNSUPPORTED, 5, 6))
            }
            s.flush()
            val reloaded = store().library.value
            assertEquals(s.library.value.photos, reloaded.photos)
            assertEquals(mapOf("family" to true), reloaded.albumStates)
            assertEquals(listOf("x.heic"), reloaded.skipped.map { it.path })
            assertEquals(s.library.value.version, reloaded.version)
        }

    @Test
    fun `Version changes only on modification`() {
        val s = store()
        val v0 = s.library.value.version
        s.edit { it.put(entry("a.jpg")) }
        val v1 = s.library.value.version
        assertNotEquals(v0, v1)
        s.edit { it.put(entry("a.jpg")) }
        assertEquals(v1, s.library.value.version, "same content, no new version")
        s.edit { it.remove(entry("a.jpg").id) }
        assertNotEquals(v1, s.library.value.version)
    }

    @Test
    fun `Visibility from photo and album`() {
        val s = store()
        s.edit {
            it.put(entry("holiday/1.jpg", 1))
            it.put(entry("holiday/2.jpg", 2, hidden = true))
            it.put(entry("family/3.jpg", 3))
            it.put(entry("4.jpg", 4))
        }
        assertEquals(
            listOf("holiday/1.jpg", "family/3.jpg", "4.jpg"),
            s.library.value.visible
                .map { it.path },
        )
        s.edit { it.setAlbumHidden("holiday", true) }
        assertEquals(
            listOf("family/3.jpg", "4.jpg"),
            s.library.value.visible
                .map { it.path },
        )
    }

    @Test
    fun `Stable IDs`() {
        assertEquals(PhotoEntry.idFor("local", "holiday/1.jpg"), PhotoEntry.idFor("local", "holiday/1.jpg"))
        assertNotEquals(PhotoEntry.idFor("local", "holiday/1.jpg"), PhotoEntry.idFor("local", "holiday/2.jpg"))
        assertEquals(true, PhotoEntry.idFor("local", "a.jpg").matches(Regex("local-[0-9a-f]{40}")))
    }

    @Test
    fun `An index from before the GPS position loads with metadata version 0`() {
        val photo = entry("a.jpg")
        File(dir, "index.json").writeText(
            """
            {"photos":[{"id":"${photo.id}","source":"local","path":"a.jpg","width":4,"height":3,
            "takenAtMs":0,"fileSize":10,"modifiedMs":1,"version":1,"hidden":false}],"skipped":[],"libraryVersion":3}
            """.trimIndent(),
        )
        val loaded =
            store()
                .library.value.photos.values
                .single()
        assertEquals(0, loaded.metadataVersion)
        assertEquals(null, loaded.gps)
        assertEquals(null, loaded.comment)
    }

    @Test
    fun `Comment, position and metadata version survive a restart`() =
        runBlocking {
            val s = store()
            val photo = entry("a.jpg").copy(comment = "Grandma's 80th birthday", gps = GeoPoint(43.3188, 11.3308), metadataVersion = 1)
            s.edit { it.put(photo) }
            s.flush()
            assertEquals(
                photo,
                store()
                    .library.value.photos.values
                    .single(),
            )
        }

    /** Design decision 1 of `video-support`; its migration plan: an index of a build before videos holds only photos. */
    @Test
    fun `An index from before videos loads as photos`() {
        val photo = entry("a.jpg")
        File(dir, "index.json").writeText(
            """
            {"photos":[{"id":"${photo.id}","source":"local","path":"a.jpg","width":4,"height":3,
            "takenAtMs":0,"fileSize":10,"modifiedMs":1,"version":1,"hidden":false,"metadataVersion":1}],
            "skipped":[],"libraryVersion":3}
            """.trimIndent(),
        )
        val loaded =
            store()
                .library.value.photos.values
                .single()
        assertEquals(MediaType.PHOTO, loaded.mediaType)
        assertEquals(null, loaded.durationMs)
        assertEquals(0, loaded.rotation)
        assertFalse(loaded.isVideo)
    }

    @Test
    fun `A video with its length and rotation survives a restart, and the stored entry names it`() =
        runBlocking {
            val s = store()
            val clip = entry("clip.mp4").copy(mediaType = MediaType.VIDEO, durationMs = 12_500, rotation = 90, metadataVersion = 1)
            s.edit { it.put(clip) }
            s.flush()
            assertEquals(
                clip,
                store()
                    .library.value.photos.values
                    .single(),
            )
            val stored =
                Json
                    .parseToJsonElement(File(dir, "index.json").readText())
                    .jsonObject["photos"]!!
                    .jsonArray
                    .single()
                    .jsonObject
            assertEquals("VIDEO", stored["mediaType"]!!.jsonPrimitive.content)
            assertEquals("12500", stored["durationMs"]!!.jsonPrimitive.content)
            assertEquals("90", stored["rotation"]!!.jsonPrimitive.content)
        }

    /** Design decisions 1 and 4 of `rotate-photos`. */
    @Test
    fun `An entry keeps its turn, and one without it loads with 0`() =
        runBlocking {
            val s = store()
            val turned = entry("turned.jpg").copy(turn = 90, metadataVersion = 1)
            s.edit { it.put(turned) }
            s.flush()
            val loaded =
                store()
                    .library.value.photos.values
                    .single()
            assertEquals(turned, loaded)
            assertEquals(90, loaded.turn)
            // The index keeps the file's dimensions; the shown ones swap.
            assertEquals(4, loaded.width)
            assertEquals(3, loaded.shownWidth)
            assertEquals(4, loaded.shownHeight)

            val plain = entry("plain.jpg")
            File(dir, "index.json").writeText(
                """
                {"photos":[{"id":"${plain.id}","source":"local","path":"plain.jpg","width":4,"height":3,
                "takenAtMs":0,"fileSize":10,"modifiedMs":1,"version":1,"hidden":false,"metadataVersion":1}],
                "skipped":[],"libraryVersion":3}
                """.trimIndent(),
            )
            val old =
                store()
                    .library.value.photos.values
                    .single()
            assertEquals(0, old.turn)
            assertEquals(4, old.shownWidth)
            assertEquals(3, old.shownHeight)
        }

    /** An index as the build before nested albums stored it: no `albumStates`, `holiday` hidden. */
    private fun writePreviousFormat() {
        val photo = entry("holiday/2024/beach.jpg")
        File(dir, "index.json").writeText(
            """
            {"photos":[{"id":"${photo.id}","source":"local","path":"holiday/2024/beach.jpg","width":4,"height":3,
            "takenAtMs":0,"fileSize":10,"modifiedMs":1,"version":1,"hidden":false}],
            "hiddenAlbums":["holiday"],"skipped":[],"libraryVersion":7}
            """.trimIndent(),
        )
    }

    /** Spec `photo-library`: Album states kept across the update › Hidden album with a deeper folder. */
    @Test
    fun `Hidden album of the previous format stays hidden for a deeper folder`() {
        writePreviousFormat()
        val library = store().library.value
        val photo = library.photos.values.single()
        assertEquals("holiday/2024", photo.album)
        assertFalse(library.isVisible(photo), "stays invisible to the slideshow")
        assertEquals(emptyList<PhotoEntry>(), library.visible)
        assertFalse("holiday/2024" in library.albumStates, "no setting of its own")
        assertFalse(library.albums.getValue("holiday/2024").overridesParent)
        assertEquals(mapOf("holiday" to true), library.albumStates)
    }

    @Test
    fun `The saved index still lists the hidden albums for an older build`() =
        runBlocking {
            writePreviousFormat()
            val s = store()
            s.edit { it.put(entry("other/x.jpg")) }
            s.edit { it.setAlbumHidden("other", true) }
            s.flush()
            val saved = Json.parseToJsonElement(File(dir, "index.json").readText()).jsonObject
            assertEquals(
                setOf("holiday", "other"),
                saved["hiddenAlbums"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet(),
            )
            assertEquals(setOf("holiday", "other"), saved["albumStates"]!!.jsonObject.keys)
            // An older build reads only hiddenAlbums and ignores the rest.
            val older = StoreJson.decodeFromString(PreviousStoredIndex.serializer(), File(dir, "index.json").readText())
            assertEquals(setOf("holiday", "other"), older.hiddenAlbums)
        }

    @Test
    fun `An index saved again by an older build keeps no redundant exceptions`() {
        // Written by this build with `a/b` hidden, then `a` hidden by an older build, which drops albumStates.
        val photo = entry("a/b/x.jpg")
        File(dir, "index.json").writeText(
            """
            {"photos":[{"id":"${photo.id}","source":"local","path":"a/b/x.jpg","width":4,"height":3,
            "takenAtMs":0,"fileSize":10,"modifiedMs":1,"version":1,"hidden":false}],
            "hiddenAlbums":["a/b","a"],"skipped":[],"libraryVersion":3}
            """.trimIndent(),
        )
        val library = store().library.value
        assertEquals(mapOf("a" to true), library.albumStates)
        assertFalse(library.albums.getValue("a/b").overridesParent)
        assertFalse(library.isVisible(library.photos.values.single()))
    }

    /** The stored index of the build before nested albums, as far as album states go. */
    @Serializable
    private data class PreviousStoredIndex(
        val hiddenAlbums: Set<String> = emptySet(),
    )

    /** Design decision 3 of `crash-resilience`: a new skip reason stays readable for an older build. */
    @Test
    fun `A new skip reason is stored as corrupt with a detail, and an unknown one loads as corrupt`() =
        runBlocking {
            val s = store()
            s.edit {
                it.skip(SkippedFile("local", "strip.png", SkipReason.TOO_LARGE, 10, 1))
                it.skip(SkippedFile("local", "old.heic", SkipReason.UNSUPPORTED, 10, 1))
            }
            s.flush()
            val stored = File(dir, "index.json").readText()
            assertTrue(""""path":"strip.png","reason":"CORRUPT","detail":"too_large"""" in stored, stored)
            assertTrue(""""path":"old.heic","reason":"UNSUPPORTED","fileSize"""" in stored, stored)
            assertEquals(
                mapOf("strip.png" to SkipReason.TOO_LARGE, "old.heic" to SkipReason.UNSUPPORTED),
                store()
                    .library.value.skipped
                    .associate { it.path to it.reason },
            )

            File(dir, "index.json").writeText(
                """{"skipped":[{"source":"local","path":"a.jpg","reason":"EXPLODED","fileSize":1,"modifiedMs":1},""" +
                    """{"source":"local","path":"b.jpg","reason":"CORRUPT","detail":"future_reason","fileSize":1,"modifiedMs":1}]}""",
            )
            assertEquals(
                listOf(SkipReason.CORRUPT, SkipReason.CORRUPT),
                store()
                    .library.value.skipped
                    .map { it.reason },
            )
        }

    private fun versioned(version: Long?) =
        PhotoIndexStore(JsonStore(File(dir, "index.json"), StoredIndex.serializer(), TestScope(), log), log, version).also { it.load() }

    /** Design decision 1 of `recheck-skipped-after-update`. */
    @Test
    fun `A skip keeps the version that made it, and one without it loads with none`() =
        runBlocking {
            val s = versioned(1801)
            s.edit { it.skip(SkippedFile("local", "clip.mp4", SkipReason.UNSUPPORTED, 10, 1, appVersionCode = 5)) }
            assertEquals(
                1801L,
                s.library.value.skipped
                    .single()
                    .appVersionCode,
                "stamped with the running version",
            )
            s.flush()
            assertEquals(
                1801L,
                versioned(1801)
                    .library.value.skipped
                    .single()
                    .appVersionCode,
            )

            File(dir, "index.json").writeText(
                """{"skipped":[{"source":"local","path":"a.mp4","reason":"UNSUPPORTED","fileSize":1,"modifiedMs":1}]}""",
            )
            assertEquals(
                null,
                versioned(1801)
                    .library.value.skipped
                    .single()
                    .appVersionCode,
            )
        }

    /** The index stays readable by a build before `recheck-skipped-after-update` (proposal, Impact). */
    @Test
    fun `An older build reads a skip with a version`() =
        runBlocking {
            val s = versioned(1801)
            s.edit {
                it.skip(SkippedFile("local", "clip.mp4", SkipReason.UNSUPPORTED, 10, 1))
                it.skip(SkippedFile("local", "big.png", SkipReason.TOO_LARGE, 20, 2))
            }
            s.flush()
            val stored = File(dir, "index.json").readText()
            assertTrue(""""appVersionCode":1801""" in stored, stored)
            val older = StoreJson.decodeFromString(PreviousSkipIndex.serializer(), stored)
            assertEquals(
                listOf(
                    PreviousSkippedFile("local", "big.png", "CORRUPT", "too_large", 20, 2),
                    PreviousSkippedFile("local", "clip.mp4", "UNSUPPORTED", null, 10, 1),
                ),
                older.skipped,
            )
        }

    /** The stored skipped files of a build before `recheck-skipped-after-update`. */
    @Serializable
    private data class PreviousSkipIndex(
        val skipped: List<PreviousSkippedFile> = emptyList(),
    )

    @Serializable
    private data class PreviousSkippedFile(
        val source: String,
        val path: String,
        val reason: String,
        val detail: String? = null,
        val fileSize: Long,
        val modifiedMs: Long,
    )

    /** Design decisions 2 and 3 of `recheck-skipped-after-update`. */
    @Test
    fun `A skip holds by size and time, and once more by version for unsupported and crashed`() {
        fun skip(
            reason: SkipReason,
            version: Long?,
        ) = SkippedFile("local", "f", reason, 10, 1, version)
        val running = versioned(1801)
        val unknown = versioned(null)
        for (reason in SkipReason.entries) {
            val rechecked = reason == SkipReason.UNSUPPORTED || reason == SkipReason.CRASHED
            assertEquals(rechecked, reason.recheckedAfterUpdate, "$reason")
            assertTrue(running.skipHolds(skip(reason, 1801), 10, 1), "$reason, same version")
            assertEquals(!rechecked, running.skipHolds(skip(reason, 1800), 10, 1), "$reason, another version")
            assertEquals(!rechecked, running.skipHolds(skip(reason, null), 10, 1), "$reason, entry without a version")
            assertTrue(unknown.skipHolds(skip(reason, 1800), 10, 1), "$reason, running version unknown")
            assertTrue(unknown.skipHolds(skip(reason, null), 10, 1), "$reason, both unknown")
            assertFalse(running.skipHolds(skip(reason, 1801), 11, 1), "$reason, other size")
            assertFalse(running.skipHolds(skip(reason, 1801), 10, 2), "$reason, other time")
            assertEquals(!rechecked, running.skipHolds(skip(reason, 1801), 10, 1, recheck = true), "$reason, on request")
            assertEquals(!rechecked, unknown.skipHolds(skip(reason, null), 10, 1, recheck = true), "$reason, on request, unknown")
            assertEquals(rechecked, running.staleByVersion(skip(reason, 1800)), "$reason, stale by version")
            assertFalse(running.staleByVersion(skip(reason, 1801)), "$reason, current")
            assertFalse(unknown.staleByVersion(skip(reason, 1800)), "$reason, running version unknown")
        }
    }
}
