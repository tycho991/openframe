package io.github.tycho991.openframe.core.sources

import io.github.tycho991.openframe.core.library.Crop
import io.github.tycho991.openframe.core.library.PhotoEntry
import io.github.tycho991.openframe.core.library.PhotoIndexStore
import io.github.tycho991.openframe.core.library.ScanResult
import io.github.tycho991.openframe.core.library.StoredIndex
import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.platform.DecoderUnavailableException
import io.github.tycho991.openframe.core.platform.ImageException
import io.github.tycho991.openframe.core.platform.MediaEngine
import io.github.tycho991.openframe.core.platform.MediaInfo
import io.github.tycho991.openframe.core.platform.MediaType
import io.github.tycho991.openframe.core.platform.SkipReason
import io.github.tycho991.openframe.core.store.JsonStore
import io.github.tycho991.openframe.core.store.StoreJson
import io.github.tycho991.openframe.core.testing.Fixtures
import io.github.tycho991.openframe.core.testing.JvmMediaEngine
import io.github.tycho991.openframe.core.testing.TestClock
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Spec `remote-sources`: Sync of a folder, No repeated downloads, Vanished photos, A failed sync loses nothing, Storage of
 * the originals, Several sources, Remove a source.
 */
class RemoteSourceTest {
    @TempDir
    lateinit var dir: File

    private val log = AppLog(TestClock())
    private val engine = JvmMediaEngine(supportsHeic = false)
    private val remote = FakeRemoteFolder()
    private val kind = FakeKind { remote }
    private val removedPhotos = ArrayList<PhotoEntry>()
    private var freeBytes = Long.MAX_VALUE / 2

    private val configs: SourceConfigStore by lazy {
        SourceConfigStore(JsonStore(File(dir, "sources.json"), StoredSources.serializer(), TestScope(), log)).also {
            it.load()
            it.add(FakeKind.source("nextcloud"))
        }
    }

    /**
     * Removed photos are reported by the index; `SourceRegistry.photosRemoved` removes their originals later, on its
     * scope, which this test leaves out so that the sync's own removal shows.
     */
    private val index by lazy {
        PhotoIndexStore(JsonStore(File(dir, "index.json"), StoredIndex.serializer(), TestScope(), log)) { removed ->
            removedPhotos += removed
        }.also { it.load() }
    }
    private val originals by lazy { OriginalsStore(File(dir, "originals"), freeBytes = { freeBytes }) }
    private val source by lazy {
        RemoteSource("nextcloud", { configs.get("nextcloud") }, kind, index, engine, originals, log)
    }

    private fun sync(): ScanResult = runBlocking { source.scan() }

    private fun photos() =
        index.library.value.photos.values
            .filter { it.source == "nextcloud" }
            .associateBy { it.path }

    private fun jpg(name: String = "landscape.jpg") = Fixtures.file(name).readBytes()

    @Test
    fun `A new photo is downloaded, indexed and keeps its album`() {
        remote.put("holiday/beach.jpg", jpg(), "e1")
        remote.put("top.png", Fixtures.file("image.png").readBytes(), "e2")
        assertEquals(ScanResult(2, 0, 0, 0), sync())
        val beach = photos().getValue("holiday/beach.jpg")
        assertEquals("holiday", beach.album)
        assertEquals("e1", beach.etag)
        assertEquals(PhotoEntry.idFor("nextcloud", "holiday/beach.jpg"), beach.id)
        assertNull(photos().getValue("top.png").album)
        assertTrue(originals.has(beach))
        assertTrue(beach.width > 0 && beach.height > 0)
    }

    /** Spec `remote-sources`: Sync of a folder › Nested subfolders as sub-albums. */
    @Test
    fun `Nested subfolders as sub-albums`() {
        remote.put("holiday/2024/may/beach.jpg", jpg(), "e1")
        sync()
        assertEquals("holiday/2024/may", photos().getValue("holiday/2024/may/beach.jpg").album)
        assertEquals(
            listOf("holiday", "holiday/2024", "holiday/2024/may"),
            index.library.value.albums.keys
                .toList(),
        )
    }

    private fun clip(name: String = "clip-720p.mp4") = Fixtures.video(name).readBytes()

    /** Spec `remote-sources`: Sync of a folder › Other files. */
    @Test
    fun `Sync of a folder - Other files`() {
        remote.put("clip.mp4", clip())
        remote.put("notes.txt", ByteArray(10))
        remote.put("a.jpg", jpg(), "e1")
        assertEquals(ScanResult(2, 0, 0, 0), sync())
        assertEquals(listOf("a.jpg", "clip.mp4"), remote.downloads, "notes.txt is never downloaded")
        assertEquals(MediaType.VIDEO, photos().getValue("clip.mp4").mediaType, "clip.mp4 is taken as a video")
        assertEquals(MediaType.PHOTO, photos().getValue("a.jpg").mediaType)
        assertTrue(
            index.library.value.skipped
                .isEmpty(),
        )
    }

    /** Spec `remote-sources`: Videos from sources › Clip on a share. */
    @Test
    fun `Videos from sources - Clip on a share`() {
        remote.put("holiday/clip.mp4", clip("clip-rotated.mp4"), "e1")
        assertEquals(ScanResult(1, 0, 0, 0), sync())
        val entry = photos().getValue("holiday/clip.mp4")
        assertEquals(MediaType.VIDEO, entry.mediaType)
        assertEquals(2_000L, entry.durationMs)
        assertEquals(720 to 1280, entry.width to entry.height)
        assertEquals(90, entry.rotation)
        assertEquals(43.3188, entry.gps!!.lat, 1e-6)
        assertTrue(originals.has(entry), "downloaded whole")
        assertEquals(listOf(entry), index.library.value.visible, "it joins the slideshow")
    }

    /** Spec `remote-sources`: Videos from sources › Large video on a share. */
    @Test
    fun `Videos from sources - Large video on a share`() {
        val twoGiB = 2L * 1024 * 1024 * 1024
        remote.put("large.mp4", clip(), "e1", listedSize = twoGiB)
        remote.put("at-limit.mov", clip(), "e2", listedSize = MediaEngine.MAX_VIDEO_BYTES)
        assertEquals(ScanResult(1, 0, 0, 1), sync())
        assertEquals(listOf("at-limit.mov"), remote.downloads, "nothing of the large video is downloaded")
        val skipped =
            index.library.value.skipped
                .single()
        assertEquals("large.mp4" to SkipReason.TOO_LARGE, skipped.path to skipped.reason)
        assertEquals(twoGiB, skipped.fileSize)
        remote.downloads.clear()
        assertEquals(ScanResult(0, 0, 0, 0), sync(), "remembered by size and time")
        assertEquals(emptyList<String>(), remote.downloads)
    }

    /** Spec `remote-sources`: Videos from sources › HEVC on an old frame. */
    @Test
    fun `Videos from sources - HEVC on an old frame`() {
        engine.playableCodecs = setOf("h264", "vp8")
        val hevc = clip("clip-hevc.mov")
        remote.put("clip.mov", hevc, "e1", modifiedMs = 1_760_000_000_000L)
        assertEquals(ScanResult(0, 0, 0, 1), sync())
        assertEquals(listOf("clip.mov"), remote.downloads, "downloaded once")
        val skipped =
            index.library.value.skipped
                .single()
        assertEquals(SkipReason.UNSUPPORTED, skipped.reason, "reported as not supported")
        assertEquals(hevc.size.toLong() to 1_760_000_000_000L, skipped.fileSize to skipped.modifiedMs)
        assertFalse(originals.fileOf(photoEntry("clip.mov")).exists(), "no original kept")
        remote.downloads.clear()
        sync()
        assertEquals(emptyList<String>(), remote.downloads, "not downloaded again while size and time stay the same")
        remote.put("clip.mov", hevc, "e2", modifiedMs = 1_760_000_100_000L)
        sync()
        assertEquals(listOf("clip.mov"), remote.downloads, "a new time is a new file")
    }

    private fun photoEntry(path: String) = PhotoEntry(PhotoEntry.idFor("nextcloud", path), "nextcloud", path, 0, 0, 0, 0, 0, 1)

    @Test
    fun `Nothing changed means no download and the same index`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val version = index.library.value.version
        remote.downloads.clear()
        assertEquals(ScanResult(0, 0, 0, 0), sync())
        assertEquals(emptyList<String>(), remote.downloads)
        assertEquals(version, index.library.value.version)
    }

    @Test
    fun `A photo replaced on the server keeps its ID and hidden state and gets a new version`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val first = photos().getValue("a.jpg")
        index.edit { it.put(first.copy(hidden = true, comment = "Grandma's 80th birthday")) }
        remote.put("a.jpg", Fixtures.file("rotated6.jpg").readBytes(), "e2")
        assertEquals(ScanResult(0, 1, 0, 0), sync())
        val second = photos().getValue("a.jpg")
        assertEquals(first.id, second.id)
        assertTrue(second.hidden)
        assertEquals("Grandma's 80th birthday", second.comment, "Spec photo-library: Comment when the file changes › File replaced")
        assertEquals(first.version + 1, second.version)
        assertEquals("e2", second.etag)
    }

    @Test
    fun `A section and hidden state saved while the sync downloads the new version are kept`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val id = photos().getValue("a.jpg").id
        remote.put("a.jpg", jpg(), "e2")
        // The user saves a section and hides the photo while the new version is being checked.
        val racing =
            object : MediaEngine by engine {
                override fun probe(file: File): MediaInfo {
                    index.edit { it.put(it.get(id)!!.copy(crop = Crop(0.2, 0.8, 2.0), hidden = true)) }
                    return engine.probe(file)
                }
            }
        runBlocking { RemoteSource("nextcloud", { configs.get("nextcloud") }, kind, index, racing, originals, log).scan() }
        val photo = photos().getValue("a.jpg")
        assertEquals(2, photo.version)
        assertEquals(Crop(0.2, 0.8, 2.0), photo.crop)
        assertTrue(photo.hidden)
    }

    @Test
    fun `A section is kept for a file of the same aspect ratio and dropped for another`() {
        // Spec `photo-library`, "Section when the file changes", for a photo of a remote source.
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val crop = Crop(0.2, 0.8, 2.0)
        index.edit { it.put(photos().getValue("a.jpg").copy(crop = crop)) }
        remote.put("a.jpg", jpg(), "e2")
        sync()
        assertEquals(2, photos().getValue("a.jpg").version)
        assertEquals(crop, photos().getValue("a.jpg").crop, "Edited photo of the same size")
        remote.put("a.jpg", Fixtures.file("rotated6.jpg").readBytes(), "e3")
        sync()
        assertEquals(3, photos().getValue("a.jpg").version)
        assertNull(photos().getValue("a.jpg").crop, "Photo cropped elsewhere")
    }

    @Test
    fun `A photo deleted on the server is removed with its original`() {
        remote.put("a.jpg", jpg(), "e1")
        remote.put("b.jpg", jpg(), "e2")
        sync()
        val gone = photos().getValue("b.jpg")
        remote.remove("b.jpg")
        assertEquals(ScanResult(0, 0, 1, 0), sync())
        assertEquals(setOf("a.jpg"), photos().keys)
        assertFalse(originals.has(gone))
        assertEquals(listOf(gone.id), removedPhotos.map { it.id })
    }

    /** Spec `photo-library`: Stable photo IDs › Another file at the path of a removed photo, for a remote source. */
    @Test
    fun `A photo that vanishes from the server and comes back gets a version it never had`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val first = photos().getValue("a.jpg")
        remote.remove("a.jpg")
        sync()
        assertNull(photos()["a.jpg"])
        remote.put("a.jpg", Fixtures.solidJpeg(400, 300, 0xFF0000), "e2")
        sync()
        val back = photos().getValue("a.jpg")
        assertEquals(first.id, back.id)
        assertTrue(back.version > first.version, "${back.version} after ${first.version}")
        remote.put("a.jpg", jpg(), "e3")
        sync()
        assertEquals(back.version + 1, photos().getValue("a.jpg").version, "a changed file: one more")
    }

    @Test
    fun `With removal switched off a vanished photo stays`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        configs.patch(
            "nextcloud",
            kotlinx.serialization.json.buildJsonObject {
                put("removeVanished", kotlinx.serialization.json.JsonPrimitive(false))
            },
        )
        remote.remove("a.jpg")
        assertEquals(ScanResult(0, 0, 0, 0), sync())
        assertEquals(setOf("a.jpg"), photos().keys)
    }

    @Test
    fun `A listing that fails changes nothing`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        remote.listFailure = SourceException(SourceException.Kind.SERVER, "The server answered with an error (HTTP 503)")
        val before = index.library.value
        val failure = assertThrows(SourceException::class.java) { sync() }
        assertEquals(SourceException.Kind.SERVER, failure.kind)
        assertEquals(before.version, index.library.value.version)
        assertEquals(setOf("a.jpg"), photos().keys)
    }

    @Test
    fun `A broken connection in the middle keeps what arrived and removes nothing`() {
        remote.put("a.jpg", jpg(), "e1")
        remote.put("old.jpg", jpg(), "e0")
        sync()
        remote.remove("old.jpg")
        remote.put("b.jpg", jpg(), "e2")
        remote.put("c.jpg", jpg(), "e3")
        remote.beforeDownload =
            { if (it.path == "c.jpg") throw SourceException(SourceException.Kind.UNREACHABLE, "The server cloud was not found") }
        val failure = assertThrows(SourceException::class.java) { sync() }
        assertEquals(SourceException.Kind.UNREACHABLE, failure.kind)
        assertEquals(setOf("a.jpg", "old.jpg", "b.jpg"), photos().keys, "b.jpg arrived, old.jpg is not removed after a failure")
    }

    /** Review finding 2 of `nextcloud-hardening`: a sync as a whole has a time limit. */
    @Test
    fun `A sync that takes longer than two hours stops between downloads and keeps what arrived`() {
        val clock = TestClock()
        val timed = RemoteSource("nextcloud", { configs.get("nextcloud") }, kind, index, engine, originals, log, clock = clock)
        for (i in 1..3) remote.put("p$i.jpg", jpg(), "e$i")
        remote.beforeDownload = { clock.advance(java.time.Duration.ofMinutes(61)) }
        val failure = assertThrows(SourceException::class.java) { runBlocking { timed.scan() } }
        assertEquals(SourceException.Kind.LIMIT, failure.kind)
        assertTrue(failure.message!!.contains("longer than 2 hours"), failure.message)
        assertEquals(listOf("p1.jpg", "p2.jpg"), remote.downloads, "the third is not started")
        assertEquals(setOf("p1.jpg", "p2.jpg"), photos().keys)
    }

    @Test
    fun `A listing that runs past the time limit of the sync ends with that limit`() {
        val clock = TestClock()
        val slow =
            object : RemoteFolder by remote {
                override fun list(
                    recursive: Boolean,
                    cancelled: () -> Boolean,
                ): List<RemoteFile> {
                    // Thousands of slow folder answers: the listing asks between them whether to go on.
                    repeat(100) {
                        clock.advance(java.time.Duration.ofMinutes(5))
                        if (cancelled()) throw SourceException(SourceException.Kind.UNREACHABLE, "The listing was ended")
                    }
                    return emptyList()
                }
            }
        val timed =
            RemoteSource("nextcloud", { configs.get("nextcloud") }, FakeKind { slow }, index, engine, originals, log, clock = clock)
        val failure = assertThrows(SourceException::class.java) { runBlocking { timed.scan() } }
        assertEquals(SourceException.Kind.LIMIT, failure.kind)
        assertTrue(failure.message!!.contains("longer than 2 hours"), failure.message)
        assertTrue(clock.monotonic <= 2 * 60 * 60_000L + 5 * 60_000L)
    }

    /** Spec "Rejected access" › One file refused: only a refused listing is about the folder. */
    @Test
    fun `A refused download is a failure of one file, a refused listing is not`() {
        remote.put("a.jpg", jpg(), "e1")
        remote.beforeDownload =
            { throw SourceException(SourceException.Kind.UNAUTHORIZED, "The server refused the credentials (HTTP 403)") }
        val download = assertThrows(SourceException::class.java) { sync() }
        assertEquals(SourceException.Kind.UNAUTHORIZED to true, download.kind to download.fileOnly)
        remote.listFailure = SourceException(SourceException.Kind.UNAUTHORIZED, "The server refused the credentials (HTTP 401)")
        val listing = assertThrows(SourceException::class.java) { sync() }
        assertEquals(SourceException.Kind.UNAUTHORIZED to false, listing.kind to listing.fileOnly)
    }

    @Test
    fun `A source that is gone as a whole ends the sync at once and removes nothing`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        remote.put("b.jpg", jpg(), "e2")
        remote.put("c.jpg", jpg(), "e3")
        remote.remove("a.jpg")
        var attempts = 0
        remote.beforeDownload = {
            attempts++
            throw SourceException(SourceException.Kind.GONE, "The share on cloud.example.org was not found; it may have been withdrawn")
        }
        val failure = assertThrows(SourceException::class.java) { sync() }
        assertEquals(SourceException.Kind.GONE, failure.kind)
        assertEquals(1, attempts, "no further download is tried")
        assertEquals(setOf("a.jpg"), photos().keys, "nothing is removed after a failure")
    }

    @Test
    fun `A kind without folders lists everything even without subfolders`() {
        val flat =
            RemoteSource(
                "nextcloud",
                { configs.get("nextcloud") },
                FakeKind(listsFlat = true) { remote },
                index,
                engine,
                originals,
                log,
            )
        configs.patch(
            "nextcloud",
            kotlinx.serialization.json.buildJsonObject {
                put("includeSubfolders", kotlinx.serialization.json.JsonPrimitive(false))
            },
        )
        remote.put("album/a.jpg", jpg(), "e1")
        remote.put("top.jpg", jpg(), "e2")
        assertEquals(ScanResult(2, 0, 0, 0), runBlocking { flat.scan() })
        assertEquals(ScanResult(0, 0, 1, 0), sync(), "a kind with folders does not list the subfolder, so its photo goes")
    }

    @Test
    fun `A file that cannot be decoded is skipped and not downloaded again`() {
        remote.put("broken.jpg", Fixtures.file("broken.jpg").readBytes(), "e1")
        remote.put("heic.heic", Fixtures.file("photo.heic").readBytes(), "e2")
        remote.put("ok.jpg", jpg(), "e3")
        assertEquals(ScanResult(1, 0, 0, 2), sync())
        val skipped =
            index.library.value.skipped
                .filter { it.source == "nextcloud" }
                .associateBy { it.path }
        assertEquals(SkipReason.CORRUPT, skipped.getValue("broken.jpg").reason)
        assertEquals(SkipReason.UNSUPPORTED, skipped.getValue("heic.heic").reason)
        assertEquals(setOf("ok.jpg"), photos().keys)
        remote.downloads.clear()
        sync()
        assertEquals(emptyList<String>(), remote.downloads)
    }

    @Test
    fun `A file that vanished after the listing is not a skipped file`() {
        remote.put("a.jpg", jpg(), "e1")
        remote.beforeDownload = { remote.remove(it.path) }
        assertEquals(ScanResult(0, 0, 0, 0), sync())
        assertEquals(emptyList<Any>(), index.library.value.skipped)
    }

    @Test
    fun `Not enough free storage stops the sync before a download`() {
        remote.put("a.jpg", jpg(), "e1")
        freeBytes = 50L * 1024 * 1024
        val failure = assertThrows(SourceException::class.java) { sync() }
        assertEquals(SourceException.Kind.STORAGE, failure.kind)
        assertEquals(emptyList<String>(), remote.downloads)
    }

    /** Spec `remote-sources` › Originals survive a power cut › Original of 0 bytes. */
    @Test
    fun `An original of 0 bytes is fetched again by a rendering and by a sync`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val photo = photos().getValue("a.jpg")
        originals.fileOf(photo).writeBytes(ByteArray(0))
        remote.downloads.clear()
        assertEquals(jpg().size.toLong(), source.original(photo).length())
        assertEquals(listOf("a.jpg"), remote.downloads)

        originals.fileOf(photo).writeBytes(ByteArray(0))
        remote.downloads.clear()
        sync()
        assertEquals(listOf("a.jpg"), remote.downloads)
        assertEquals(jpg().size.toLong(), originals.fileOf(photo).length())
    }

    /** Spec `remote-sources` › Quarantine kept by a sync › Crash during the sync. */
    @Test
    fun `A sync keeps a quarantine set while it ran`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val id = photos().getValue("a.jpg").id
        originals.fileOf(photos().getValue("a.jpg")).delete()
        // The decoder crashes on the photo while the sync fetches its original again.
        val crashing =
            object : MediaEngine by engine {
                override fun probe(file: File): MediaInfo {
                    index.edit { it.put(it.get(id)!!.let { p -> p.copy(quarantinedVersion = p.version) }) }
                    return engine.probe(file)
                }
            }
        runBlocking { RemoteSource("nextcloud", { configs.get("nextcloud") }, kind, index, crashing, originals, log).scan() }
        assertTrue(photos().getValue("a.jpg").quarantined)
    }

    /** Spec `remote-sources` › Quarantine kept by a sync › Retry during the sync. */
    @Test
    fun `A sync keeps a retry made while it ran`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val id = photos().getValue("a.jpg").id
        index.edit { it.put(it.get(id)!!.let { p -> p.copy(quarantinedVersion = p.version) }) }
        originals.fileOf(photos().getValue("a.jpg")).delete()
        // The user retries the photo while the sync fetches its original again.
        val retrying =
            object : MediaEngine by engine {
                override fun probe(file: File): MediaInfo {
                    index.edit { it.put(it.get(id)!!.copy(quarantinedVersion = null)) }
                    return engine.probe(file)
                }
            }
        runBlocking { RemoteSource("nextcloud", { configs.get("nextcloud") }, kind, index, retrying, originals, log).scan() }
        assertFalse(photos().getValue("a.jpg").quarantined)
    }

    /** Spec `remote-sources` › A download holds up only its own photo › Long download; design decision 3 of `core-storage-fixes`. */
    @Test
    fun `A slow download holds up no other photo`() {
        // Two photos whose IDs shared one of the 16 locks before: a hold on the first held up the second.
        val paths = (0 until 1000).map { "p$it.jpg" }
        val (slow, other) =
            paths
                .groupBy { (PhotoEntry.idFor("nextcloud", it).hashCode() and Int.MAX_VALUE) % 16 }
                .values
                .first { it.size >= 2 }
        remote.put(slow, jpg(), "e1")
        remote.put(other, jpg(), "e2")
        sync()
        val slowPhoto = photos().getValue(slow)
        val otherPhoto = photos().getValue(other)
        originals.fileOf(slowPhoto).delete()
        originals.fileOf(otherPhoto).delete()
        val holding = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        remote.beforeDownload = {
            if (it.path == slow) {
                holding.countDown()
                release.await()
            }
        }
        val pool =
            java.util.concurrent.Executors
                .newFixedThreadPool(2)
        try {
            val first = pool.submit<File> { source.original(slowPhoto) }
            assertTrue(holding.await(10, java.util.concurrent.TimeUnit.SECONDS), "the slow download started")
            val second = pool.submit<File> { source.original(otherPhoto) }
            assertEquals(jpg().size.toLong(), second.get(10, java.util.concurrent.TimeUnit.SECONDS).length())
            release.countDown()
            assertEquals(jpg().size.toLong(), first.get(10, java.util.concurrent.TimeUnit.SECONDS).length())
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test
    fun `A removed original comes back by a sync while the budget has room`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val before = photos().getValue("a.jpg")
        val libraryVersion = index.library.value.version
        originals.fileOf(before).delete()
        remote.downloads.clear()
        // Only the original comes back: the photo, its version and the library are not touched, and nothing is counted.
        assertEquals(ScanResult(0, 0, 0, 0), sync())
        assertEquals(listOf("a.jpg"), remote.downloads)
        assertTrue(originals.has(before))
        assertEquals(before, photos().getValue("a.jpg"))
        assertEquals(libraryVersion, index.library.value.version)
    }

    @Test
    fun `A new photo gets its GPS position`() {
        remote.put("siena.jpg", jpg("gps-siena.jpg"), "e1")
        remote.put("plain.jpg", jpg(), "e2")
        sync()
        val siena = photos().getValue("siena.jpg")
        assertEquals(43.3188, siena.gps!!.lat, 1e-6)
        assertEquals(PhotoEntry.METADATA_VERSION, siena.metadataVersion)
        assertNull(photos().getValue("plain.jpg").gps)
        assertEquals(PhotoEntry.METADATA_VERSION, photos().getValue("plain.jpg").metadataVersion)
    }

    /** Spec `photo-library`: Metadata of photos already in the index › Remote photo without its original. */
    @Test
    fun `Remote photo without its original`() {
        remote.put("siena.jpg", jpg("gps-siena.jpg"), "e1")
        sync()
        // As a build before the GPS position left it, and with the original removed from the frame's storage.
        val old = photos().getValue("siena.jpg").copy(gps = null, metadataVersion = 0)
        index.edit { it.put(old.copy(hidden = true)) }
        originals.fileOf(old).delete()
        assertNull(photos().getValue("siena.jpg").gps)
        remote.downloads.clear()
        // The ETag is unchanged: the photo stays the same, it only takes the position of the download over, which is
        // not counted as an update of the photo.
        assertEquals(ScanResult(0, 0, 0, 0), sync())
        assertEquals(listOf("siena.jpg"), remote.downloads)
        val after = photos().getValue("siena.jpg")
        assertEquals(43.3188, after.gps!!.lat, 1e-6)
        assertEquals(PhotoEntry.METADATA_VERSION, after.metadataVersion)
        assertEquals(old.version, after.version, "Not a new image version: nothing is rendered again")
        assertTrue(after.hidden)
        // Read once: the next download of the same ETag leaves the entry alone.
        val libraryVersion = index.library.value.version
        originals.fileOf(after).delete()
        assertEquals(ScanResult(0, 0, 0, 0), sync())
        assertEquals(libraryVersion, index.library.value.version)
    }

    /** The trim after a sync does not count the originals of photos that vanished in it (review of `library-performance`). */
    @Test
    fun `Originals of vanished photos do not make the trim evict ones that stay`() {
        // Three originals of 400 KiB and a budget of 1 MiB: only the vanished one has to go.
        val padded = jpg() + ByteArray(400 * 1024)
        for (name in listOf("a.jpg", "b.jpg", "c.jpg")) remote.put(name, padded, "e-$name")
        sync()
        File(dir, "tight.json").writeText(
            StoreJson.encodeToString(
                StoredSources.serializer(),
                StoredSources(sources = listOf(FakeKind.source("nextcloud").copy(originalsBudgetMb = 1))),
            ),
        )
        val tightConfigs =
            SourceConfigStore(JsonStore(File(dir, "tight.json"), StoredSources.serializer(), TestScope(), log)).also { it.load() }
        val tight = RemoteSource("nextcloud", { tightConfigs.get("nextcloud") }, kind, index, engine, originals, log)
        val (a, b, c) = listOf("a.jpg", "b.jpg", "c.jpg").map { photos().getValue(it) }
        remote.remove("c.jpg")
        runBlocking { tight.scan() }
        assertFalse(originals.has(c), "the vanished photo's original is gone")
        assertTrue(originals.has(a) && originals.has(b), "the ones that stay are not evicted")
    }

    /** Review of `library-performance`: the trims during the downloads do not count vanished originals either. */
    @Test
    fun `A download during a sync does not evict originals because of vanished ones`() {
        val padded = jpg() + ByteArray(600 * 1024)
        for (name in listOf("a.jpg", "b.jpg", "c.jpg")) remote.put(name, padded, "e-$name")
        sync()
        val (a, b, c) = listOf("a.jpg", "b.jpg", "c.jpg").map { photos().getValue(it) }
        listOf(a, b, c).forEachIndexed { i, e -> originals.fileOf(e).setLastModified(1_000L * (i + 1)) }
        File(dir, "tight.json").writeText(
            StoreJson.encodeToString(
                StoredSources.serializer(),
                StoredSources(sources = listOf(FakeKind.source("nextcloud").copy(originalsBudgetMb = 2))),
            ),
        )
        val tightConfigs =
            SourceConfigStore(JsonStore(File(dir, "tight.json"), StoredSources.serializer(), TestScope(), log)).also { it.load() }
        val tight = RemoteSource("nextcloud", { tightConfigs.get("nextcloud") }, kind, index, engine, originals, log)
        remote.remove("c.jpg")
        remote.put("d.jpg", padded, "e-d.jpg")
        runBlocking { tight.scan() }
        val d = photos().getValue("d.jpg")
        assertFalse(originals.has(c))
        assertTrue(originals.has(a) && originals.has(b) && originals.has(d), "the ones that stay are not evicted")
    }

    @Test
    fun `A library larger than the budget is not downloaded again at every run`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val entry = photos().getValue("a.jpg")
        // A budget of 0 MB (not settable through the API, but a file from an older version could hold anything).
        File(dir, "tight.json").writeText(
            StoreJson.encodeToString(
                StoredSources.serializer(),
                StoredSources(sources = listOf(FakeKind.source("nextcloud").copy(originalsBudgetMb = 0))),
            ),
        )
        val tightConfigs =
            SourceConfigStore(JsonStore(File(dir, "tight.json"), StoredSources.serializer(), TestScope(), log)).also {
                it.load()
            }
        val tightSource = RemoteSource("nextcloud", { tightConfigs.get("nextcloud") }, kind, index, engine, originals, log)
        originals.fileOf(entry).delete()
        remote.downloads.clear()
        runBlocking { tightSource.scan() }
        runBlocking { tightSource.scan() }
        assertEquals(emptyList<String>(), remote.downloads)
        // A rendering still gets its original, and the trim does not take it away again at once.
        val file = tightSource.original(entry)
        assertTrue(file.isFile)
        assertEquals(listOf("a.jpg"), remote.downloads)
    }

    @Test
    fun `A rendering fetches a removed original`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val entry = photos().getValue("a.jpg")
        originals.fileOf(entry).delete()
        remote.downloads.clear()
        assertTrue(source.original(entry).isFile)
        assertEquals(listOf("a.jpg"), remote.downloads)
        remote.downloads.clear()
        source.original(entry)
        assertEquals(emptyList<String>(), remote.downloads, "an original that is there is not fetched")
    }

    /**
     * Spec `remote-sources`: Storage of the originals › Removed original on a nearly full frame, › Storage almost full
     * (design decision 1 of `library-performance`).
     */
    @Test
    fun `Below the reserve only a rendering somebody awaits downloads, down to 100 MiB free`() {
        val mib = 1024L * 1024
        val reserve = 600 * mib
        val store = OriginalsStore(File(dir, "reserved"), freeBytes = { freeBytes }, reserveBytes = reserve)
        val reserved = RemoteSource("nextcloud", { configs.get("nextcloud") }, kind, index, engine, store, log)
        remote.put("a.jpg", jpg(), "e1")
        runBlocking { reserved.scan() }
        val entry = photos().getValue("a.jpg")
        store.fileOf(entry).delete()
        remote.downloads.clear()
        val size = entry.fileSize
        freeBytes = OriginalsStore.ON_DEMAND_FLOOR_BYTES + size + 1000
        val ahead = assertThrows(SourceException::class.java) { reserved.original(entry) }
        assertEquals(SourceException.Kind.STORAGE, ahead.kind, "a rendering ahead keeps the reserve")
        assertEquals(emptyList<String>(), remote.downloads)
        assertTrue(reserved.original(entry, onDemand = true).isFile, "an awaited one goes below it")
        assertEquals(listOf("a.jpg"), remote.downloads)
        assertEquals(OriginalsStore.ON_DEMAND_FLOOR_BYTES, freeBytes - remote.limits.last().roomBytes(), "its limit keeps the floor")

        store.fileOf(entry).delete()
        remote.downloads.clear()
        freeBytes = OriginalsStore.ON_DEMAND_FLOOR_BYTES + size - 1
        val full = assertThrows(SourceException::class.java) { reserved.original(entry, onDemand = true) }
        assertEquals(SourceException.Kind.STORAGE, full.kind, "not below the floor")
        assertEquals(emptyList<String>(), remote.downloads)

        // A sync keeps the reserve: nothing new is downloaded.
        freeBytes = OriginalsStore.ON_DEMAND_FLOOR_BYTES + size + 1000
        remote.put("b.jpg", jpg(), "e2")
        val sync = assertThrows(SourceException::class.java) { runBlocking { reserved.scan() } }
        assertEquals(SourceException.Kind.STORAGE, sync.kind)
        assertEquals(emptyList<String>(), remote.downloads)
        assertTrue(photos().containsKey("a.jpg"), "the photo stays in the library")
    }

    @Test
    fun `A rendering of a removed source or with a failing download fails`() {
        remote.put("a.jpg", jpg(), "e1")
        sync()
        val entry = photos().getValue("a.jpg")
        originals.fileOf(entry).delete()
        remote.beforeDownload = { throw SourceException(SourceException.Kind.UNREACHABLE, "The server cloud is not reachable") }
        assertThrows(SourceException::class.java) { source.original(entry) }
        assertFalse(originals.has(entry))
        configs.remove("nextcloud")
        assertEquals(SourceException.Kind.NOT_FOUND, assertThrows(SourceException::class.java) { source.original(entry) }.kind)
    }

    @Test
    fun `The store removes the originals unused for the longest time first`() {
        val store = OriginalsStore(File(dir, "lru"))
        val entries = (1..3).map { PhotoEntry("nextcloud-$it", "nextcloud", "p$it.jpg", 1, 1, 0, 0, 0, 1) }
        for ((i, e) in entries.withIndex()) {
            store.fileOf(e).writeBytes(ByteArray(1000))
            store.fileOf(e).setLastModified(10_000L + i * 1000L)
        }
        assertEquals(1, store.trim(2_000))
        assertFalse(store.has(entries[0]), "the oldest is gone")
        assertTrue(store.has(entries[1]) && store.has(entries[2]))
    }

    @Test
    fun `Using an original makes it the youngest`() {
        val store = OriginalsStore(File(dir, "touch"), now = { 50_000 })
        val entries = (1..2).map { PhotoEntry("nextcloud-$it", "nextcloud", "p$it.jpg", 1, 1, 0, 0, 0, 1) }
        for ((i, e) in entries.withIndex()) {
            store.fileOf(e).writeBytes(ByteArray(1000))
            store.fileOf(e).setLastModified(10_000L + i * 1000L)
        }
        store.touch(entries[0])
        store.trim(1_000)
        assertTrue(store.has(entries[0]))
        assertFalse(store.has(entries[1]))
    }

    @Test
    fun `The file that was just fetched is not trimmed away`() {
        val store = OriginalsStore(File(dir, "keep"))
        val entry = PhotoEntry("nextcloud-1", "nextcloud", "p.jpg", 1, 1, 0, 0, 0, 1)
        store.fileOf(entry).writeBytes(ByteArray(1000))
        assertEquals(0, store.trim(0, keep = store.fileOf(entry)))
        assertTrue(store.has(entry))
    }

    @Test
    fun `Leftovers of a cut off download are removed at the start`() {
        val folder = File(dir, "leftover").apply { mkdirs() }
        File(folder, "nextcloud-1.jpg.part").writeBytes(ByteArray(10))
        File(folder, "nextcloud-2.jpg").writeBytes(ByteArray(10))
        OriginalsStore(folder)
        assertEquals(listOf("nextcloud-2.jpg"), folder.list().orEmpty().toList())
    }

    @Test
    fun `A removed source does nothing, and a sync that ran across the removal applies nothing`() {
        remote.put("a.jpg", jpg(), "e1")
        remote.beforeDownload = { configs.remove("nextcloud") }
        assertEquals(ScanResult(0, 0, 0, 0), sync())
        assertEquals(emptyMap<String, PhotoEntry>(), photos())
        remote.beforeDownload = {}
        remote.downloads.clear()
        assertEquals(ScanResult(0, 0, 0, 0), sync())
        assertEquals(emptyList<String>(), remote.downloads)
    }

    @Test
    fun `A switched off source does nothing`() {
        remote.put("a.jpg", jpg(), "e1")
        configs.patch(
            "nextcloud",
            kotlinx.serialization.json.buildJsonObject { put("enabled", kotlinx.serialization.json.JsonPrimitive(false)) },
        )
        assertEquals(ScanResult(0, 0, 0, 0), sync())
        assertEquals(emptyList<String>(), remote.downloads)
    }

    /** Spec `photo-library`: Image size limits; design decision 4 of `crash-resilience`. */
    @Test
    fun `An engine running out of memory skips the file and the sync succeeds`() {
        engine.probeFailure = { if (it.name.contains(PhotoEntry.idFor("nextcloud", "b.jpg"))) OutOfMemoryError("test") else null }
        remote.put("a.jpg", jpg(), "e1")
        remote.put("b.jpg", jpg(), "e2")
        val result = sync()
        assertEquals(1, result.added)
        assertEquals(1, result.skipped)
        assertEquals(setOf("a.jpg"), photos().keys)
        assertEquals(
            listOf("b.jpg" to SkipReason.CORRUPT),
            index.library.value.skipped
                .map { it.path to it.reason },
        )
    }

    /** Spec `photo-library`: Skipped after a decoder crash. */
    @Test
    fun `A file that crashes the decoder is skipped as crashed and not downloaded again`() {
        engine.probeFailure = {
            if (it.name.contains(PhotoEntry.idFor("nextcloud", "b.jpg"))) ImageException(SkipReason.CRASHED, "died") else null
        }
        remote.put("a.jpg", jpg(), "e1")
        remote.put("b.jpg", jpg(), "e2")
        sync()
        val skip =
            index.library.value.skipped
                .single()
        assertEquals("b.jpg" to SkipReason.CRASHED, skip.path to skip.reason)
        val listed = remote.list(true).single { it.path == "b.jpg" }
        assertEquals(listed.size to listed.modifiedMs, skip.fileSize to skip.modifiedMs, "size and time from the listing")
        remote.downloads.clear()
        sync()
        assertEquals(emptyList<String>(), remote.downloads, "not downloaded again")
    }

    /** The index as a build with [version] loads it, after the previous one has stored its own. */
    private fun indexOf(
        version: Long?,
        previous: PhotoIndexStore? = null,
    ): PhotoIndexStore {
        previous?.let { runBlocking { it.flush() } }
        return PhotoIndexStore(
            JsonStore(File(dir, "index.json"), StoredIndex.serializer(), TestScope(), log),
            log,
            version,
        ).also { it.load() }
    }

    private fun syncOn(
        index: PhotoIndexStore,
        recheck: Boolean = false,
    ): ScanResult =
        runBlocking { RemoteSource("nextcloud", { configs.get("nextcloud") }, kind, index, engine, originals, log).scan(recheck) }

    private fun rechecks() = log.recent(100).count { it.message.endsWith("are checked again after the update") }

    /** Spec `photo-library` › Skipped files after an update › Clip the new version plays, for a source. */
    @Test
    fun `After an update a file skipped as unsupported is downloaded once more and joins the library`() {
        engine.playableCodecs = setOf("h264", "vp8")
        remote.put("clip.mov", clip("clip-hevc.mov"), "e1")
        remote.put("broken.jpg", Fixtures.file("broken.jpg").readBytes(), "e2")
        val old = indexOf(1800)
        assertEquals(ScanResult(0, 0, 0, 2), syncOn(old))
        engine.playableCodecs = setOf("h264", "vp8", "hevc")
        val updated = indexOf(1801, old)
        remote.downloads.clear()
        assertEquals(ScanResult(1, 0, 0, 0), syncOn(updated))
        assertEquals(listOf("clip.mov"), remote.downloads, "the damaged file is not downloaded again")
        assertEquals(
            MediaType.VIDEO,
            updated.library.value.photos.values
                .single()
                .mediaType,
        )
        assertEquals(
            listOf("broken.jpg"),
            updated.library.value.skipped
                .map { it.path },
        )
        assertEquals(1, rechecks())
        remote.downloads.clear()
        syncOn(updated)
        assertEquals(emptyList<String>(), remote.downloads)
        assertEquals(1, rechecks(), "logged once")
    }

    /** Spec `photo-library` › Skipped after a decoder crash › Crash again after an update. */
    @Test
    fun `A file that crashed is fetched once after an update and stays crashed if it crashes again`() {
        engine.probeFailure = {
            if (it.name.contains(PhotoEntry.idFor("nextcloud", "b.jpg"))) ImageException(SkipReason.CRASHED, "died") else null
        }
        remote.put("b.jpg", jpg(), "e2")
        val old = indexOf(1800)
        syncOn(old)
        val updated = indexOf(1801, old)
        remote.downloads.clear()
        assertEquals(ScanResult(0, 0, 0, 1), syncOn(updated))
        assertEquals(listOf("b.jpg"), remote.downloads, "fetched once more")
        val skip =
            updated.library.value.skipped
                .single()
        assertEquals(SkipReason.CRASHED to 1801L, skip.reason to skip.appVersionCode)
        remote.downloads.clear()
        syncOn(updated)
        assertEquals(emptyList<String>(), remote.downloads, "not again until the next update")
    }

    /** Design decision 2 of `recheck-skipped-after-update`: `too_large` is not checked again. */
    @Test
    fun `A large video is not fetched after an update`() {
        remote.put("large.mp4", clip(), "e1", listedSize = 2L * 1024 * 1024 * 1024)
        val old = indexOf(1800)
        syncOn(old)
        val updated = indexOf(1801, old)
        assertEquals(ScanResult(0, 0, 0, 0), syncOn(updated))
        assertEquals(ScanResult(0, 0, 0, 0), syncOn(updated, recheck = true), "nor on request")
        assertEquals(emptyList<String>(), remote.downloads)
        assertEquals(
            1800L,
            updated.library.value.skipped
                .single()
                .appVersionCode,
        )
    }

    /** Spec `remote-sources` › Sync on request › Clip checked again on request. */
    @Test
    fun `A sync on request downloads a clip skipped as unsupported once more and adds it when the frame plays it`() {
        engine.playableCodecs = setOf("h264", "vp8")
        remote.put("clip.mov", clip("clip-hevc.mov"), "e1")
        val index = indexOf(1801)
        syncOn(index)
        assertEquals(
            SkipReason.UNSUPPORTED,
            index.library.value.skipped
                .single()
                .reason,
        )
        engine.playableCodecs = setOf("h264", "vp8", "hevc")
        remote.downloads.clear()
        assertEquals(ScanResult(0, 0, 0, 0), syncOn(index), "a scheduled sync leaves it alone")
        assertEquals(emptyList<String>(), remote.downloads)
        assertEquals(ScanResult(1, 0, 0, 0), syncOn(index, recheck = true))
        assertEquals(listOf("clip.mov"), remote.downloads)
        assertTrue(
            index.library.value.skipped
                .isEmpty(),
        )
        assertEquals(0, rechecks(), "no update, so no line about one")
    }

    /** Spec `remote-sources` › Sync on request › Scheduled sync. */
    @Test
    fun `A sync on request keeps a clip that still cannot be played, and the next scheduled sync does not download it`() {
        engine.playableCodecs = setOf("h264", "vp8")
        remote.put("clip.mov", clip("clip-hevc.mov"), "e1")
        val index = indexOf(1801)
        syncOn(index)
        remote.downloads.clear()
        assertEquals(ScanResult(0, 0, 0, 1), syncOn(index, recheck = true))
        assertEquals(listOf("clip.mov"), remote.downloads)
        assertEquals(
            SkipReason.UNSUPPORTED,
            index.library.value.skipped
                .single()
                .reason,
        )
        remote.downloads.clear()
        syncOn(index)
        assertEquals(emptyList<String>(), remote.downloads)
    }

    /** Spec `remote-sources` › Sync on request: `corrupt` is not checked again. */
    @Test
    fun `A sync on request does not download a corrupt file again`() {
        remote.put("broken.jpg", Fixtures.file("broken.jpg").readBytes(), "e1")
        val index = indexOf(1801)
        syncOn(index)
        remote.downloads.clear()
        assertEquals(ScanResult(0, 0, 0, 0), syncOn(index, recheck = true))
        assertEquals(emptyList<String>(), remote.downloads)
    }

    /** Spec `kiosk-host`: Decoding in a separate process › Decoder cannot be started. */
    @Test
    fun `A decoder that cannot be started leaves no skip entry, and the next sync adds the files`() {
        engine.probeFailure = { DecoderUnavailableException("not bound") }
        remote.put("a.jpg", jpg(), "e1")
        remote.put("b.jpg", jpg(), "e2")
        val result = sync()
        assertEquals(0, result.skipped)
        assertEquals(emptyList<Any>(), index.library.value.skipped)
        assertEquals(emptyMap<String, PhotoEntry>(), photos())
        assertEquals(listOf("a.jpg"), remote.downloads, "the sync stops at the first file")

        engine.probeFailure = { null }
        sync()
        assertEquals(setOf("a.jpg", "b.jpg"), photos().keys)
    }
}
