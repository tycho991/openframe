package io.github.tycho991.openframe.core.api

import io.github.tycho991.openframe.core.http.ApiJson
import io.github.tycho991.openframe.core.library.Crop
import io.github.tycho991.openframe.core.library.PhotoEntry
import io.github.tycho991.openframe.core.library.RenderCache
import io.github.tycho991.openframe.core.platform.Clock
import io.github.tycho991.openframe.core.platform.MediaType
import io.github.tycho991.openframe.core.testing.Fixtures
import io.github.tycho991.openframe.core.testing.TestClock
import io.github.tycho991.openframe.core.testing.TestFrame
import io.github.tycho991.openframe.core.testing.waitFor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.ZoneId
import java.time.zone.ZoneRulesException
import javax.imageio.ImageIO

/** Spec `photo-library` through the API, every response checked against the contract. */
class LibraryApiTest {
    @TempDir
    lateinit var dir: File

    private val frame by lazy { TestFrame(dir) }

    @AfterEach
    fun tearDown() = frame.close()

    private fun page(query: String = "") = ApiJson.decodeFromString(PhotoPageDto.serializer(), frame.get("/api/v1/photos$query").body())

    private fun id(path: String) = PhotoEntry.idFor("local", path)

    private fun put(
        path: String,
        fixture: String = "landscape.jpg",
    ) = Fixtures.copy(fixture, File(frame.photos, path))

    @Test
    fun `Hide and unhide photo`() {
        put("a.jpg")
        frame.scan()
        // The slideshow's list follows the library in the background: first it has the photo, then it loses it.
        waitFor(message = "a.jpg in the slideshow") {
            frame.core.visiblePhotos.value
                .any { it.path == "a.jpg" }
        }
        val res = frame.send("PATCH", "/api/v1/photos/${id("a.jpg")}", """{"hidden":true}""")
        assertEquals(200, res.statusCode())
        val dto = ApiJson.decodeFromString(PhotoDto.serializer(), res.body())
        assertTrue(dto.hidden)
        assertFalse(dto.visible)
        waitFor(message = "a.jpg out of the slideshow") {
            frame.core.visiblePhotos.value
                .none { it.path == "a.jpg" }
        }
        assertEquals(1, page().total, "stays in the library")
        frame.send("PATCH", "/api/v1/photos/${id("a.jpg")}", """{"hidden":false}""")
        assertTrue(page().items.single().visible)
        assertEquals(404, frame.send("PATCH", "/api/v1/photos/local-${"0".repeat(40)}", """{"hidden":true}""").statusCode())
    }

    @Test
    fun `Hidden album receives a new photo`() {
        put("holiday/1.jpg")
        put("family/2.jpg")
        frame.scan()
        val res = patchAlbum("holiday", true)
        assertEquals(200, res.statusCode())
        assertTrue(albumsOf(res).getValue("holiday").hidden)
        put("holiday/new.jpg")
        frame.scan()
        val holiday = page("?album=holiday").items
        assertEquals(2, holiday.size)
        assertTrue(holiday.none { it.visible }, "the new photo is hidden as well")
        assertTrue(holiday.none { it.hidden }, "hidden through the album, not individually")
    }

    private fun patchAlbum(
        name: String,
        hidden: Boolean,
    ) = frame.send("PATCH", "/api/v1/albums", """{"name":"$name","hidden":$hidden}""")

    private fun albumsOf(res: io.github.tycho991.openframe.core.testing.Res) =
        ApiJson.decodeFromString(AlbumListDto.serializer(), res.body()).albums.associateBy { it.name }

    private fun albums() = albumsOf(frame.get("/api/v1/albums"))

    @Test
    fun `Albums with count and cover image`() {
        put("holiday/1.jpg")
        put("holiday/2.jpg", "rotated6.jpg")
        put("loose.jpg")
        frame.scan()
        val albums = ApiJson.decodeFromString(AlbumListDto.serializer(), frame.get("/api/v1/albums").body()).albums
        assertEquals(listOf("holiday"), albums.map { it.name })
        assertEquals(2, albums.single().count)
        // Newest photo: landscape.jpg of 14 Jul 2024 versus rotated6.jpg of 2 Jan 2023.
        assertTrue(
            albums
                .single()
                .cover!!
                .thumb
                .contains(id("holiday/1.jpg")),
        )
    }

    @Test
    fun `Album list with sub-albums, counted and covered by branch`() {
        put("holiday/2023/a.jpg", "rotated6.jpg")
        put("holiday/2024/may/b.jpg")
        put("family/c.jpg")
        frame.scan()
        val res = frame.get("/api/v1/albums")
        assertEquals(
            listOf("family", "holiday", "holiday/2023", "holiday/2024", "holiday/2024/may"),
            ApiJson.decodeFromString(AlbumListDto.serializer(), res.body()).albums.map { it.name },
        )
        val holiday = albumsOf(res).getValue("holiday")
        assertEquals(2, holiday.count)
        assertTrue(holiday.cover!!.thumb.contains(id("holiday/2024/may/b.jpg")), "newest photo of the branch")
        assertTrue(albumsOf(res).values.none { it.hidden || it.overridesParent })
    }

    @Test
    fun `Switching a parent with an exception below resets it`() {
        put("holiday/h.jpg")
        put("holiday/2024/a.jpg")
        frame.scan()
        patchAlbum("holiday", true)
        val exception = albumsOf(patchAlbum("holiday/2024", false))
        assertFalse(exception.getValue("holiday/2024").hidden)
        assertTrue(exception.getValue("holiday/2024").overridesParent)
        assertTrue(page().items.single { it.path == "holiday/2024/a.jpg" }.visible, "shown inside a hidden album")
        assertFalse(page().items.single { it.path == "holiday/h.jpg" }.visible)
        patchAlbum("holiday", false)
        val after = albumsOf(patchAlbum("holiday", true))
        assertTrue(after.getValue("holiday/2024").hidden)
        assertFalse(after.getValue("holiday/2024").overridesParent, "the answer carries the reset sub-album")
        assertEquals(after, albums())
    }

    @Test
    fun `Switching a sub-album back to its parent's state`() {
        put("holiday/2024/a.jpg")
        frame.scan()
        patchAlbum("holiday", true)
        patchAlbum("holiday/2024", false)
        val back = albumsOf(patchAlbum("holiday/2024", true)).getValue("holiday/2024")
        assertTrue(back.hidden)
        assertFalse(back.overridesParent)
    }

    @Test
    fun `Unknown album`() {
        put("holiday/2024/a.jpg")
        frame.scan()
        assertEquals(404, patchAlbum("doesnotexist", true).statusCode())
        assertEquals(404, patchAlbum("holiday/2025", true).statusCode())
        assertEquals(404, patchAlbum("holi", true).statusCode(), "a prefix of a name is not an album")
        assertEquals(200, patchAlbum("holiday", true).statusCode(), "an album without photos of its own")
        assertEquals(400, frame.send("PATCH", "/api/v1/albums", """{"hidden":true}""").statusCode())
    }

    @Test
    fun `Filter by an album with and without its sub-albums`() {
        put("holiday/a.jpg")
        put("holiday/2024/b.jpg")
        put("holiday/2024/may/c.jpg")
        put("holidays/d.jpg")
        frame.scan()
        assertEquals(
            setOf("holiday/a.jpg", "holiday/2024/b.jpg", "holiday/2024/may/c.jpg"),
            page("?album=holiday").items.map { it.path }.toSet(),
        )
        assertEquals(listOf("holiday/a.jpg"), page("?album=holiday&subalbums=false").items.map { it.path })
        assertEquals(setOf("holiday/2024/b.jpg", "holiday/2024/may/c.jpg"), page("?album=holiday/2024").items.map { it.path }.toSet())
        assertEquals("holiday/2024/may", page("?album=holiday/2024/may").items.single().album)
        assertEquals(400, frame.get("/api/v1/photos?album=holiday&subalbums=maybe").statusCode())
    }

    /** Spec `photo-library`: Photos without an album in the API › List the photos without an album. */
    @Test
    fun `List the photos without an album`() {
        listOf("a.jpg", "b.jpg", "c.jpg", "holiday/d.jpg", "holiday/2024/e.jpg").forEach { put(it) }
        frame.scan()
        putRemote("r.jpg")
        assertEquals(200, frame.send("PATCH", "/api/v1/photos/${id("b.jpg")}", """{"hidden":true}""").statusCode())

        val all = page("?noalbum=true")
        assertEquals(setOf("a.jpg", "b.jpg", "c.jpg", "r.jpg"), all.items.map { it.path }.toSet())
        assertEquals(4, all.total)
        assertEquals(setOf("local", "nextcloud"), all.items.map { it.source }.toSet(), "from every source")
        assertTrue(all.items.all { it.album == null })
        assertEquals(listOf("b.jpg"), page("?noalbum=true&visible=false").items.map { it.path })
        assertEquals(3, page("?noalbum=true&visible=true").total)
        assertEquals(all.items.map { it.id }, page("?noalbum=true&subalbums=false").items.map { it.id }, "subalbums has no effect")

        val first = page("?noalbum=true&sort=name_asc&limit=3")
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), first.items.map { it.path })
        assertEquals(4, first.total)
        val second = page("?noalbum=true&sort=name_asc&limit=3&cursor=${first.nextCursor}")
        assertEquals(listOf("r.jpg"), second.items.map { it.path })
        assertNull(second.nextCursor)

        val counts = ApiJson.decodeFromString(AlbumListDto.serializer(), frame.get("/api/v1/albums").body()).noAlbum
        assertEquals(AlbumCountsDto(4, 3), counts)
    }

    /** Spec `photo-library`: Photos without an album in the API › Without an album and an album at once. */
    @Test
    fun `Without an album and an album at once`() {
        put("a.jpg")
        put("holiday/b.jpg")
        frame.scan()
        val res = frame.get("/api/v1/photos?noalbum=true&album=holiday")
        assertEquals(400, res.statusCode())
        assertEquals(
            "bad_request",
            Json
                .parseToJsonElement(res.body())
                .jsonObject["error"]!!
                .jsonObject["code"]!!
                .jsonPrimitive.content,
        )
        assertFalse(res.body().contains("items"), "no photos")
        assertEquals(400, frame.get("/api/v1/photos?noalbum=maybe").statusCode())
    }

    @Test
    fun `noalbum=false changes nothing, with and without an album`() {
        listOf("a.jpg", "b.jpg", "holiday/c.jpg", "holiday/d.jpg", "holiday/2024/e.jpg").forEach { put(it) }
        frame.scan()
        for (query in listOf("?limit=2", "?album=holiday&limit=2", "?album=holiday&subalbums=false")) {
            val without = page(query)
            val with = page("$query&noalbum=false")
            assertEquals(without.items.map { it.id }, with.items.map { it.id }, query)
            assertEquals(without.total, with.total, query)
            assertEquals(without.nextCursor, with.nextCursor, query)
        }
        assertEquals(5, page("?noalbum=false").total)
    }

    @Test
    fun `A photo in a shown sub-album of a hidden album is visible`() {
        put("holiday/a.jpg")
        put("holiday/2024/b.jpg")
        frame.scan()
        patchAlbum("holiday", true)
        patchAlbum("holiday/2024", false)
        assertEquals(listOf("holiday/2024/b.jpg"), page("?visible=true").items.map { it.path })
        assertEquals(listOf("holiday/a.jpg"), page("?visible=false").items.map { it.path })
        val deadline = System.currentTimeMillis() + 5000
        while (frame.core.visiblePhotos.value
                .map { it.path } != listOf("holiday/2024/b.jpg") && System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(20)
        }
        assertEquals(
            listOf("holiday/2024/b.jpg"),
            frame.core.visiblePhotos.value
                .map { it.path },
            "the slideshow follows",
        )
    }

    @Test
    fun `Batch delete goes on after a photo that cannot be deleted`() {
        put("locked/a.jpg")
        put("b.jpg")
        frame.scan()
        val folder = File(frame.photos, "locked")
        // A folder without write permission: its file cannot be deleted. Not enforced for root.
        folder.setWritable(false)
        try {
            assumeTrue(!folder.canWrite(), "folder stays writable (running as root)")
            val res =
                frame.send(
                    "POST",
                    "/api/v1/photos:batch",
                    """{"action":"delete","ids":["${id("locked/a.jpg")}","${id("b.jpg")}"]}""",
                )
            assertEquals(200, res.statusCode())
            val result = ApiJson.decodeFromString(BatchResultDto.serializer(), res.body())
            assertEquals(1, result.processed)
            assertEquals(listOf(id("locked/a.jpg")), result.failed)
            assertEquals(emptyList<String>(), result.missing)
            assertFalse(File(frame.photos, "b.jpg").exists())
        } finally {
            folder.setWritable(true)
        }
    }

    private fun patch(
        id: String,
        body: String,
    ) = frame.send("PATCH", "/api/v1/photos/$id", body)

    private fun photoOf(res: io.github.tycho991.openframe.core.testing.Res) = ApiJson.decodeFromString(PhotoDto.serializer(), res.body())

    private fun errorFields(res: io.github.tycho991.openframe.core.testing.Res) =
        Json
            .parseToJsonElement(res.body())
            .jsonObject["error"]!!
            .jsonObject["fields"]
            ?.jsonObject
            ?.keys
            .orEmpty()

    @Test
    fun `Set a section`() {
        put("a.jpg")
        frame.scan()
        val res = patch(id("a.jpg"), """{"crop":{"x":0.5,"y":0.2,"zoom":1.5}}""")
        assertEquals(200, res.statusCode(), res.body())
        val dto = photoOf(res)
        assertEquals(Crop(0.5, 0.2, 1.5), dto.crop)
        assertEquals(
            Crop(0.5, 0.2, 1.5),
            frame.core.library.index.library.value.photos[id("a.jpg")]!!
                .crop,
        )
        // 400×300 on 1024×600 is already enlarged at zoom 1 and is still zoomed to 1.5; the focus point is moved to the top.
        assertEquals(1.5, dto.presentation.zoom, 1e-9)
        assertEquals(0.0, dto.presentation.y, 1e-9)
        assertFalse(dto.hidden, "a patch of only the section leaves the hidden state")
    }

    @Test
    fun `Zoom beyond the photo's resolution renders the part with its original pixels`() {
        put("a.jpg")
        frame.scan()
        patch(id("a.jpg"), """{"crop":{"x":0.5,"y":0.5,"zoom":2}}""")
        val photo = page().items.single()
        // 400×300 on 1024×600 at zoom 2 (scale 5.12): half the width and 600/1536 of the height.
        assertEquals(2.0, photo.presentation.zoom, 1e-9)
        assertEquals(0.5, photo.presentation.width, 1e-9)
        val res = frame.http.requestBytes("GET", photo.urls.display)
        assertEquals(200, res.statusCode())
        val img = ImageIO.read(res.bytes().inputStream())
        // The display enlarges it; the image itself has only the part's original pixels.
        assertEquals(200 to 117, img.width to img.height)
    }

    @Test
    fun `Invalid focus point rejects the whole patch`() {
        put("a.jpg")
        frame.scan()
        patch(id("a.jpg"), """{"crop":{"x":0.5,"y":0.2,"zoom":1}}""")
        val res = patch(id("a.jpg"), """{"hidden":true,"crop":{"x":1.2,"y":0.5,"zoom":1}}""")
        assertEquals(400, res.statusCode())
        assertEquals(setOf("crop.x"), errorFields(res))
        val photo = page().items.single()
        assertEquals(Crop(0.5, 0.2, 1.0), photo.crop, "the previous section stays")
        assertFalse(photo.hidden, "and the hidden state as well")
        for ((body, field) in listOf(
            """{"crop":{"x":0.5,"y":-0.1,"zoom":1}}""" to "crop.y",
            """{"crop":{"x":0.5,"y":0.5,"zoom":0}}""" to "crop.zoom",
            """{"crop":{"x":0.5,"y":0.5,"zoom":4.5}}""" to "crop.zoom",
            """{"crop":{"x":0.5,"zoom":1}}""" to "crop.y",
            """{"crop":{"x":"0.5","y":0.5,"zoom":1}}""" to "crop.x",
            """{"crop":{"x":0.5,"y":0.5,"zoom":1,"w":1}}""" to "crop.w",
            """{"crop":true}""" to "crop",
            """{"hidden":"yes"}""" to "hidden",
            """{"hidden":"true"}""" to "hidden",
            """{"quarantined":"false"}""" to "quarantined",
        )) {
            val r = patch(id("a.jpg"), body)
            assertEquals(400, r.statusCode(), body)
            assertEquals(setOf(field), errorFields(r), body)
        }
        assertEquals(400, patch(id("a.jpg"), "{}").statusCode(), "an empty patch")
        val array = patch(id("a.jpg"), "[true]")
        assertEquals(400, array.statusCode(), "a body that is no object")
        val error = Json.parseToJsonElement(array.body()).jsonObject["error"]!!.jsonObject
        assertEquals("bad_request", error["code"]!!.jsonPrimitive.content)
        assertEquals("Expected a JSON object", error["message"]!!.jsonPrimitive.content)
        assertEquals(200, patch(id("a.jpg"), """{"crop":{"x":0,"y":1,"zoom":4}}""").statusCode(), "the limits are valid")
    }

    @Test
    fun `Remove a section and patch only hidden as before`() {
        put("a.jpg")
        frame.scan()
        frame.send("PATCH", "/api/v1/settings", """{"fillMode":"fit"}""")
        patch(id("a.jpg"), """{"crop":{"x":0,"y":0,"zoom":1}}""")
        val hidden = photoOf(patch(id("a.jpg"), """{"hidden":true}"""))
        assertTrue(hidden.hidden)
        assertEquals(Crop(0.0, 0.0, 1.0), hidden.crop, "hiding keeps the section")
        val removed = photoOf(patch(id("a.jpg"), """{"crop":null}"""))
        assertNull(removed.crop)
        assertTrue(removed.hidden)
        // The fill mode applies again: `fit` shows the whole photo.
        assertEquals(PresentationDto(0.0, 0.0, 1.0, 1.0, removed.presentation.zoom), removed.presentation)
    }

    @Test
    fun `Photo without a section`() {
        put("a.jpg")
        frame.scan()
        frame.send("PATCH", "/api/v1/settings", """{"fillMode":"fill"}""")
        val photo = page().items.single()
        assertNull(photo.crop)
        // 400×300 on 1024×600 in `fill`: the whole width and the middle 0.78125 of the height.
        assertEquals(1.0, photo.presentation.zoom, 1e-9)
        assertEquals(1.0, photo.presentation.width, 1e-9)
        assertEquals(0.78125, photo.presentation.height, 1e-9)
        assertEquals(0.109375, photo.presentation.y, 1e-9)
    }

    @Test
    fun `New section, new image`() {
        put("a.jpg")
        frame.scan()
        val before = page().items.single()
        val first = frame.http.requestBytes("GET", before.urls.display)
        assertEquals(200, first.statusCode())
        assertTrue(first.header("cache-control")!!.contains("immutable"))
        patch(id("a.jpg"), """{"crop":{"x":0.5,"y":0.5,"zoom":0.5}}""")
        val after = page().items.single()
        assertNotEquals(before.urls.display, after.urls.display)
        val second = frame.http.requestBytes("GET", after.urls.display)
        assertTrue(second.header("cache-control")!!.contains("immutable"))
        assertNotEquals(first.header("etag"), second.header("etag"))
        val img = ImageIO.read(second.bytes().inputStream())
        // Zoomed out to the whole photo: 400×300 without borders in the image.
        assertEquals(400 to 300, img.width to img.height)
        // The old URL now gets the new part and must not be cached for long.
        val old = frame.http.requestBytes("GET", before.urls.display)
        assertEquals(second.header("etag"), old.header("etag"))
        assertFalse(old.header("cache-control")!!.contains("immutable"))
    }

    /** Spec `photo-library` › Rotation of a photo › Turn a photo on its side and › Turn back. */
    @Test
    fun `Rotation 90 is stored, the file is untouched`() {
        val file = put("a.jpg")
        frame.scan()
        val bytes = file.readBytes()
        val modified = file.lastModified()
        val res = patch(id("a.jpg"), """{"rotation":90}""")
        assertEquals(200, res.statusCode(), res.body())
        val dto = photoOf(res)
        assertEquals(90, dto.rotation)
        assertEquals(
            90,
            frame.core.library.index.library.value.photos
                .getValue(id("a.jpg"))
                .turn,
        )
        assertTrue(bytes.contentEquals(file.readBytes()), "the file is unchanged")
        assertEquals(modified, file.lastModified())
        frame.scan()
        assertEquals(90, page().items.single().rotation, "a rescan keeps it")
        assertEquals(0, photoOf(patch(id("a.jpg"), """{"rotation":0}""")).rotation)
    }

    /** Spec `photo-library` › Rotation of a photo › Invalid rotation. */
    @Test
    fun `Rotation 45, a string and 90 point 5 are rejected with the field rotation`() {
        put("a.jpg")
        frame.scan()
        patch(id("a.jpg"), """{"rotation":270}""")
        for (body in listOf(
            """{"rotation":45}""",
            """{"rotation":"90"}""",
            """{"rotation":90.5}""",
            """{"rotation":360}""",
            """{"rotation":-90}""",
            """{"rotation":null}""",
            """{"hidden":true,"rotation":45}""",
        )) {
            val r = patch(id("a.jpg"), body)
            assertEquals(400, r.statusCode(), body)
            assertEquals(setOf("rotation"), errorFields(r), body)
        }
        val photo = page().items.single()
        assertEquals(270, photo.rotation, "the previous rotation stays")
        assertFalse(photo.hidden, "and the whole patch is rejected")
    }

    /** Spec `photo-library` › Rotation of a photo › Video of a share. */
    @Test
    fun `Rotation of a remote video writes nothing to the source`() {
        val id = putRemote("clips/r.mp4", video = true)
        val res = patch(id, """{"rotation":180}""")
        assertEquals(200, res.statusCode(), res.body())
        assertEquals(180, photoOf(res).rotation)
        assertEquals(
            "e1",
            frame.core.library.index.library.value.photos
                .getValue(id)
                .etag,
            "the source's file is the same",
        )
    }

    /** Spec `photo-library` › Section when the rotation changes, both scenarios; design decision 5 of `rotate-photos`. */
    @Test
    fun `Rotation alone turns the section, with a section it takes it as given`() {
        put("a.jpg")
        put("b.jpg")
        frame.scan()
        patch(id("a.jpg"), """{"crop":{"x":0.5,"y":0.2,"zoom":1.5}}""")
        val turned = photoOf(patch(id("a.jpg"), """{"rotation":90}"""))
        assertEquals(90, turned.rotation)
        assertEquals(0.8, turned.crop!!.x, 1e-9)
        assertEquals(0.5, turned.crop.y, 1e-9)
        assertEquals(1.5, turned.crop.zoom, 0.0)

        val given = photoOf(patch(id("a.jpg"), """{"rotation":180,"crop":{"x":0.3,"y":0.4,"zoom":1}}"""))
        assertEquals(180, given.rotation)
        assertEquals(Crop(0.3, 0.4, 1.0), given.crop)

        // Order in the body does not matter, and a photo without a section stays without one.
        assertEquals(Crop(0.3, 0.4, 1.0), photoOf(patch(id("a.jpg"), """{"crop":{"x":0.3,"y":0.4,"zoom":1},"rotation":0}""")).crop)
        assertNull(photoOf(patch(id("b.jpg"), """{"rotation":270}""")).crop)
        assertNull(photoOf(patch(id("a.jpg"), """{"rotation":90,"crop":null}""")).crop)
    }

    /** Spec `photo-library` › Rotation in the photo list, both scenarios; design decisions 3 and 8 of `rotate-photos`. */
    @Test
    fun `A turned photo lists its rotation, the shown dimensions and new image URLs`() {
        put("a.jpg")
        frame.scan()
        val before = page().items.single()
        assertEquals(0, before.rotation)
        assertEquals(400 to 300, before.width to before.height)
        assertFalse(before.urls.thumb.contains("&r="), "an unturned photo keeps its URLs")
        val oldThumb = frame.http.requestBytes("GET", before.urls.thumb)
        val oldFull = frame.http.requestBytes("GET", before.urls.full)

        patch(id("a.jpg"), """{"rotation":90}""")
        val quarter = page().items.single()
        assertEquals(300 to 400, quarter.width to quarter.height)
        // 300×400 on 1024×600 in `auto`: the window is of the turned picture.
        assertTrue(quarter.presentation.width >= quarter.presentation.height)

        patch(id("a.jpg"), """{"rotation":180}""")
        val after = page().items.single()
        assertEquals(400 to 300, after.width to after.height)
        for ((old, new) in listOf(
            before.urls.thumb to after.urls.thumb,
            before.urls.full to after.urls.full,
            before.urls.display to after.urls.display,
        )) {
            assertNotEquals(old, new)
            assertTrue(new.contains("&r=180"), new)
        }
        val thumb = frame.http.requestBytes("GET", after.urls.thumb)
        assertTrue(thumb.header("cache-control")!!.contains("immutable"))
        assertNotEquals(oldThumb.header("etag"), thumb.header("etag"))
        val full = frame.http.requestBytes("GET", after.urls.full)
        assertEquals(400 to 300, ImageIO.read(full.bytes().inputStream()).let { it.width to it.height })
        assertNotEquals(oldFull.header("etag"), full.header("etag"))
        assertEquals(180, frame.engine.turns.last())
    }

    /** Design decision 8 of `rotate-photos`: an old URL or one without `r` (Home Assistant) revalidates to the turned image. */
    @Test
    fun `The image of a turned photo is immutable only with its r, and an old URL revalidates to the turned image`() {
        put("a.jpg")
        frame.scan()
        patch(id("a.jpg"), """{"rotation":90}""")
        val photo = page().items.single()
        val current = frame.http.requestBytes("GET", photo.urls.thumb)
        assertTrue(current.header("cache-control")!!.contains("immutable"))
        for (url in listOf(photo.urls.thumb.replace("&r=90", ""), photo.urls.thumb.replace("&r=90", "&r=270"))) {
            val res = frame.http.requestBytes("GET", url)
            assertEquals(200, res.statusCode())
            assertFalse(res.header("cache-control")!!.contains("immutable"), url)
            assertEquals(current.header("etag"), res.header("etag"), "the same, turned image")
        }
    }

    /** Design decision 14 of `app-auto-update`: the render key `p` carries the format, so a new format gives a new URL. */
    @Test
    fun `The display URL carries the render format`() {
        put("a.jpg")
        frame.scan()
        val url =
            page()
                .items
                .single()
                .urls.display
        val p = url.substringAfter("&p=").substringBefore('&')
        assertTrue(p.startsWith("${RenderCache.FORMAT}-"), p)
        assertTrue(
            frame.http
                .requestBytes("GET", url)
                .header("cache-control")!!
                .contains("immutable"),
        )
        // The URL of a frame before this format, with the same window: no longer the current one.
        val before = url.replace("&p=$p", "&p=${p.removePrefix("${RenderCache.FORMAT}-")}")
        val old = frame.http.requestBytes("GET", before)
        assertEquals(200, old.statusCode())
        assertFalse(old.header("cache-control")!!.contains("immutable"))
    }

    @Test
    fun `Full size is the uncropped photo`() {
        put("a.jpg")
        frame.scan()
        patch(id("a.jpg"), """{"crop":{"x":0,"y":0,"zoom":1}}""")
        val res =
            frame.http.requestBytes(
                "GET",
                page()
                    .items
                    .single()
                    .urls.full,
            )
        assertEquals(200, res.statusCode())
        val img = ImageIO.read(res.bytes().inputStream())
        assertEquals(400 to 300, img.width to img.height)
        assertTrue(res.header("cache-control")!!.contains("immutable"))
    }

    /** Spec `photo-library`: Comment too long › 501 characters. */
    @Test
    fun `A comment of 501 characters rejects the whole patch`() {
        put("a.jpg")
        frame.scan()
        patch(id("a.jpg"), """{"comment":"Grandma's 80th birthday"}""")
        val res = patch(id("a.jpg"), """{"comment":"${"a".repeat(501)}","hidden":true}""")
        assertEquals(400, res.statusCode())
        assertEquals(setOf("comment"), errorFields(res))
        val photo = page().items.single()
        assertEquals("Grandma's 80th birthday", photo.comment, "the photo keeps its comment")
        assertTrue(photo.visible, "and stays visible")
        // 500 after trimming are fine.
        assertEquals(200, patch(id("a.jpg"), """{"comment":"  ${"a".repeat(500)}  "}""").statusCode())
        assertEquals(setOf("comment"), errorFields(patch(id("a.jpg"), """{"comment":5}""")))
    }

    /** The contract's `maxLength: 500` counts code points, as the frame does: 500 emoji pass the response check. */
    @Test
    fun `A comment of 500 emoji is stored and passes the contract, 501 are refused`() {
        put("a.jpg")
        frame.scan()
        val emoji = "🎂".repeat(500)
        val res = patch(id("a.jpg"), """{"comment":"$emoji"}""")
        assertEquals(200, res.statusCode())
        assertEquals(emoji, photoOf(res).comment)
        assertEquals(emoji, page().items.single().comment)
        assertEquals(400, patch(id("a.jpg"), """{"comment":"$emoji🎂"}""").statusCode())
    }

    /** Spec `photo-library`: Comment of a photo, through the API. */
    @Test
    fun `Set, normalize and remove a comment`() {
        put("a.jpg")
        frame.scan()
        assertNull(page().items.single().comment)
        assertEquals("Grandma's 80th birthday", photoOf(patch(id("a.jpg"), """{"comment":"  Grandma's 80th birthday "}""")).comment)
        assertEquals("Grandma's birthday", photoOf(patch(id("a.jpg"), """{"comment":"Grandma's\nbirthday"}""")).comment)
        assertNull(photoOf(patch(id("a.jpg"), """{"comment":"   "}""")).comment)
        patch(id("a.jpg"), """{"comment":"again"}""")
        assertNull(photoOf(patch(id("a.jpg"), """{"comment":null}""")).comment)
    }

    /** Spec `photo-library`: Comment and location in the photo list › Set only the comment. */
    @Test
    fun `Set only the comment of a hidden photo`() {
        put("a.jpg")
        frame.scan()
        patch(id("a.jpg"), """{"hidden":true}""")
        val photo = photoOf(patch(id("a.jpg"), """{"comment":"Grandma's 80th birthday"}"""))
        assertEquals("Grandma's 80th birthday", photo.comment)
        assertTrue(photo.hidden, "stays hidden")
    }

    /** Spec `photo-library`: Comment and location in the photo list › Photo with comment and position. */
    @Test
    fun `Photo with comment and position`() {
        put("tuscany/siena.jpg", "gps-siena.jpg")
        put("a.jpg")
        frame.scan()
        patch(id("tuscany/siena.jpg"), """{"comment":"Grandma's 80th birthday"}""")
        val photos = page().items.associateBy { it.path }
        val siena = photos.getValue("tuscany/siena.jpg")
        assertEquals("Grandma's 80th birthday", siena.comment)
        assertEquals(43.3188, siena.location!!.lat, 1e-6)
        assertEquals(11.3308, siena.location!!.lon, 1e-6)
        assertEquals("Siena, Italy", siena.location!!.place, "the frame follows its English system")
        assertNull(photos.getValue("a.jpg").location, "without a position")
        assertNull(photos.getValue("a.jpg").comment)
        // Spec "Language of the place name": in the frame's language, without reading the photo again.
        val probes = frame.engine.probes.get()
        frame.send("PATCH", "/api/v1/settings", """{"language":"de"}""")
        assertEquals(
            "Siena, Italien",
            page()
                .items
                .first { it.path == "tuscany/siena.jpg" }
                .location!!
                .place,
        )
        assertEquals(probes, frame.engine.probes.get())
        assertEquals(0, frame.engine.metadataReads.get())
    }

    @Test
    fun `A section on a photo of a remote source`() {
        val id = putRemote()
        val res = patch(id, """{"crop":{"x":0.25,"y":0.75,"zoom":2}}""")
        assertEquals(200, res.statusCode(), res.body())
        assertEquals(Crop(0.25, 0.75, 2.0), photoOf(res).crop)
    }

    /** A photo as the Nextcloud source would have put it into the index: no file in the photo folder. */
    private fun putRemote(
        path: String = "holiday/r.jpg",
        video: Boolean = false,
    ): String {
        val photo = PhotoEntry(PhotoEntry.idFor("nextcloud", path), "nextcloud", path, 400, 300, 0, 1, 1, 1, etag = "e1")
        val entry = if (video) photo.copy(mediaType = MediaType.VIDEO, durationMs = 4_000) else photo
        frame.core.library.index
            .edit { it.put(entry) }
        return entry.id
    }

    @Test
    fun `The photo list names the source`() {
        put("a.jpg")
        frame.scan()
        putRemote()
        val sources = page().items.associate { it.path to it.source }
        assertEquals(mapOf("a.jpg" to "local", "holiday/r.jpg" to "nextcloud"), sources)
    }

    @Test
    fun `A Nextcloud photo cannot be deleted but can be hidden`() {
        val id = putRemote()
        val res = frame.send("DELETE", "/api/v1/photos/$id")
        assertEquals(409, res.statusCode())
        assertEquals(
            "read_only_source",
            Json
                .parseToJsonElement(res.body())
                .jsonObject["error"]!!
                .jsonObject["code"]!!
                .jsonPrimitive.content,
        )
        assertEquals(1, page().total, "the photo stays")
        val hidden = frame.send("PATCH", "/api/v1/photos/$id", """{"hidden":true}""")
        assertEquals(200, hidden.statusCode())
        assertEquals("nextcloud", ApiJson.decodeFromString(PhotoDto.serializer(), hidden.body()).source)
    }

    @Test
    fun `A batch that deletes a local and a Nextcloud photo reports the Nextcloud one as failed`() {
        put("a.jpg")
        frame.scan()
        val remote = putRemote()
        val res = frame.send("POST", "/api/v1/photos:batch", """{"action":"delete","ids":["${id("a.jpg")}","$remote"]}""")
        assertEquals(200, res.statusCode())
        val result = ApiJson.decodeFromString(BatchResultDto.serializer(), res.body())
        assertEquals(1, result.processed)
        assertEquals(listOf(remote), result.failed)
        assertFalse(File(frame.photos, "a.jpg").exists())
        assertEquals(listOf("holiday/r.jpg"), page().items.map { it.path })
    }

    private fun libraryVersion() =
        ApiJson
            .decodeFromString(StateDto.serializer(), frame.get("/api/v1/state").body())
            .libraryVersion

    private fun batch(
        action: String,
        ids: List<String>,
    ) = frame.send("POST", "/api/v1/photos:batch", ids.joinToString(",", "{\"action\":\"$action\",\"ids\":[", "]}") { "\"$it\"" })

    /** Spec `photo-library`: Batch changes › Large batch, counted with 1,000 photos. */
    @Test
    fun `A batch of 1,000 IDs changes the library version once`() {
        val ids = (0 until 1000).map { id("many/$it.jpg") }
        // Entries with the size and time of their files: the scan finds them unchanged and opens none of them.
        val files = (0 until 1000).map { put("many/$it.jpg").apply { setLastModified(1_700_000_000_000) } }
        frame.core.library.index.edit { edit ->
            ids.forEachIndexed { i, id ->
                edit.put(PhotoEntry(id, "local", "many/$i.jpg", 400, 300, i.toLong(), files[i].length(), files[i].lastModified(), 1))
            }
        }
        val before = libraryVersion()
        val res = batch("hide", ids)
        assertEquals(200, res.statusCode())
        assertEquals(1000, ApiJson.decodeFromString(BatchResultDto.serializer(), res.body()).processed)
        assertEquals(before + 1, libraryVersion())
    }

    private fun batchResult(res: io.github.tycho991.openframe.core.testing.Res): BatchResultDto {
        assertEquals(200, res.statusCode(), res.body())
        return ApiJson.decodeFromString(BatchResultDto.serializer(), res.body())
    }

    /** Spec `photo-library`: Batch changes › Mixed batch, › Nothing to change; Delete › Batch with Nextcloud photos. */
    @Test
    fun `A mixed batch is one change of the library with the same lists as before`() {
        listOf("a.jpg", "b.jpg", "c.jpg").forEach { put(it) }
        frame.scan()
        val remote = putRemote()
        val unknown = "local-${"f".repeat(40)}"
        val (a, b, c) = listOf("a.jpg", "b.jpg", "c.jpg").map(::id)

        var before = libraryVersion()
        val hidden = batchResult(batch("hide", listOf(a, b, remote, unknown, a)))
        assertEquals(3, hidden.processed, "a Nextcloud photo can be hidden; a repeated ID counts once")
        assertEquals(listOf(unknown), hidden.missing)
        assertEquals(emptyList<String>(), hidden.failed)
        assertEquals(before + 1, libraryVersion())

        before = libraryVersion()
        val again = batchResult(batch("hide", listOf(a, b)))
        assertEquals(2, again.processed, "already hidden still counts as processed")
        assertEquals(before, libraryVersion(), "nothing to change")

        before = libraryVersion()
        frame.notifiedTogether.clear()
        val deleted = batchResult(batch("delete", listOf(a, c, remote, unknown)))
        assertEquals(2, deleted.processed)
        assertEquals(listOf(remote), deleted.failed)
        assertEquals(listOf(unknown), deleted.missing)
        assertEquals(before + 1, libraryVersion())
        assertEquals(listOf(setOf("a.jpg", "c.jpg")), frame.notifiedTogether.map { files -> files.map { it.name }.toSet() }, "one report")
        assertEquals(setOf("b.jpg", "holiday/r.jpg"), page().items.map { it.path }.toSet())
    }

    /** Spec `photo-library`: Delete; Photo folder kept › Delete while the storage is unavailable. */
    @Test
    fun `Deleting one photo keeps its answers and refuses while the storage is unavailable`() {
        put("a.jpg")
        put("b.jpg")
        frame.scan()
        val remote = putRemote()
        assertEquals(404, frame.send("DELETE", "/api/v1/photos/local-${"0".repeat(40)}").statusCode())
        assertEquals(409, frame.send("DELETE", "/api/v1/photos/$remote").statusCode())
        frame.core.trash.renameFile = { _, _ -> false }
        val failed = frame.send("DELETE", "/api/v1/photos/${id("a.jpg")}")
        assertEquals(500, failed.statusCode())
        assertTrue(failed.body().contains("delete_failed"), failed.body())
        frame.core.trash.renameFile = { from, to -> from.renameTo(to) }

        frame.platform.mounted = false
        val single = frame.send("DELETE", "/api/v1/photos/${id("a.jpg")}")
        assertEquals(503, single.statusCode())
        assertTrue(single.body().contains("storage_unavailable"), single.body())
        val batched = batch("delete", listOf(id("a.jpg"), id("b.jpg")))
        assertEquals(503, batched.statusCode())
        assertTrue(batched.body().contains("storage_unavailable"), batched.body())
        assertTrue(File(frame.photos, "a.jpg").exists() && File(frame.photos, "b.jpg").exists(), "nothing deleted")
        assertEquals(3, frame.core.library.index.library.value.photos.size, "the photos stay in the library")
        // Without a local photo the batch answers as before: a Nextcloud photo is failed, an unknown ID missing.
        val remoteOnly = batchResult(batch("delete", listOf(remote, "local-${"e".repeat(40)}")))
        assertEquals(listOf(remote), remoteOnly.failed)
        assertEquals(409, frame.send("DELETE", "/api/v1/photos/$remote").statusCode())
        frame.platform.mounted = true
        assertEquals(204, frame.send("DELETE", "/api/v1/photos/${id("a.jpg")}").statusCode())
    }

    /** Spec `photo-library`: Implausible capture dates › Camera without a set clock. */
    @Test
    fun `A capture date before 1800 counts as missing and the file date applies`() {
        // What a lenient parse makes of `0000:00:00 00:00:00`.
        frame.engine.takenAtOverride = { java.time.Instant.parse("-0001-11-30T00:00:00Z") }
        val file = put("clockless.jpg").apply { setLastModified(1_700_000_000_000) }
        frame.scan()
        val photo = page().items.single()
        assertEquals(
            java.time.Instant
                .ofEpochMilli(file.lastModified())
                .toString(),
            photo.takenAt,
        )
        assertEquals(
            1_700_000_000_000L,
            java.time.Instant
                .parse(photo.takenAt)
                .toEpochMilli(),
        )
    }

    @Test
    fun `Hide and delete several by batch`() {
        listOf("a.jpg", "b.jpg", "c.jpg").forEach { put(it) }
        frame.scan()
        val ids = listOf("a.jpg", "b.jpg").map(::id)
        val res =
            frame.send(
                "POST",
                "/api/v1/photos:batch",
                """{"action":"hide","ids":["${ids[0]}","${ids[1]}","local-${"f".repeat(40)}"]}""",
            )
        assertEquals(200, res.statusCode())
        val result = ApiJson.decodeFromString(BatchResultDto.serializer(), res.body())
        assertEquals(2, result.processed)
        assertEquals(listOf("local-${"f".repeat(40)}"), result.missing)
        assertEquals(emptyList<String>(), result.failed)
        assertEquals(1, page("?visible=true").total)
        frame.send("POST", "/api/v1/photos:batch", """{"action":"delete","ids":["${ids[0]}"]}""")
        assertFalse(File(frame.photos, "a.jpg").exists())
        assertEquals(400, frame.send("POST", "/api/v1/photos:batch", """{"action":"rotate","ids":["${ids[1]}"]}""").statusCode())
    }

    @Test
    fun `Fetch page`() {
        for (i in 1..250) put("holiday/%03d.jpg".format(i))
        for (i in 1..20) put("other/%03d.jpg".format(i))
        frame.scan()
        val first = page("?album=holiday&limit=100&sort=name_asc")
        assertEquals(250, first.total)
        val second = page("?album=holiday&limit=100&sort=name_asc&cursor=${first.nextCursor}")
        assertEquals(100, second.items.size)
        assertTrue(second.items.all { it.album == "holiday" })
        assertEquals("holiday/101.jpg", second.items.first().path)
        assertNotNull(second.nextCursor)
        val third = page("?album=holiday&limit=100&sort=name_asc&cursor=${second.nextCursor}")
        assertEquals(50, third.items.size)
        assertNull(third.nextCursor)
        // If the library changes between two pages, the cursor stays valid.
        File(frame.photos, "holiday/101.jpg").delete()
        frame.scan()
        assertEquals("holiday/102.jpg", page("?album=holiday&limit=100&sort=name_asc&cursor=${first.nextCursor}").items.first().path)
        assertEquals(400, frame.get("/api/v1/photos?cursor=broken").statusCode())
        assertEquals(400, frame.get("/api/v1/photos?limit=0").statusCode())
        assertEquals(400, frame.get("/api/v1/photos?sort=random").statusCode())
    }

    @Test
    fun `Sorting by date`() {
        put("old.jpg", "rotated6.jpg")
        put("new.jpg", "landscape.jpg")
        frame.scan()
        assertEquals(listOf("new.jpg", "old.jpg"), page().items.map { it.path })
        assertEquals(listOf("old.jpg", "new.jpg"), page("?sort=date_asc").items.map { it.path })
    }

    @Test
    fun `Entries carry signed image URLs`() {
        put("a.jpg")
        frame.scan()
        val photo = page().items.single()
        assertTrue(photo.urls.thumb.contains("size=thumb"))
        assertTrue(photo.urls.display.contains("t="))
        // Without a token, only with the signature.
        val res = frame.http.requestBytes("GET", photo.urls.thumb)
        assertEquals(200, res.statusCode())
        assertEquals("image/jpeg", res.header("content-type"))
    }

    @Test
    fun `Fetch thumbnail and repeated request`() {
        put("a.jpg")
        frame.scan()
        val url =
            page()
                .items
                .single()
                .urls.thumb
        val res = frame.http.requestBytes("GET", url)
        assertEquals(200, res.statusCode())
        assertTrue(res.header("cache-control")!!.contains("immutable"))
        val img = ImageIO.read(res.bytes().inputStream())
        assertEquals(400, maxOf(img.width, img.height))
        val renders = frame.engine.renders.get()
        val again = frame.http.requestBytes("GET", url, headers = mapOf("If-None-Match" to res.header("etag")!!))
        assertEquals(304, again.statusCode())
        assertEquals(renders, frame.engine.renders.get(), "without rendering again")
    }

    @Test
    fun `Display size at screen resolution`() {
        put("a.jpg")
        frame.scan()
        val res =
            frame.http.requestBytes(
                "GET",
                page()
                    .items
                    .single()
                    .urls.display,
            )
        val img = ImageIO.read(res.bytes().inputStream())
        // 400×300 on 1024×600 in `auto` crops less than a quarter, so it shows the middle 400×234 as `fill` does,
        // which would cover the screen only when scaled up, so it stays at the original's pixels.
        assertEquals(400 to 234, img.width to img.height)
    }

    @Test
    fun `Broken image yields 503`() {
        // In the index but not renderable, for example after damage on the storage.
        val file = put("a.jpg", "broken.jpg")
        val id = id("a.jpg")
        frame.core.library.index.edit {
            it.put(PhotoEntry(id, "local", "a.jpg", 400, 300, 0, file.length(), file.lastModified(), 1))
        }
        assertEquals(503, frame.get("/api/v1/photos/$id/image?size=display").statusCode())
        assertEquals(400, frame.get("/api/v1/photos/$id/image?size=huge").statusCode())
    }

    @Test
    fun `Delete photo`() {
        put("holiday/a.jpg")
        frame.scan()
        val id = id("holiday/a.jpg")
        frame.get("/api/v1/photos/$id/image?size=thumb")
        assertTrue(File(frame.dirs.cache, RenderCache.FOLDER).list()!!.isNotEmpty())
        assertEquals(204, frame.send("DELETE", "/api/v1/photos/$id").statusCode())
        assertFalse(File(frame.photos, "holiday/a.jpg").exists())
        assertEquals(0, page().total)
        // The slideshow's display size may still be rendering: the worker deletes its `.tmp` file when it is done.
        waitFor(message = "rendered sizes removed") { File(frame.dirs.cache, RenderCache.FOLDER).list()!!.isEmpty() }
        assertTrue(frame.notified.any { it.name == "a.jpg" }, "reported to the MediaStore")
        assertEquals(404, frame.send("DELETE", "/api/v1/photos/$id").statusCode())
    }

    @Test
    fun `Skipped files`() {
        put("holiday/x.heic", "photo.heic")
        put("damaged.jpg", "broken.jpg")
        frame.scan()
        val items = ApiJson.decodeFromString(SkippedFileListDto.serializer(), frame.get("/api/v1/skipped-files").body()).items
        assertEquals(mapOf("damaged.jpg" to "corrupt", "holiday/x.heic" to "unsupported"), items.associate { it.path to it.reason })
    }

    /** Spec `photo-library`: Image size limits › Very long strip. */
    @Test
    fun `Very long strip`() {
        File(frame.photos, "strip.png").writeBytes(Fixtures.pngOfSize(500_000, 127))
        File(frame.photos, "huge.png").writeBytes(Fixtures.pngOfSize(12_240, 16_320))
        frame.scan()
        val items = ApiJson.decodeFromString(SkippedFileListDto.serializer(), frame.get("/api/v1/skipped-files").body()).items
        assertEquals(mapOf("huge.png" to "too_large", "strip.png" to "too_large"), items.associate { it.path to it.reason })
        assertEquals(0, frame.engine.decodes.get(), "rejected from the bounds, without decoding")
    }

    @Test
    fun `State tells that the frame changes photos instantly`() {
        fun fallback() =
            Json
                .parseToJsonElement(frame.get("/api/v1/state").body())
                .jsonObject["transitionFallback"]!!
                .jsonPrimitive.content
        assertEquals("false", fallback())
        frame.core.transitions.judge(frameMs = 14f, refreshMs = 17.65f)
        assertEquals("true", fallback())
    }

    /** Spec `web-admin`, "Note on instant changes" › "After saving another transition". */
    @Test
    fun `State right after saving another transition`() {
        fun fallback() =
            Json
                .parseToJsonElement(frame.get("/api/v1/state").body())
                .jsonObject["transitionFallback"]!!
                .jsonPrimitive.content
        frame.core.transitions.judge(frameMs = 14f, refreshMs = 17.65f)
        assertEquals("true", fallback())
        assertEquals(200, frame.send("PATCH", "/api/v1/settings", """{"transitionDurationMs":1200}""").statusCode())
        assertEquals("false", fallback())
    }

    /** Spec `admin-access`, "Query parameters of each request" › "Request without a query after one with a query". */
    @Test
    fun `A request without a query on a kept-alive connection`() {
        put("a.jpg")
        put("b.jpg")
        frame.scan()
        assertEquals(200, frame.send("PATCH", "/api/v1/photos/${id("a.jpg")}", """{"hidden":true}""").statusCode())
        val head = "HTTP/1.1\r\nHost: 127.0.0.1:${frame.http.port()}\r\nAuthorization: Bearer ${frame.token}\r\n\r\n"
        val (visible, all) = frame.http.rawSequence(listOf("GET /api/v1/photos?visible=true $head", "GET /api/v1/photos $head"))
        assertEquals(1, ApiJson.decodeFromString(PhotoPageDto.serializer(), visible.body).total)
        assertEquals(2, ApiJson.decodeFromString(PhotoPageDto.serializer(), all.body).total)
    }

    @Test
    fun `New photo changes the library version`() {
        val before =
            Json
                .parseToJsonElement(frame.get("/api/v1/state").body())
                .jsonObject["libraryVersion"]!!
                .jsonPrimitive.content
        put("a.jpg")
        frame.scan()
        val after =
            Json
                .parseToJsonElement(frame.get("/api/v1/state").body())
                .jsonObject["libraryVersion"]!!
                .jsonPrimitive.content
        assertNotEquals(before, after)
    }

    @Test
    fun `Photo copied over USB appears without a manual scan`() {
        put("usb.jpg")
        val deadline = System.currentTimeMillis() + 5000
        while (frame.core.visiblePhotos.value
                .isEmpty() && System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(50)
        }
        assertEquals(
            listOf("usb.jpg"),
            frame.core.visiblePhotos.value
                .map { it.path },
        )
    }

    private fun stateZone(frame: TestFrame) =
        Json
            .parseToJsonElement(frame.get("/api/v1/state").body())
            .jsonObject["timeZone"]!!
            .jsonPrimitive.content

    @Test
    fun `State tells the frame's time zone and a change of it without a restart`() {
        val clock = TestClock(zoneId = ZoneId.of("Europe/Berlin"))
        TestFrame(File(dir, "zone"), clock = clock).use { zoned ->
            assertEquals("Europe/Berlin", stateZone(zoned))
            clock.zoneId = ZoneId.of("America/New_York")
            assertEquals("America/New_York", stateZone(zoned))
        }
    }

    @Test
    fun `State reports UTC when the frame cannot read its time zone`() {
        val clock = UnreadableZoneClock(TestClock(zoneId = ZoneId.of("Europe/Berlin")))
        TestFrame(File(dir, "zone"), clock = clock).use { zoned ->
            clock.unreadable = true
            try {
                val res = zoned.get("/api/v1/state")
                assertEquals(200, res.statusCode())
                assertEquals(
                    "UTC",
                    Json
                        .parseToJsonElement(res.body())
                        .jsonObject["timeZone"]!!
                        .jsonPrimitive.content,
                )
            } finally {
                clock.unreadable = false
            }
        }
    }

    /** A clock whose zone the time zone data does not know while [unreadable] is set. */
    private class UnreadableZoneClock(
        private val base: TestClock,
    ) : Clock by base {
        @Volatile var unreadable = false

        override fun zone(): ZoneId = if (unreadable) throw ZoneRulesException("Unknown time-zone ID: Mars/Olympus") else base.zone()
    }
}
