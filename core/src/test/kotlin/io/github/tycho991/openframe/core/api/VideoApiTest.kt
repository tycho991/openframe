package io.github.tycho991.openframe.core.api

import io.github.tycho991.openframe.core.http.ApiJson
import io.github.tycho991.openframe.core.library.PhotoEntry
import io.github.tycho991.openframe.core.platform.MediaType
import io.github.tycho991.openframe.core.testing.Fixtures
import io.github.tycho991.openframe.core.testing.Res
import io.github.tycho991.openframe.core.testing.TestFrame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import javax.imageio.ImageIO

/**
 * Spec `photo-library`: Video of an item through the API, Photo list through the API › Video in the list;
 * `admin-access`: Signed video URLs. With the contract check on.
 */
class VideoApiTest {
    @TempDir
    lateinit var dir: File

    private val frame by lazy { TestFrame(dir) }

    @AfterEach
    fun tearDown() = frame.close()

    private fun id(path: String) = PhotoEntry.idFor("local", path)

    private fun page(auth: Map<String, String> = frame.auth) =
        ApiJson.decodeFromString(PhotoPageDto.serializer(), frame.http.get("/api/v1/photos", auth).body()).items.associateBy { it.path }

    private fun errorCode(res: Res) =
        Json
            .parseToJsonElement(res.body())
            .jsonObject["error"]!!
            .jsonObject["code"]!!
            .jsonPrimitive.content

    private fun library(vararg videos: String) {
        Fixtures.copy("landscape.jpg", File(frame.photos, "a.jpg"))
        for (name in videos) Fixtures.video("clip-720p.mp4").copyTo(File(frame.photos, name))
        frame.scan()
    }

    /** Spec `photo-library`: Photo list through the API › Video in the list. */
    @Test
    fun `A video in the list has its media type, length, a thumbnail and a video URL`() {
        library("v.mp4")
        val items = page()
        val video = items.getValue("v.mp4")
        assertEquals("video", video.mediaType)
        val entry =
            frame.core.library.index.library.value.photos
                .getValue(id("v.mp4"))
        assertEquals(MediaType.VIDEO, entry.mediaType)
        assertEquals(entry.durationMs, video.durationMs)
        assertTrue(video.durationMs!! in 1_900L..2_100L, "the clip is 2 seconds long: ${video.durationMs}")
        val thumb = frame.http.get(video.urls.thumb)
        assertEquals(200, thumb.statusCode())
        assertEquals("image/jpeg", thumb.header("content-type"))
        assertNotNull(ImageIO.read(thumb.bytes().inputStream()), "a JPEG")
        assertEquals(
            "/api/v1/photos/${video.id}/video?v=${video.version}&t=${video.urls.thumb.substringAfter("t=").substringBefore('&')}",
            video.urls.video,
        )

        val photo = items.getValue("a.jpg")
        assertEquals("photo", photo.mediaType)
        assertNull(photo.durationMs)
        assertNull(photo.urls.video)
    }

    /** Spec `photo-library`: Video of an item through the API › Browser plays a video. */
    @Test
    fun `A range of the video is served with 206 and its media type`() {
        library("v.mp4")
        val url = page().getValue("v.mp4").urls.video!!
        val original = File(frame.photos, "v.mp4").readBytes()
        val part = frame.http.get(url, mapOf("Range" to "bytes=100-1099"))
        assertEquals(206, part.statusCode(), part.body())
        assertEquals("video/mp4", part.header("content-type"))
        assertEquals("bytes 100-1099/${original.size}", part.header("content-range"))
        assertArrayEquals(original.copyOfRange(100, 1100), part.bytes())

        val whole = frame.http.get(url)
        assertEquals(200, whole.statusCode())
        assertEquals("bytes", whole.header("accept-ranges"))
        assertEquals("private, max-age=31536000, immutable", whole.header("cache-control"))
        assertArrayEquals(original, whole.bytes())
        val etag = whole.header("etag")!!
        assertEquals(304, frame.http.get(url, mapOf("If-None-Match" to etag)).statusCode())

        val outside = frame.http.get(url, mapOf("Range" to "bytes=${original.size + 10}-"))
        assertEquals(416, outside.statusCode())
    }

    /** Spec `photo-library`: Video of an item through the API › Video URL of a photo. */
    @Test
    fun `The video of a photo is 404 not_a_video, of an unknown item not_found`() {
        library()
        val res = frame.get("/api/v1/photos/${id("a.jpg")}/video")
        assertEquals(404, res.statusCode())
        assertEquals("not_a_video", errorCode(res))
        val unknown = frame.get("/api/v1/photos/${id("gone.mp4")}/video")
        assertEquals(404, unknown.statusCode())
        assertEquals("not_found", errorCode(unknown))
    }

    @Test
    fun `A remote video whose original is not on the frame is 404 not_found`() {
        library()
        val entry =
            PhotoEntry(
                PhotoEntry.idFor("share1", "v.mp4"),
                "share1",
                "v.mp4",
                1280,
                720,
                0,
                10_000,
                1,
                1,
                mediaType = MediaType.VIDEO,
                durationMs = 2_000,
            )
        frame.core.library.index
            .edit { it.put(entry) }
        val res = frame.get("/api/v1/photos/${entry.id}/video")
        assertEquals(404, res.statusCode())
        assertEquals("not_found", errorCode(res))
    }

    /** Spec `admin-access`: Signed video URLs › Signed video URL. */
    @Test
    fun `A signed video URL works without a token while its device stays paired`() {
        library("v.mp4")
        val phone = mapOf("Authorization" to "Bearer ${frame.pair("Phone")}")
        val url = page(phone).getValue("v.mp4").urls.video!!
        val res = frame.http.get(url)
        assertEquals(200, res.statusCode(), res.body())
        assertEquals("video/mp4", res.header("content-type"))
        assertEquals(401, frame.http.get(url.substringBefore("&t=")).statusCode(), "without the signature")

        val phoneId =
            frame.core.clients.clients.value
                .first { it.name == "Phone" }
                .id
        assertEquals(204, frame.send("DELETE", "/api/v1/clients/$phoneId").statusCode())
        assertEquals(401, frame.http.get(url).statusCode(), "after the device was removed")
    }

    /** Spec `admin-access`: Signed video URLs › Signature of another item. */
    @Test
    fun `The signature of one video does not open another`() {
        library("v.mp4", "w.mp4")
        val items = page()
        val signature =
            items
                .getValue("v.mp4")
                .urls.video!!
                .substringAfter("t=")
        val other = items.getValue("w.mp4")
        assertEquals(401, frame.http.get("/api/v1/photos/${other.id}/video?v=${other.version}&t=$signature").statusCode())
        assertEquals(200, frame.http.get(other.urls.video!!).statusCode())
    }
}
