package io.github.tycho991.openframe.android

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import io.github.tycho991.openframe.core.library.Crop
import io.github.tycho991.openframe.core.library.PixelSize
import io.github.tycho991.openframe.core.library.Presentation
import io.github.tycho991.openframe.core.platform.ExifOrientation
import io.github.tycho991.openframe.core.platform.ImageException
import io.github.tycho991.openframe.core.platform.ImageMetadata
import io.github.tycho991.openframe.core.platform.MediaFormat
import io.github.tycho991.openframe.core.platform.Region
import io.github.tycho991.openframe.core.platform.SkipReason
import io.github.tycho991.openframe.core.settings.FillMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.awt.image.BufferedImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.imageio.ImageIO

/** The image pipeline with real decoders through Robolectric, with the test images from :core. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class AndroidMediaEngineTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val engine = AndroidMediaEngine(sdkInt = 28)

    private fun fixture(name: String): File {
        val stream = requireNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "Fixture $name is missing" }
        return File(tmp.root, name).also { f -> stream.use { s -> f.outputStream().use { s.copyTo(it) } } }
    }

    private fun skipReason(block: () -> Unit): SkipReason {
        try {
            block()
        } catch (e: ImageException) {
            return e.reason
        }
        fail("ImageException expected")
        throw AssertionError()
    }

    /** Design decision 14 of `nextcloud-hardening`: a HEIC download ends after its first bytes before Android 9. */
    @Test
    fun `HEIC can be decoded from SDK 28, not at SDK 23`() {
        assertFalse(AndroidMediaEngine(sdkInt = 23).canDecode(MediaFormat.HEIF))
        assertTrue(AndroidMediaEngine(sdkInt = 23).canDecode(MediaFormat.JPEG))
        assertTrue(AndroidMediaEngine(sdkInt = 28).canDecode(MediaFormat.HEIF))
        assertTrue(engine.canDecode(MediaFormat.HEIF))
    }

    @Test
    fun dimensionsAfterRotationAndCaptureDate() {
        val landscape = engine.probe(fixture("landscape.jpg"))
        assertEquals(MediaFormat.JPEG, landscape.format)
        assertEquals(400 to 300, landscape.width to landscape.height)
        val expected =
            SimpleDateFormat(
                "yyyy:MM:dd HH:mm:ss",
                Locale.US,
            ).apply { timeZone = TimeZone.getDefault() }.parse("2024:07:14 12:30:00")!!
        assertEquals(expected.time, landscape.takenAt?.toEpochMilli())
        assertEquals(300 to 400, engine.probe(fixture("rotated6.jpg")).let { it.width to it.height })
        assertEquals(300 to 400, engine.probe(fixture("rotated8.jpg")).let { it.width to it.height })
        assertNull(engine.probe(fixture("rotated8.jpg")).takenAt)
    }

    /** Spec `photo-library`: Implausible capture dates › Camera without a set clock. */
    @Test
    fun `A date that is not on the calendar is no capture date`() {
        assertNull(AndroidMediaEngine.parseExifDate("0000:00:00 00:00:00"))
        assertNull(AndroidMediaEngine.parseExifDate("2024:00:00 00:00:00"))
        assertNull(AndroidMediaEngine.parseExifDate("2024:02:30 12:00:00"))
        assertNull(AndroidMediaEngine.parseExifDate("    :  :     :  :  "))
        val valid = AndroidMediaEngine.parseExifDate("2024:07:14 12:30:00")
        val expected =
            SimpleDateFormat(
                "yyyy:MM:dd HH:mm:ss",
                Locale.US,
            ).apply { timeZone = TimeZone.getDefault() }.parse("2024:07:14 12:30:00")!!
        assertEquals(expected.time, valid?.toEpochMilli())
    }

    /** A time in the gap of the switch to summer time is a capture date, moved forward as java.time does. */
    @Test
    fun `A time in the gap of the switch to summer time is a capture date`() {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
            val inGap = AndroidMediaEngine.parseExifDate("2024:03:31 02:30:00")
            assertEquals(java.time.Instant.parse("2024-03-31T01:30:00Z"), inGap)
            assertEquals(java.time.Instant.parse("2024-07-14T10:30:00Z"), AndroidMediaEngine.parseExifDate("2024:07:14 12:30:00"))
        } finally {
            TimeZone.setDefault(before)
        }
    }

    /** The offset the camera recorded applies; an unknown zone of the device falls back to UTC (review). */
    @Test
    fun `The recorded offset applies and an unknown device zone falls back to UTC`() {
        assertEquals(
            java.time.Instant.parse("2024-07-14T10:30:00Z"),
            AndroidMediaEngine.parseExifDate("2024:07:14 12:30:00", "+02:00") { java.time.ZoneOffset.UTC },
        )
        assertEquals(
            java.time.Instant.parse("2024-07-14T12:30:00Z"),
            AndroidMediaEngine.parseExifDate("2024:07:14 12:30:00", "garbage") { java.time.ZoneOffset.UTC },
        )
        assertEquals(
            java.time.Instant.parse("2024-07-14T12:30:00Z"),
            AndroidMediaEngine.parseExifDate("2024:07:14 12:30:00") { throw java.time.zone.ZoneRulesException("Unknown time-zone ID") },
        )
    }

    @Test
    fun gpsPositionFromExif() {
        val siena = engine.probe(fixture("gps-siena.jpg")).gps!!
        assertEquals(43.3188, siena.lat, 1e-4)
        assertEquals(11.3308, siena.lon, 1e-4)
        val rio = engine.readMetadata(fixture("gps-rio.jpg")).gps!!
        assertEquals(-22.9068, rio.lat, 1e-4)
        assertEquals(-43.1729, rio.lon, 1e-4)
        assertEquals(siena.lat, engine.readMetadata(fixture("gps-siena.jpg")).gps!!.lat, 0.0)
        // Rounded to what the float of getLatLong holds (Frameo, 27 Oct 2026: 43.31880187988281 before).
        assertEquals(43.3188, siena.lat, 0.0)
        assertEquals(11.3308, siena.lon, 0.0)
        assertEquals(-43.1729, AndroidMediaEngine.fromFloat(-43.1729f), 0.0)
    }

    @Test
    fun noGpsPositionWithoutGpsDataOrAtZero() {
        assertNull(engine.probe(fixture("landscape.jpg")).gps)
        assertEquals(ImageMetadata.NONE, engine.readMetadata(fixture("landscape.jpg")))
        assertNull(engine.probe(fixture("gps-zero.jpg")).gps)
        assertNull(engine.readMetadata(fixture("gps-zero.jpg")).gps)
        assertEquals(ImageMetadata.NONE, engine.readMetadata(fixture("image.png")))
        assertEquals(ImageMetadata.NONE, engine.readMetadata(File(tmp.root, "gone.jpg")))
    }

    @Test
    fun furtherFormatsAndGifAsStillImage() {
        assertEquals(200 to 100, engine.probe(fixture("image.png")).let { it.width to it.height })
        assertEquals(160 to 120, engine.probe(fixture("image.webp")).let { it.width to it.height })
        val gif = engine.probe(fixture("anim.gif"))
        assertEquals(MediaFormat.GIF, gif.format)
        val out = File(tmp.root, "gif.jpg")
        engine.render(fixture("anim.gif"), out, 100, 80)
        assertEquals(100, BitmapFactory.decodeFile(out.path).width)
    }

    @Test
    fun brokenFileAndHeicOnOldDevice() {
        assertEquals(SkipReason.CORRUPT, skipReason { engine.probe(fixture("broken.jpg")) })
        assertEquals(SkipReason.CORRUPT, skipReason { engine.probe(fixture("note.txt")) })
        assertEquals(SkipReason.UNSUPPORTED, skipReason { AndroidMediaEngine(sdkInt = 23).probe(fixture("photo.heic")) })
    }

    @Test
    fun renderingRotatesByExifAndWritesJpeg() {
        val out = File(tmp.root, "out.jpg")
        engine.render(fixture("rotated6.jpg"), out, 150, 200)
        val bmp = BitmapFactory.decodeFile(out.path)
        assertEquals(150 to 200, bmp.width to bmp.height)
        // The red marker at the top left in the stored image is at the top right after 90° clockwise.
        val p = bmp.getPixel(140, 10)
        assertTrue("top right red, was ${Integer.toHexString(p)}", Color.red(p) > 200 && Color.green(p) < 80)
        val bytes = out.readBytes()
        assertEquals(0xFF.toByte(), bytes[0])
        assertEquals(0xD8.toByte(), bytes[1])
    }

    /** Design decision 7 of `rotate-photos`: the own rotation composes with the EXIF orientation. */
    @Test
    fun aTurnedPhotoRendersTurned() {
        val out = File(tmp.root, "turned.jpg")
        engine.render(fixture("rotated6.jpg"), out, 200, 150, turn = 90)
        val bmp = BitmapFactory.decodeFile(out.path)
        assertEquals(200 to 150, bmp.width to bmp.height)
        // Top right after EXIF 6, then a quarter clockwise: bottom right.
        val p = bmp.getPixel(190, 140)
        assertTrue("bottom right red, was ${Integer.toHexString(p)}", Color.red(p) > 200 && Color.green(p) < 80)
        val q = bmp.getPixel(10, 10)
        assertTrue("top left not red, was ${Integer.toHexString(q)}", !(Color.red(q) > 200 && Color.green(q) < 80))
    }

    @Test
    fun regionOfAJpegWithExifOrientation6() {
        // Robolectric's region decoder returns empty bitmaps, so the pixels are checked on the fallback, which maps the
        // region the same way; the region decoder itself is checked by its size below and on the devices.
        val pixels = AndroidMediaEngine(sdkInt = 28, regionDecoding = false)

        fun red(p: Int) = Color.red(p) > 200 && Color.green(p) < 80
        // The marker is the top left quarter of the stored 400×300 image, so in the upright 300×400 photo it is at
        // x 225 to 300, y 0 to 100: in the top right quarter, and not in the top left one.
        val right = File(tmp.root, "right.jpg")
        pixels.render(fixture("rotated6.jpg"), right, 150, 200, Region(0.5, 0.0, 0.5, 0.5))
        val r = BitmapFactory.decodeFile(right.path)
        assertEquals(150 to 200, r.width to r.height)
        assertTrue("marker, was ${Integer.toHexString(r.getPixel(140, 10))}", red(r.getPixel(140, 10)))
        assertTrue("marker, was ${Integer.toHexString(r.getPixel(80, 90))}", red(r.getPixel(80, 90)))
        assertTrue("no marker, was ${Integer.toHexString(r.getPixel(60, 10))}", !red(r.getPixel(60, 10)))
        assertTrue("no marker, was ${Integer.toHexString(r.getPixel(140, 110))}", !red(r.getPixel(140, 110)))
        val left = File(tmp.root, "left.jpg")
        pixels.render(fixture("rotated6.jpg"), left, 150, 200, Region(0.0, 0.0, 0.5, 0.5))
        val l = BitmapFactory.decodeFile(left.path)
        assertTrue("no marker in the top left quarter", (0 until 150 step 10).none { x -> red(l.getPixel(x, 10)) })
        // The top right quarter of the upright photo is the top left quarter of the stored one, 200×150.
        val region = ExifOrientation.toStored(6, Region(0.5, 0.0, 0.5, 0.5))
        assertEquals(Region(0.0, 0.0, 0.5, 0.5), region)
        val stored = engine.decodeStored(fixture("rotated6.jpg"), region, 200, 150)
        assertEquals(200 to 150, stored.width to stored.height)
    }

    @Test
    fun regionOfAGifFallsBackToAFullDecode() {
        val out = File(tmp.root, "gif.jpg")
        engine.render(fixture("anim.gif"), out, 50, 40, Region(0.0, 0.0, 0.5, 0.5))
        assertEquals(50 to 40, BitmapFactory.decodeFile(out.path).let { it.width to it.height })
        // 100×80, the top left quarter.
        val part = engine.decodeStored(fixture("anim.gif"), Region(0.0, 0.0, 0.5, 0.5), 50, 40)
        assertEquals(50 to 40, part.width to part.height)
    }

    @Test
    fun aDetailOf48MegapixelsDecodesOnlyItsRegion() {
        // A grey JPEG of 8000×6000, written with ImageIO so that the test needs no 192 MB bitmap.
        val file = File(tmp.root, "big.jpg")
        val image = BufferedImage(8000, 6000, BufferedImage.TYPE_BYTE_GRAY)
        ImageIO.write(image, "jpg", file)
        val p = Presentation.of(8000, 6000, PixelSize(1920, 1200), Crop(0.5, 0.5, 4.0), FillMode.FILL)
        assertEquals(4.0, p.zoom, 1e-9)
        val decoded = engine.decodeStored(file, Region(p.x, p.y, p.width, p.height), p.output.width, p.output.height)
        assertTrue("${decoded.width}×${decoded.height}", decoded.width <= 2 * p.output.width && decoded.height <= 2 * p.output.height)
        assertTrue("${decoded.width}×${decoded.height}", decoded.width >= p.output.width && decoded.height >= p.output.height)
        val out = File(tmp.root, "out.jpg")
        engine.render(file, out, p.output.width, p.output.height, Region(p.x, p.y, p.width, p.height))
        assertEquals(1920 to 1200, BitmapFactory.decodeFile(out.path).let { it.width to it.height })
    }

    @Test
    fun regionInPixels() {
        assertEquals(Rect(0, 0, 400, 300), AndroidMediaEngine.pixels(Region.FULL, 400, 300))
        assertEquals(Rect(100, 75, 300, 225), AndroidMediaEngine.pixels(Region(0.25, 0.25, 0.5, 0.5), 400, 300))
        // Corner and size rounded each on its own, at least one pixel.
        assertEquals(Rect(33, 0, 66, 1), AndroidMediaEngine.pixels(Region(1.0 / 12, 0.0, 1.0 / 12, 0.0001), 400, 3))
        // A section at the sharp zoom shows original pixels 1:1: 6000×4000 on 1920×1200 is a window of exactly
        // 1920×1200 pixels, whether its corner comes out of the doubles as 0.5399… (Lenovo, 26 Oct 2026) or lies
        // between two pixels.
        val sharp = Presentation.sharpZoom(6000, 4000, PixelSize(1920, 1200))
        for ((x, corner) in listOf(0.7 to 3240, 0.7001 to 3241)) {
            val p = Presentation.of(6000, 4000, PixelSize(1920, 1200), Crop(x, 0.6, sharp), FillMode.FILL)
            val rect = AndroidMediaEngine.pixels(Region(p.x, p.y, p.width, p.height), 6000, 4000)
            assertEquals(1920 to 1200, rect.width() to rect.height())
            assertEquals(corner, rect.left)
        }
    }

    @Test
    fun theFallbackNeverDecodesAWholeLargePhotoAtFullSize() {
        // A detail at zoom 4 of 8000×6000 on 1920×1200 would need the whole photo at full size (48 MP): 4 instead.
        val p = Presentation.of(8000, 6000, PixelSize(1920, 1200), Crop(0.5, 0.5, 4.0), FillMode.FILL)
        val region = Region(p.x, p.y, p.width, p.height)
        assertEquals(4, AndroidMediaEngine.fallbackSampleSize(8000, 6000, region, 1920, 1200))
        // Within the limit the region keeps its size: a 1600×1200 photo shown whole needs no sampling.
        assertEquals(1, AndroidMediaEngine.fallbackSampleSize(1600, 1200, Region.FULL, 1600, 1200))
        // The whole 48 MP photo for 1920×1200 is sampled as before: 2000×1500.
        assertEquals(4, AndroidMediaEngine.fallbackSampleSize(8000, 6000, Region.FULL, 1920, 1200))
        val pixels = AndroidMediaEngine(sdkInt = 28, regionDecoding = false)
        val file = File(tmp.root, "big.jpg")
        ImageIO.write(BufferedImage(8000, 6000, BufferedImage.TYPE_BYTE_GRAY), "jpg", file)
        val part = pixels.decodeStored(file, region, 1920, 1200)
        assertTrue("${part.width}×${part.height}", part.width <= 2000 / 4 + 1 && part.height <= 1250 / 4 + 1)
    }

    /** A grey PNG that declares [width]×[height] with one row of data: bounds without a decodable image. */
    private fun pngOfSize(
        width: Int,
        height: Int,
    ): File {
        val out = java.io.ByteArrayOutputStream()
        val data = java.io.DataOutputStream(out)

        fun chunk(
            type: String,
            body: ByteArray,
        ) {
            data.writeInt(body.size)
            val typed = type.toByteArray(Charsets.US_ASCII) + body
            data.write(typed)
            data.writeInt(
                java.util.zip
                    .CRC32()
                    .apply { update(typed) }
                    .value
                    .toInt(),
            )
        }
        data.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
        val header = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(header).apply {
            writeInt(width)
            writeInt(height)
            write(byteArrayOf(8, 0, 0, 0, 0))
        }
        chunk("IHDR", header.toByteArray())
        val row = ByteArray(minOf(width, 4096) + 1)
        val deflated = ByteArray(row.size + 64)
        val n =
            java.util.zip.Deflater().run {
                setInput(row)
                finish()
                deflate(deflated).also { end() }
            }
        chunk("IDAT", deflated.copyOf(n))
        chunk("IEND", ByteArray(0))
        return File(tmp.root, "${width}x$height.png").apply { writeBytes(out.toByteArray()) }
    }

    /** Spec `photo-library`: Supported formats › Large progressive JPEG on an old device. */
    @Test
    fun aFailedProbeOfAProgressiveJpegIsNotSupportedNotDamaged() {
        assertEquals(SkipReason.UNSUPPORTED, AndroidMediaEngine.probeFailure(MediaFormat.JPEG, progressiveJpeg = true).reason)
        assertEquals(SkipReason.CORRUPT, AndroidMediaEngine.probeFailure(MediaFormat.JPEG, progressiveJpeg = false).reason)
        assertEquals(SkipReason.UNSUPPORTED, AndroidMediaEngine.probeFailure(MediaFormat.HEIF, progressiveJpeg = false).reason)
        assertEquals(SkipReason.CORRUPT, AndroidMediaEngine.probeFailure(MediaFormat.PNG, progressiveJpeg = false).reason)
    }

    /** Spec `photo-library`: Image size limits. */
    @Test
    fun probeDecodesAboutOneMegapixelAndRejectsImagesOverTheLimits() {
        assertEquals(16, AndroidMediaEngine.probeSampleSize(1_000_000, 127))
        assertEquals(128, AndroidMediaEngine.probeSampleSize(65_500, 65_500))
        assertEquals(16, AndroidMediaEngine.probeSampleSize(12_240, 16_320))
        assertEquals(8, AndroidMediaEngine.probeSampleSize(8_000, 6_000))
        assertEquals(1, AndroidMediaEngine.probeSampleSize(1_000, 1_000))

        for ((w, h) in listOf(1_000_000 to 127, 500_000 to 127, 65_500 to 65_500, 12_240 to 16_320)) {
            assertEquals("$w×$h", SkipReason.TOO_LARGE, skipReason { engine.probe(pngOfSize(w, h)) })
        }
        // 48 MP passes the limits (Large phone photo); the decoder fills the rows the file does not have.
        val info = engine.probe(pngOfSize(8_000, 6_000))
        assertEquals(8_000 to 6_000, info.width to info.height)
    }

    @Test
    fun inSampleSizeInTwoPasses() {
        assertEquals(1, AndroidMediaEngine.sampleSize(400, 300, 400, 300))
        assertEquals(4, AndroidMediaEngine.sampleSize(8000, 6000, 1920, 1200))
        assertEquals(2, AndroidMediaEngine.sampleSize(8000, 6000, 2560, 1920))
    }
}
