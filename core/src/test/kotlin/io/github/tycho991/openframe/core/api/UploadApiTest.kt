package io.github.tycho991.openframe.core.api

import io.github.tycho991.openframe.core.http.ApiJson
import io.github.tycho991.openframe.core.library.PhotoLibrary
import io.github.tycho991.openframe.core.platform.MediaEngine
import io.github.tycho991.openframe.core.platform.MediaType
import io.github.tycho991.openframe.core.testing.FakePlatform
import io.github.tycho991.openframe.core.testing.Fixtures
import io.github.tycho991.openframe.core.testing.JvmMediaEngine
import io.github.tycho991.openframe.core.testing.TestFrame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.SequenceInputStream

/** Spec `photo-library`: Upload. */
class UploadApiTest {
    @TempDir
    lateinit var dir: File

    private val platform = FakePlatform()
    private val frame by lazy { TestFrame(dir, JvmMediaEngine(supportsHeic = false), platform) }
    private val jpeg = Fixtures.file("landscape.jpg").readBytes()
    private val clip = Fixtures.video("clip-720p.mp4").readBytes()

    @AfterEach
    fun tearDown() = frame.close()

    /** All files in the photo folder except the hidden upload folder, relative and sorted. */
    private fun files() =
        frame.photos
            .walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(frame.photos).invariantSeparatorsPath }
            .filterNot { it.startsWith(".upload/") }
            .sorted()
            .toList()

    private fun result(res: io.github.tycho991.openframe.core.testing.Res) =
        ApiJson.decodeFromString(UploadResultDto.serializer(), res.body())

    @Test
    fun `Upload into album`() {
        val res = frame.upload("family", "a.jpg" to jpeg, "b.jpg" to jpeg)
        assertEquals(201, res.statusCode())
        val photos = result(res).photos
        assertEquals(listOf("family/a.jpg", "family/b.jpg"), photos.map { it.path })
        assertEquals(listOf("family/a.jpg", "family/b.jpg"), files())
        // In the index immediately, without a scan.
        assertEquals(photos.map { it.id }.toSet(), frame.core.library.index.library.value.photos.keys)
        assertEquals(2, frame.notified.size, "reported to the MediaStore")
        assertTrue(
            frame.photos
                .resolve(".upload")
                .listFiles()
                .orEmpty()
                .isEmpty(),
            "no leftovers in the upload folder",
        )
    }

    @Test
    fun `Upload without album`() {
        val res = frame.upload(null, "x.png" to Fixtures.file("image.png").readBytes())
        assertEquals(201, res.statusCode())
        assertEquals(null, result(res).photos.single().album)
        assertEquals(listOf("x.png"), files())
    }

    @Test
    fun `Upload into a sub-album`() {
        val res = frame.upload("family/2025", "a.jpg" to jpeg)
        assertEquals(201, res.statusCode())
        assertEquals("family/2025", result(res).photos.single().album)
        assertEquals(listOf("family/2025/a.jpg"), files())
    }

    @Test
    fun `Path traversal`() {
        assertEquals(201, frame.upload(null, "../../evil.jpg" to jpeg).statusCode())
        assertEquals(201, frame.upload("../../x", "..\\..\\win.jpg" to jpeg).statusCode())
        assertEquals(201, frame.upload("a/../../x", "c.jpg" to jpeg).statusCode())
        assertEquals(201, frame.upload("/./ .hidden//b/", "d.jpg" to jpeg).statusCode())
        // Dots and spaces in turn: one pass of trimming would leave `..` behind.
        assertEquals(201, frame.upload(".. ../.. ..", ".. ..jpg" to jpeg).statusCode())
        assertEquals(listOf("a/x/c.jpg", "evil.jpg", "hidden/b/d.jpg", "jpg.jpg", "x/win.jpg"), files())
        assertFalse(File(dir, "evil.jpg").exists())
        assertFalse(File(dir, "x").exists())
        val outside =
            dir
                .walkTopDown()
                .filter {
                    it.isFile && !it.startsWith(frame.photos) &&
                        it.name in setOf("evil.jpg", "win.jpg", "c.jpg", "d.jpg", "jpg.jpg", "..jpg")
                }.toList()
        assertEquals(emptyList<File>(), outside, "no file outside the photo folder")
    }

    @Test
    fun `Album path too long`() {
        val tooLong = (1..3).joinToString("/") { "a".repeat(64) } + "/" + "b".repeat(61)
        assertEquals(256, tooLong.length)
        val res = frame.upload(tooLong, "a.jpg" to jpeg)
        assertEquals(400, res.statusCode())
        val error = Json.parseToJsonElement(res.body()).jsonObject["error"]!!.jsonObject
        assertEquals("invalid_album", error["code"]!!.jsonPrimitive.content)
        assertEquals(setOf("album"), error["fields"]!!.jsonObject.keys)
        assertEquals(emptyList<String>(), files(), "stores nothing")
        assertEquals(201, frame.upload(tooLong.dropLast(1), "a.jpg" to jpeg).statusCode(), "255 characters are allowed")
    }

    private fun errorOf(res: io.github.tycho991.openframe.core.testing.Res) =
        Json.parseToJsonElement(res.body()).jsonObject["error"]!!.jsonObject

    private fun utf8Bytes(text: String) = text.toByteArray(Charsets.UTF_8).size

    /** The name survives a round trip through UTF-8: a lone half of a surrogate pair would not. */
    private fun assertValidUtf8(name: String) {
        assertEquals(name, String(name.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertFalse(name.contains('\uFFFD'), name)
    }

    /** Spec `photo-library`: Names of uploaded files › Long name in another script. */
    @Test
    fun `A long name in another script is cut to 200 bytes and keeps its extension`() {
        val res = frame.upload(null, "日".repeat(90) + ".jpg" to jpeg)
        assertEquals(201, res.statusCode(), res.body())
        val path = result(res).photos.single().path
        assertTrue(path.endsWith(".jpg"), path)
        assertTrue(utf8Bytes(path) <= 200, "${utf8Bytes(path)} bytes")
        assertEquals("日".repeat(65) + ".jpg", path, "whole characters only")
        assertEquals(listOf(path), files())
    }

    /** Spec `photo-library`: Names of uploaded files › Emoji at the cut. */
    @Test
    fun `An emoji at the cut is kept whole or dropped`() {
        // 195 bytes, then an emoji of four bytes across the budget of 196 for the stem.
        val res = frame.upload(null, "a".repeat(195) + "😀" + "b".repeat(20) + ".jpg" to jpeg)
        assertEquals(201, res.statusCode(), res.body())
        val path = result(res).photos.single().path
        assertValidUtf8(path)
        assertEquals("a".repeat(195) + ".jpg", path)
        val kept = result(frame.upload(null, "a".repeat(190) + "😀" + "b".repeat(20) + ".jpg" to jpeg)).photos.single().path
        assertValidUtf8(kept)
        assertEquals("a".repeat(190) + "😀" + "bb.jpg", kept, "the whole emoji")
    }

    @Test
    fun `A long name without an image extension stays below 255 bytes with the appended one`() {
        val res = frame.upload(null, "x".repeat(296) + ".bin" to jpeg)
        assertEquals(201, res.statusCode(), res.body())
        val path = result(res).photos.single().path
        assertEquals("x".repeat(200) + ".jpg", path)
        assertTrue(utf8Bytes(path) < 255)
    }

    /** Spec `photo-library`: Names of uploaded files › Album level is a file. */
    @Test
    fun `An album level that is a file is refused with invalid_album`() {
        File(frame.photos, "family").apply { parentFile.mkdirs() }.writeBytes(ByteArray(3))
        val res = frame.upload("family/2025", "a.jpg" to jpeg)
        assertEquals(400, res.statusCode())
        val error = errorOf(res)
        assertEquals("invalid_album", error["code"]!!.jsonPrimitive.content)
        assertEquals(setOf("album"), error["fields"]!!.jsonObject.keys)
        assertEquals(listOf("family"), files(), "stores nothing")
        assertTrue(
            frame.core.library.index.library.value.photos
                .isEmpty(),
        )
    }

    /** Spec `photo-library`: Upload into an album in another letter case › Album in lower case. */
    @Test
    fun `An upload into an album in another letter case goes into the existing folder`() {
        File(frame.photos, "Holiday").mkdirs()
        val res = frame.upload("holiday", "x.jpg" to jpeg)
        assertEquals(201, res.statusCode(), res.body())
        val photo = result(res).photos.single()
        assertEquals("Holiday/x.jpg", photo.path)
        assertEquals("Holiday", photo.album)
        assertEquals(listOf("Holiday/x.jpg"), files())
        frame.scan()
        assertEquals(
            photo.id,
            frame.core.library.index.library.value.photos.values
                .single()
                .id,
            "the same ID after a scan",
        )
    }

    /**
     * The reference frames' photo folder does not tell letter case apart: `holiday` "exists" when only `Holiday` is
     * there, but its listing shows `Holiday`. Simulated with a folder `holiday` that the listing does not show.
     */
    @Test
    fun `On a folder that does not tell letter case apart the upload goes by the listing`() {
        File(frame.photos, "Holiday").mkdirs()
        File(frame.photos, "holiday").mkdirs()
        frame.core.library.listNames = { dir -> dir.list()?.filter { it != "holiday" }?.toTypedArray() }
        val res = frame.upload("holiday", "x.jpg" to jpeg)
        assertEquals(201, res.statusCode(), res.body())
        assertEquals("Holiday/x.jpg", result(res).photos.single().path)
    }

    /**
     * On the frames' file system a file `Photo.JPG` also answers to `photo.jpg`. Simulated with a file `photo.jpg` that
     * the listing does not show: the refused upload must not delete it (review of `library-performance`).
     */
    @Test
    fun `A refused album never deletes a file of the same name in another letter case`() {
        val photo = File(frame.photos, "photo.jpg").apply { parentFile.mkdirs() }.also { it.writeBytes(jpeg) }
        File(frame.photos, "Photo.JPG").writeBytes(jpeg)
        frame.core.library.listNames = { dir -> dir.list()?.filter { it != "photo.jpg" }?.toTypedArray() }
        val res = frame.upload("photo.jpg/2025", "a.jpg" to jpeg)
        assertEquals(400, res.statusCode(), res.body())
        assertTrue(photo.isFile, "the file stays")
    }

    @Test
    fun `A folder that cannot be listed refuses the upload and deletes nothing`() {
        val family = File(frame.photos, "family").apply { parentFile.mkdirs() }.also { it.writeBytes(jpeg) }
        frame.core.library.listNames = { null }
        val res = frame.upload("family/2025", "a.jpg" to jpeg)
        assertEquals(500, res.statusCode(), res.body())
        assertEquals("album_unreadable", errorOf(res)["code"]!!.jsonPrimitive.content)
        assertTrue(family.isFile, "the file stays")
        assertEquals(listOf("family"), files())
    }

    @Test
    fun `A failed upload into a new album leaves no new folder`() {
        File(frame.photos, "family").mkdirs()
        var renames = 0
        frame.core.library.renameFile = { from, to -> ++renames < 2 && from.renameTo(to) }
        val res = frame.upload("family/new/2025", "a.jpg" to jpeg, "b.jpg" to jpeg)
        assertEquals(500, res.statusCode())
        assertTrue(File(frame.photos, "family").isDirectory, "the folder that was there stays")
        assertFalse(File(frame.photos, "family/new").exists(), "the folders of the upload go")
    }

    /** Spec `photo-library`: Names of uploaded files › Second file fails. */
    @Test
    fun `When the second file cannot be put in place nothing is stored`() {
        frame.upload("family", "old.jpg" to jpeg)
        val version = frame.core.library.index.library.value.version
        var renames = 0
        frame.core.library.renameFile = { from, to -> ++renames < 2 && from.renameTo(to) }
        val res = frame.upload("family", "a.jpg" to jpeg, "b.jpg" to jpeg)
        assertEquals(500, res.statusCode())
        assertEquals(listOf("family/old.jpg"), files(), "neither file stays")
        assertEquals(version, frame.core.library.index.library.value.version, "the library is unchanged")
        assertTrue(
            frame.photos
                .resolve(".upload")
                .listFiles()
                .orEmpty()
                .isEmpty(),
            "no leftovers",
        )
    }

    /** Spec `photo-library`: Upload › Same name, within one request. */
    @Test
    fun `Two files of the same name in one request get distinct names in one edit`() {
        val version = frame.core.library.index.library.value.version
        frame.notifiedTogether.clear()
        val res = frame.upload("family", "a.jpg" to jpeg, "a.jpg" to Fixtures.file("rotated6.jpg").readBytes(), "A.jpg" to jpeg)
        assertEquals(201, res.statusCode(), res.body())
        assertEquals(listOf("family/a.jpg", "family/a (1).jpg", "family/A (2).jpg"), result(res).photos.map { it.path })
        assertEquals(version + 1, frame.core.library.index.library.value.version, "one edit")
        assertEquals(1, frame.notifiedTogether.size, "one report to the media store")
    }

    @Test
    fun `Same name`() {
        frame.upload("family", "a.jpg" to jpeg)
        val res = frame.upload("family", "a.jpg" to Fixtures.file("rotated6.jpg").readBytes())
        assertEquals("family/a (1).jpg", result(res).photos.single().path)
        assertEquals(jpeg.size.toLong(), File(frame.photos, "family/a.jpg").length(), "existing file not overwritten")
    }

    @Test
    fun `Unsupported format`() {
        val res = frame.upload("family", "a.jpg" to jpeg, "note.txt" to "hello".toByteArray())
        assertEquals(415, res.statusCode())
        assertEquals(emptyList<String>(), files(), "nothing stored, not even the valid file")
        assertEquals(415, frame.upload(null, "photo.heic" to Fixtures.file("photo.heic").readBytes()).statusCode(), "HEIC on an old device")
        assertEquals(415, frame.upload(null, "damaged.jpg" to Fixtures.file("broken.jpg").readBytes()).statusCode())
        assertEquals(emptyList<String>(), files())
    }

    /** Spec `photo-library`: Upload › Upload of a video. */
    @Test
    fun `Upload of a video`() {
        val res = frame.upload("family", "clip.mp4" to clip, "clip" to clip)
        assertEquals(201, res.statusCode(), res.body())
        assertEquals(listOf("family/clip.mp4", "family/clip (1).mp4"), result(res).photos.map { it.path }, "the extension is added")
        assertEquals(listOf("family/clip (1).mp4", "family/clip.mp4"), files())
        val entries = frame.core.library.index.library.value.photos.values
        assertEquals(2, entries.size)
        assertTrue(entries.all { it.mediaType == MediaType.VIDEO && it.durationMs == 2_000L }, "in the index immediately as videos")
    }

    /** Design decision 4 of `video-support`: an uploaded portrait clip keeps its rotation for the display. */
    @Test
    fun `Upload of a portrait clip stores its rotation`() {
        val res = frame.upload(null, "portrait.mp4" to Fixtures.video("clip-rotated.mp4").readBytes())
        assertEquals(201, res.statusCode(), res.body())
        val entry =
            frame.core.library.index.library.value.photos.values
                .single()
        assertEquals(720 to 1280, entry.width to entry.height)
        assertEquals(90, entry.rotation)
    }

    /** Spec `photo-library`: Upload › Unsupported format, with a video the device cannot play. */
    @Test
    fun `Unsupported format - a video the device cannot play`() {
        frame.engine.playableCodecs = setOf("h264")
        val res = frame.upload("family", "a.jpg" to jpeg, "clip.mov" to Fixtures.video("clip-hevc.mov").readBytes())
        assertEquals(415, res.statusCode())
        assertEquals("unsupported_video", errorOf(res)["code"]!!.jsonPrimitive.content)
        assertEquals(emptyList<String>(), files(), "nothing stored, not even the photo")
        val sound = frame.upload(null, "sound.mp4" to Fixtures.video("audio-only.mp4").readBytes())
        assertEquals(415, sound.statusCode())
        assertEquals("unsupported_format", errorOf(sound)["code"]!!.jsonPrimitive.content, "no video track: not a video it could play")
        assertEquals(emptyList<String>(), files())
    }

    /** Spec `photo-library`: Names of uploaded files, with a video extension. */
    @Test
    fun `A long name ending in mov keeps mov`() {
        assertEquals("x".repeat(196) + ".mov", PhotoLibrary.sanitizeName("x".repeat(300) + ".mov"))
        val res = frame.upload(null, "x".repeat(300) + ".mov" to Fixtures.video("clip-hevc.mov").readBytes())
        assertEquals(201, res.statusCode(), res.body())
        val path = result(res).photos.single().path
        assertEquals("x".repeat(196) + ".mov", path)
        assertTrue(utf8Bytes(path) <= 200)
    }

    /** A streamed body of [head] followed by null bytes, [length] bytes of part content in all, as one file named [name]. */
    private fun streamed(
        name: String,
        head: ByteArray,
        length: Long,
    ): io.github.tycho991.openframe.core.testing.Res {
        val boundary = "----large"
        val start = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\n\r\n".toByteArray()
        val tail = "\r\n--$boundary--\r\n".toByteArray()
        val total = start.size + length + tail.size
        return frame.http.stream("POST", "/api/v1/photos", "multipart/form-data; boundary=$boundary", total, frame.auth) {
            val zeros =
                object : InputStream() {
                    var left = length - head.size

                    override fun read(): Int = if (left-- > 0) 0 else -1

                    override fun read(
                        b: ByteArray,
                        off: Int,
                        len: Int,
                    ): Int {
                        if (left <= 0) return -1
                        val n = minOf(len.toLong(), left).toInt()
                        b.fill(0, off, off + n)
                        left -= n
                        return n
                    }
                }
            SequenceInputStream(
                java.util.Collections.enumeration(
                    listOf(ByteArrayInputStream(start), ByteArrayInputStream(head), zeros, ByteArrayInputStream(tail)),
                ),
            )
        }
    }

    private fun noPartLeft() =
        assertTrue(
            frame.photos
                .resolve(".upload")
                .listFiles()
                .orEmpty()
                .isEmpty(),
            "no part of it kept",
        )

    /** Spec `photo-library`: Video size limit › Upload over the limit, with a streamed body of 1 GiB + 1 byte. */
    @Test
    fun `Video size limit - Upload over the limit`() {
        val res = streamed("large.mp4", clip, MediaEngine.MAX_VIDEO_BYTES + 1)
        assertEquals(415, res.statusCode(), res.body())
        assertEquals("video_too_large", errorOf(res)["code"]!!.jsonPrimitive.content)
        assertEquals(emptyList<String>(), files(), "the photo folder holds no part of it")
        noPartLeft()
        assertEquals(0, frame.engine.probes.get(), "never probed")
    }

    /** Design decision 8 of `video-support`: a part over the limit whose header is an image is `image_too_large`. */
    @Test
    fun `A part over the limit with an image header is image_too_large`() {
        frame.core.library.maxPartBytes = 1024 * 1024
        val image = streamed("large.jpg", jpeg, 2L * 1024 * 1024)
        assertEquals(415, image.statusCode(), image.body())
        assertEquals("image_too_large", errorOf(image)["code"]!!.jsonPrimitive.content)
        val video = streamed("large.mov", Fixtures.video("clip-hevc.mov").readBytes(), 2L * 1024 * 1024)
        assertEquals("video_too_large", errorOf(video)["code"]!!.jsonPrimitive.content)
        val unknown = streamed("large.bin", ByteArray(16), 2L * 1024 * 1024)
        assertEquals("video_too_large", errorOf(unknown)["code"]!!.jsonPrimitive.content, "neither image nor video header")
        assertEquals(emptyList<String>(), files())
        noPartLeft()
    }

    @Test
    fun `Extension is added`() {
        val res = frame.upload(null, "image" to jpeg)
        assertEquals("image.jpg", result(res).photos.single().path)
    }

    /** Spec `photo-library`: Upload › Storage full, with the storage reserve of a reference frame. */
    @Test
    fun `Storage full`() {
        platform.total = 16L * 1024 * 1024 * 1024
        assertEquals(600L * 1024 * 1024, frame.core.reserveBytes)
        platform.free = frame.core.reserveBytes + jpeg.size / 2
        val res = frame.upload(null, "a.jpg" to jpeg)
        assertEquals(507, res.statusCode())
        assertTrue(res.body().contains("600 MiB"), res.body())
        assertEquals(emptyList<String>(), files())
        assertTrue(
            frame.photos
                .resolve(".upload")
                .listFiles()
                .orEmpty()
                .isEmpty(),
            "no partial file",
        )
    }

    @Test
    fun `Storage runs low during the upload`() {
        val (type, body) = frame.multipart(null, "a.jpg" to jpeg + ByteArray(8 * 1024 * 1024))
        var sent = 0L
        platform.free = Long.MAX_VALUE / 2
        val res =
            frame.http.stream("POST", "/api/v1/photos", type, body.size.toLong(), frame.auth) {
                object : InputStream() {
                    private val inner = body.inputStream()

                    override fun read(): Int = inner.read()

                    override fun read(
                        b: ByteArray,
                        off: Int,
                        len: Int,
                    ): Int {
                        val n = inner.read(b, off, len)
                        if (n > 0) sent += n
                        if (sent > 2 * 1024 * 1024) platform.free = 1
                        return n
                    }
                }
            }
        assertEquals(507, res.statusCode())
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `Upload of 300 MB with a limited heap`() {
        assertTrue(Runtime.getRuntime().maxMemory() < 300L * 1024 * 1024, "Test heap must be smaller than the upload")
        val filler = 300L * 1024 * 1024
        val boundary = "----big"
        val head = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"big.jpg\"\r\n\r\n".toByteArray()
        val tail = "\r\n--$boundary--\r\n".toByteArray()
        val length = head.size + jpeg.size + filler + tail.size
        val res =
            frame.http.stream("POST", "/api/v1/photos", "multipart/form-data; boundary=$boundary", length, frame.auth) {
                // A valid JPEG with 300 MB of appended null bytes, generated while sending.
                val zeros =
                    object : InputStream() {
                        var left = filler

                        override fun read(): Int = if (left-- > 0) 0 else -1

                        override fun read(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ): Int {
                            if (left <= 0) return -1
                            val n = minOf(len.toLong(), left).toInt()
                            b.fill(0, off, off + n)
                            left -= n
                            return n
                        }
                    }
                SequenceInputStream(
                    java.util.Collections.enumeration(
                        listOf(ByteArrayInputStream(head), ByteArrayInputStream(jpeg), zeros, ByteArrayInputStream(tail)),
                    ),
                )
            }
        assertEquals(201, res.statusCode(), res.body())
        assertEquals(jpeg.size + filler, File(frame.photos, "big.jpg").length())
    }

    @Test
    fun `Wrong content type`() {
        assertEquals(415, frame.send("POST", "/api/v1/photos", """{"file":"x"}""").statusCode())
        val (type, _) = frame.multipart("family")
        assertEquals(
            400,
            frame.http
                .requestBytes(
                    "POST",
                    "/api/v1/photos",
                    "--${type.substringAfter("=")}--\r\n".toByteArray(),
                    frame.auth,
                    type,
                ).statusCode(),
        )
    }

    /** Spec `photo-library`: Image size limits › Upload over the limit. */
    @Test
    fun `Upload over the limit`() {
        val res = frame.upload(null, "a.jpg" to jpeg, "huge.png" to Fixtures.pngOfSize(12_000, 10_000))
        assertEquals(415, res.statusCode())
        assertEquals(
            "image_too_large",
            Json
                .parseToJsonElement(res.body())
                .jsonObject["error"]!!
                .jsonObject["code"]!!
                .jsonPrimitive.content,
        )
        assertEquals(emptyList<String>(), files(), "nothing stored")
        assertEquals(415, frame.upload(null, "strip.png" to Fixtures.pngOfSize(500_000, 127)).statusCode())
    }

    /** Spec `photo-library`: Photo folder kept › Upload while the storage is unavailable. */
    @Test
    fun `Upload while the storage is unavailable`() {
        TestFrame(File(dir, "unmounted"), platform = FakePlatform(mounted = false)).use { unmounted ->
            val res = unmounted.upload(null, "a.jpg" to jpeg)
            assertEquals(503, res.statusCode())
            assertEquals(
                "storage_unavailable",
                Json
                    .parseToJsonElement(res.body())
                    .jsonObject["error"]!!
                    .jsonObject["code"]!!
                    .jsonPrimitive.content,
            )
            assertFalse(File(unmounted.photos, ".upload").exists(), "nothing stored, not even the staging folder")
        }
    }

    /** Spec `photo-library`: Partial uploads after a crash. */
    @Test
    fun `Partial uploads of an interrupted run are gone after the start`() {
        val other = File(dir, "crashed")
        val part =
            File(other, "photos/.upload/1234.part").apply {
                parentFile.mkdirs()
                writeBytes(ByteArray(100))
            }
        TestFrame(other).use {
            assertFalse(part.exists())
        }
    }
}
