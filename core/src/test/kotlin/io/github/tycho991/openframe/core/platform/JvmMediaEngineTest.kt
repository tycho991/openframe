package io.github.tycho991.openframe.core.platform

import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.GpsDirectory
import io.github.tycho991.openframe.core.testing.Fixtures
import io.github.tycho991.openframe.core.testing.JvmMediaEngine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.io.File
import java.time.Instant
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

class JvmMediaEngineTest {
    private val engine = JvmMediaEngine()

    @TempDir
    lateinit var dir: File

    @Test
    fun `Dimensions after rotation`() {
        assertEquals(
            MediaInfo(MediaFormat.JPEG, 400, 300, Instant.parse("2024-07-14T12:30:00Z")),
            engine.probe(Fixtures.file("landscape.jpg")),
        )
        assertEquals(300 to 400, engine.probe(Fixtures.file("rotated6.jpg")).let { it.width to it.height })
        assertEquals(300 to 400, engine.probe(Fixtures.file("rotated8.jpg")).let { it.width to it.height })
        assertNull(engine.probe(Fixtures.file("rotated8.jpg")).takenAt)
    }

    @Test
    fun `Further formats`() {
        assertEquals(MediaFormat.PNG to (200 to 100), engine.probe(Fixtures.file("image.png")).let { it.format to (it.width to it.height) })
        assertEquals(
            MediaFormat.WEBP to (160 to 120),
            engine.probe(Fixtures.file("image.webp")).let { it.format to (it.width to it.height) },
        )
        assertEquals(MediaFormat.GIF to (100 to 80), engine.probe(Fixtures.file("anim.gif")).let { it.format to (it.width to it.height) })
    }

    @Test
    fun `Broken, HEIC and not an image file`() {
        assertEquals(SkipReason.CORRUPT, assertThrows<ImageException> { engine.probe(Fixtures.file("broken.jpg")) }.reason)
        assertEquals(SkipReason.UNSUPPORTED, assertThrows<ImageException> { engine.probe(Fixtures.file("photo.heic")) }.reason)
        assertEquals(SkipReason.CORRUPT, assertThrows<ImageException> { engine.probe(Fixtures.file("note.txt")) }.reason)
    }

    @Test
    fun `Rendering rotates by EXIF`() {
        val out = File(dir, "out.jpg")
        engine.render(Fixtures.file("rotated6.jpg"), out, 150, 200)
        val img = ImageIO.read(out)
        assertEquals(150 to 200, img.width to img.height)
        // The red marker was at the top left in the stored image, after a 90° clockwise rotation it is at the top right.
        val topRight = img.getRGB(140, 10)
        val red = (topRight shr 16) and 0xff
        val green = (topRight shr 8) and 0xff
        assertEquals(true, red > 200 && green < 80, "top right red, was ${Integer.toHexString(topRight)}")
    }

    /** Design decision 7 of `rotate-photos`: the own rotation composes with EXIF, and the region is in the turned picture. */
    @Test
    fun `A turned render is the picture turned`() {
        val out = File(dir, "out.jpg")
        engine.render(Fixtures.file("rotated6.jpg"), out, 200, 150, turn = 90)
        val img = ImageIO.read(out)
        assertEquals(200 to 150, img.width to img.height)
        // Top right after EXIF 6, then a quarter clockwise: bottom right.
        val bottomRight = img.getRGB(190, 140)
        assertEquals(true, (bottomRight shr 16) and 0xff > 200 && (bottomRight shr 8) and 0xff < 80, Integer.toHexString(bottomRight))
        assertEquals(listOf(90), engine.turns)

        // Quadrants red, green / blue, white, turned a quarter clockwise: blue comes to the top left.
        val source = File(dir, "quadrants.png")
        val image = BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 200) {
            for (y in 0 until 100) {
                image.setRGB(
                    x,
                    y,
                    if (x < 100 && y < 50) {
                        0xff0000
                    } else if (y < 50) {
                        0x00ff00
                    } else if (x < 100) {
                        0x0000ff
                    } else {
                        0xffffff
                    },
                )
            }
        }
        ImageIO.write(image, "png", source)
        engine.render(source, out, 40, 80, Region(0.0, 0.0, 0.5, 0.5), turn = 90)
        val part = ImageIO.read(out)
        assertEquals(40 to 80, part.width to part.height)
        val rgb = part.getRGB(20, 40)
        assertEquals(true, rgb and 0xff > 200 && (rgb shr 16) and 0xff < 60, "blue, was ${Integer.toHexString(rgb)}")
        // Upside down, the white quadrant is at the top left.
        engine.render(source, out, 80, 40, Region(0.0, 0.0, 0.5, 0.5), turn = 180)
        val white = ImageIO.read(out).getRGB(40, 20)
        assertEquals(true, (white shr 8) and 0xff > 200 && white and 0xff > 200, "white, was ${Integer.toHexString(white)}")
    }

    @Test
    fun `Rendering a region renders only that part`() {
        // Four quadrants in distinct colours: red, green / blue, white.
        val source = File(dir, "quadrants.png")
        val image = BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 200) {
            for (y in 0 until 100) {
                val color =
                    when {
                        x < 100 && y < 50 -> 0xff0000
                        y < 50 -> 0x00ff00
                        x < 100 -> 0x0000ff
                        else -> 0xffffff
                    }
                image.setRGB(x, y, color)
            }
        }
        ImageIO.write(image, "png", source)
        val out = File(dir, "out.jpg")
        engine.render(source, out, 80, 40, Region(0.0, 0.0, 0.5, 0.5))
        val img = ImageIO.read(out)
        assertEquals(80 to 40, img.width to img.height)
        for ((x, y) in listOf(2 to 2, 77 to 2, 2 to 37, 77 to 37, 40 to 20)) {
            val rgb = img.getRGB(x, y)
            val red = (rgb shr 16) and 0xff
            val green = (rgb shr 8) and 0xff
            val blue = rgb and 0xff
            assertEquals(true, red > 200 && green < 60 && blue < 60, "red at $x,$y, was ${Integer.toHexString(rgb)}")
        }
        assertEquals(listOf(Region(0.0, 0.0, 0.5, 0.5)), engine.regions)
    }

    @Test
    fun `The GPS fixtures carry their positions`() {
        // Read with metadata-extractor directly, apart from the engine and its validity rule.
        fun raw(name: String) =
            ImageMetadataReader
                .readMetadata(Fixtures.file(name))
                .getFirstDirectoryOfType(GpsDirectory::class.java)
                ?.geoLocation
                ?.let { it.latitude to it.longitude }
        assertPosition(43.3188, 11.3308, raw("gps-siena.jpg"))
        assertPosition(-22.9068, -43.1729, raw("gps-rio.jpg"))
        assertPosition(0.0, 0.0, raw("gps-zero.jpg"))
        assertNull(raw("landscape.jpg"))
    }

    @Test
    fun `Photo with GPS position`() {
        val siena = engine.probe(Fixtures.file("gps-siena.jpg")).gps
        assertPosition(43.3188, 11.3308, siena?.let { it.lat to it.lon })
        val rio = engine.readMetadata(Fixtures.file("gps-rio.jpg")).gps
        assertPosition(-22.9068, -43.1729, rio?.let { it.lat to it.lon })
    }

    @Test
    fun `Photo without GPS position`() {
        assertNull(engine.probe(Fixtures.file("landscape.jpg")).gps)
        assertEquals(ImageMetadata.NONE, engine.readMetadata(Fixtures.file("landscape.jpg")))
        assertEquals(ImageMetadata.NONE, engine.readMetadata(Fixtures.file("image.png")))
        assertEquals(ImageMetadata.NONE, engine.readMetadata(Fixtures.file("broken.jpg")))
        assertEquals(ImageMetadata.NONE, engine.readMetadata(File(dir, "gone.jpg")))
    }

    @Test
    fun `Valid GPS position - position zero`() {
        assertNull(engine.probe(Fixtures.file("gps-zero.jpg")).gps)
        assertNull(engine.readMetadata(Fixtures.file("gps-zero.jpg")).gps)
    }

    @Test
    fun `The validity rule`() {
        assertEquals(GeoPoint(90.0, -180.0), GeoPoint.fromExif(90.0, -180.0))
        assertEquals(GeoPoint(0.0, 11.0), GeoPoint.fromExif(0.0, 11.0))
        assertNull(GeoPoint.fromExif(0.0, 0.0))
        assertNull(GeoPoint.fromExif(90.5, 10.0))
        assertNull(GeoPoint.fromExif(10.0, -180.01))
        assertNull(GeoPoint.fromExif(Double.NaN, 10.0))
    }

    @Test
    fun `Reading the metadata decodes nothing`() {
        engine.readMetadata(Fixtures.file("gps-siena.jpg"))
        assertEquals(1, engine.metadataReads.get())
        assertEquals(0, engine.decodes.get())
        assertEquals(0, engine.probes.get())
        engine.probe(Fixtures.file("gps-siena.jpg"))
        assertEquals(1, engine.decodes.get())
    }

    private fun assertPosition(
        lat: Double,
        lon: Double,
        actual: Pair<Double, Double>?,
    ) {
        assertEquals(lat, actual!!.first, 1e-6)
        assertEquals(lon, actual.second, 1e-6)
    }

    @Test
    fun `Format detection by the first bytes`() {
        assertEquals(MediaFormat.JPEG, MediaFormats.detect(Fixtures.file("landscape.jpg")))
        assertEquals(MediaFormat.HEIF, MediaFormats.detect(Fixtures.file("photo.heic")))
        assertNull(MediaFormats.detect(Fixtures.file("note.txt")))
        assertEquals(true, MediaFormats.hasMediaExtension("Urlaub/IMG_1.JPEG"))
        // Design decision 2 of `video-support`: an mp4 is a video now, no longer ignored.
        assertEquals(true, MediaFormats.hasMediaExtension("clip.mp4"))
        assertEquals(true, MediaFormats.hasVideoExtension("holiday/CLIP.MOV"))
        assertEquals(false, MediaFormats.hasVideoExtension("a.jpg"))
        assertEquals(false, MediaFormats.hasMediaExtension("note.txt"))
    }

    /** Design decision 2 of `video-support`: containers by their first bytes, independent of the name. */
    @Test
    fun `Every video fixture is detected by its content`() {
        val expected =
            mapOf(
                "clip-720p.mp4" to MediaFormat.MP4,
                "clip-rotated.mp4" to MediaFormat.MP4,
                "clip-short.mp4" to MediaFormat.MP4,
                "clip-hevc.mov" to MediaFormat.QUICKTIME,
                "clip-vp8.webm" to MediaFormat.WEBM,
                "audio-only.mp4" to MediaFormat.MP4,
                "truncated.mp4" to MediaFormat.MP4,
            )
        for ((name, format) in expected) {
            assertEquals(format, MediaFormats.detect(Fixtures.video(name)), name)
            assertEquals(MediaType.VIDEO, format.kind)
        }
        val misnamed = Fixtures.video("clip-720p.mp4").copyTo(File(dir, "clip.jpg"))
        assertEquals(MediaFormat.MP4, MediaFormats.detect(misnamed), "an MP4 named .jpg")
        assertEquals(MediaFormat.HEIF, MediaFormats.detect(Fixtures.file("photo.heic")), "HEIC stays HEIF")
        assertEquals(MediaType.PHOTO, MediaFormat.HEIF.kind)
        assertNull(MediaFormats.detect(Fixtures.file("note.txt")))
    }

    @Test
    fun `The ftyp brands and the EBML DocType tell the containers apart`() {
        fun ftyp(brand: String) = byteArrayOf(0, 0, 0, 0x18) + "ftyp$brand".toByteArray(Charsets.US_ASCII) + ByteArray(12)
        for (brand in listOf(
            "isom",
            "iso2",
            "mp41",
            "mp42",
            "avc1",
            "M4V ",
        )) {
            assertEquals(MediaFormat.MP4, MediaFormats.detect(ftyp(brand)), brand)
        }
        assertEquals(MediaFormat.QUICKTIME, MediaFormats.detect(ftyp("qt  ")))
        for (brand in listOf("3gp4", "3gp5", "3g2a")) assertEquals(MediaFormat.THREE_GPP, MediaFormats.detect(ftyp(brand)), brand)
        for (brand in listOf("heic", "mif1", "msf1")) assertEquals(MediaFormat.HEIF, MediaFormats.detect(ftyp(brand)), brand)
        assertNull(MediaFormats.detect(ftyp("crx ")), "another ISO file")
        assertNull(MediaFormats.detect(ftyp("M4A ")), "audio only by its brand")
        val webm = Fixtures.video("clip-vp8.webm").readBytes().copyOf(MediaFormats.HEADER_BYTES)
        assertEquals(MediaFormat.WEBM, MediaFormats.detect(webm))
        // The same EBML header with the DocType `matroska`: not a WebM file.
        val matroska =
            byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x88.toByte(), 0x42, 0x82.toByte(), 0x88.toByte()) +
                "matroska".toByteArray(Charsets.US_ASCII)
        assertNull(MediaFormats.detect(matroska))
        assertNull(MediaFormats.detect(webm.copyOf(6)), "cut off before the DocType")
    }

    /** Spec `photo-library`: Brands of MP4 files. */
    @Test
    fun `Further major brands and the compatible brands make an MP4`() {
        fun ftyp(
            major: String,
            vararg compatible: String,
            size: Int = 16 + 4 * compatible.size,
        ) = (byteArrayOf(0, 0, 0, size.toByte()) + "ftyp$major".toByteArray(Charsets.US_ASCII) + ByteArray(4))
            .plus(compatible.joinToString("").toByteArray(Charsets.US_ASCII))
            .copyOf(MediaFormats.HEADER_BYTES)
        for (brand in listOf("iso4", "iso5", "iso6", "mp71", "MSNV", "XAVC", "dash", "M4VH", "M4VP")) {
            assertEquals(MediaFormat.MP4, MediaFormats.detect(ftyp(brand)), brand)
        }
        assertEquals(MediaFormat.MP4, MediaFormats.detect(ftyp("CAEP", "CAEP", "mp42")))
        assertNull(MediaFormats.detect(ftyp("CAEP", "CAEP", "abcd")), "no known brand")
        assertNull(MediaFormats.detect(ftyp("CAEP", "CAEP", "mp42", size = 20)), "beyond the end of the box")
        for (brand in listOf("avif", "avis", "M4A ", "crx ")) {
            assertNull(MediaFormats.detect(ftyp(brand, "mif1", "isom", "mp42")), "$brand is no video")
        }
        assertEquals(MediaFormat.HEIF, MediaFormats.detect(ftyp("heic", "mif1", "mp42")))
    }

    /** Spec `photo-library`: Supported videos › Phone clip. */
    @Test
    fun `Supported videos - Phone clip`() {
        val info = engine.probe(Fixtures.video("clip-720p.mp4"))
        assertEquals(
            MediaInfo(MediaFormat.MP4, 1280, 720, Instant.parse("2025-07-14T16:20:00Z"), gps = null, durationMs = 2_000),
            info,
        )
        assertEquals(MediaType.VIDEO, info.mediaType)
        assertEquals(1_200L, engine.probe(Fixtures.video("clip-short.mp4")).durationMs)
        assertNull(engine.probe(Fixtures.video("clip-short.mp4")).takenAt, "QuickTime's time 0 is no creation time")
        assertEquals(
            Triple(320, 240, 1_000L),
            engine.probe(Fixtures.video("clip-vp8.webm")).let { Triple(it.width, it.height, it.durationMs) },
        )
        // Told by the content, also under another name.
        val misnamed = Fixtures.video("clip-720p.mp4").copyTo(File(dir, "clip.jpg"))
        assertEquals(MediaType.VIDEO, engine.probe(misnamed).mediaType)
    }

    /** Spec `photo-library`: Supported videos › Codec the device cannot play. */
    @Test
    fun `Supported videos - Codec the device cannot play`() {
        val hevc = Fixtures.video("clip-hevc.mov")
        assertEquals(
            listOf(MediaFormat.QUICKTIME, 640, 360, 1_000L),
            engine.probe(hevc).let { listOf(it.format, it.width, it.height, it.durationMs) },
            "a device with a decoder for it",
        )
        val old = JvmMediaEngine(playableCodecs = setOf("h264", "vp8"))
        assertEquals(SkipReason.UNSUPPORTED, assertThrows<ImageException> { old.probe(hevc) }.reason)
        assertEquals(MediaType.VIDEO, old.probe(Fixtures.video("clip-720p.mp4")).mediaType)
        assertEquals(true, old.canDecode(MediaFormat.QUICKTIME), "the container alone does not tell the codec")
    }

    /** Spec `photo-library`: Supported videos › Sound only, and a truncated file. */
    @Test
    fun `Supported videos - Sound only`() {
        assertEquals(SkipReason.CORRUPT, assertThrows<ImageException> { engine.probe(Fixtures.video("audio-only.mp4")) }.reason)
        assertEquals(SkipReason.CORRUPT, assertThrows<ImageException> { engine.probe(Fixtures.video("truncated.mp4")) }.reason)
    }

    /** Spec `photo-library`: Metadata of videos › Portrait clip. */
    @Test
    fun `Metadata of videos - Portrait clip`() {
        val info = engine.probe(Fixtures.video("clip-rotated.mp4"))
        assertEquals(720 to 1280, info.width to info.height, "dimensions after the rotation")
        assertEquals(90, info.rotation, "clockwise, from the track header's matrix")
        assertEquals(0, engine.probe(Fixtures.video("clip-720p.mp4")).rotation)
        assertEquals(2_000L, info.durationMs)
        assertEquals(Instant.parse("2025-07-14T16:20:00Z"), info.takenAt)
    }

    /** Spec `photo-library`: Metadata of videos › Clip with a location. */
    @Test
    fun `Metadata of videos - Clip with a location`() {
        val clip = Fixtures.video("clip-rotated.mp4")
        assertPosition(43.3188, 11.3308, engine.probe(clip).gps?.let { it.lat to it.lon })
        assertPosition(43.3188, 11.3308, engine.readMetadata(clip).gps?.let { it.lat to it.lon })
        assertNull(engine.probe(Fixtures.video("clip-720p.mp4")).gps)
    }

    /** Spec `photo-library`: Poster of a video; design decision 10 of `video-support`. */
    @Test
    fun `A poster is a grey JPEG of the requested size`() {
        val out = File(dir, "poster.jpg")
        engine.render(Fixtures.video("clip-rotated.mp4"), out, 225, 400, frame = PosterFrame.PREVIEW)
        val img = ImageIO.read(out)
        assertEquals(225 to 400, img.width to img.height)
        assertEquals(JvmMediaEngine.POSTER_GREY.toDouble(), (img.getRGB(100, 200) and 0xff).toDouble(), 2.0)
        assertEquals(listOf(PosterFrame.PREVIEW), engine.frames)
        assertEquals(
            SkipReason.CORRUPT,
            assertThrows<ImageException> { engine.render(Fixtures.video("truncated.mp4"), File(dir, "t.jpg"), 10, 10) }.reason,
        )
    }

    @Test
    fun `The preview frame is at one second, or at half the length below two seconds`() {
        assertEquals(1_000L, PosterFrame.previewAtMs(10_000))
        assertEquals(1_000L, PosterFrame.previewAtMs(2_000))
        assertEquals(600L, PosterFrame.previewAtMs(1_200))
    }

    /** Spec `photo-library`: Supported formats › Large progressive JPEG on an old device. */
    @Test
    fun `Progressive JPEGs are told apart by their frame header`() {
        val image = BufferedImage(64, 40, BufferedImage.TYPE_INT_RGB)
        val progressive = File(dir, "progressive.jpg")
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        ImageIO.createImageOutputStream(progressive).use { out ->
            writer.output = out
            val param = writer.defaultWriteParam.apply { progressiveMode = ImageWriteParam.MODE_DEFAULT }
            writer.write(null, IIOImage(image, null, null), param)
        }
        writer.dispose()
        assertEquals(true, MediaFormats.isProgressiveJpeg(progressive))
        // Baseline with EXIF segments before the frame header.
        assertEquals(false, MediaFormats.isProgressiveJpeg(Fixtures.file("landscape.jpg")))
        assertEquals(false, MediaFormats.isProgressiveJpeg(Fixtures.file("image.png")))
        assertEquals(false, MediaFormats.isProgressiveJpeg(Fixtures.file("note.txt")))
        // Cut off before the frame header.
        val cut = File(dir, "cut.jpg").apply { writeBytes(progressive.readBytes().copyOf(20)) }
        assertEquals(false, MediaFormats.isProgressiveJpeg(cut))
    }
}
