package io.github.tycho991.openframe.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import io.github.tycho991.openframe.core.platform.GeoPoint
import io.github.tycho991.openframe.core.platform.ImageException
import io.github.tycho991.openframe.core.platform.MediaFormat
import io.github.tycho991.openframe.core.platform.MediaInfo
import io.github.tycho991.openframe.core.platform.PosterFrame
import io.github.tycho991.openframe.core.platform.Region
import io.github.tycho991.openframe.core.platform.SkipReason
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList
import org.robolectric.shadows.ShadowMediaExtractor
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource
import java.io.File
import java.nio.ByteBuffer
import java.time.Instant
import android.media.MediaFormat as TrackFormat

/**
 * Probe and poster frames of videos (design decisions 2 and 3 of `video-support`) against Robolectric's media
 * framework: the retriever, the extractor and the codec list are scripted per file.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class AndroidVideoTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val engine = AndroidMediaEngine(sdkInt = 28)

    /** A file that [io.github.tycho991.openframe.core.platform.MediaFormats.detect] takes for an MP4. */
    private fun mp4(name: String): File =
        File(tmp.root, name).apply {
            writeBytes(byteArrayOf(0, 0, 0, 0x18) + "ftypmp42".toByteArray() + ByteArray(20))
        }

    private fun track(
        mime: String = TrackFormat.MIMETYPE_VIDEO_AVC,
        width: Int = 1920,
        height: Int = 1080,
        frameRate: Number? = 30,
    ): TrackFormat =
        TrackFormat.createVideoFormat(mime, width, height).apply {
            when (frameRate) {
                is Int -> {
                    setInteger(TrackFormat.KEY_FRAME_RATE, frameRate)
                }

                is Float -> {
                    setFloat(TrackFormat.KEY_FRAME_RATE, frameRate)
                }

                else -> {}
            }
        }

    /**
     * A device with one AVC decoder up to level 4.2 (1080p at 60 frames per second) and the frame rates [rates], with
     * the size alignment [alignment] and the size range [sizes] if given, as `media_codecs.xml` declares them.
     */
    private fun avcDecoder(
        rates: String = "1-60",
        levels: Array<CodecProfileLevel> = arrayOf(level(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCLevel42)),
        alignment: String? = null,
        sizes: String? = null,
    ) {
        val capabilities =
            TrackFormat().apply {
                setString(TrackFormat.KEY_MIME, TrackFormat.MIMETYPE_VIDEO_AVC)
                setString("frame-rate-range", rates)
                if (alignment != null) setString("alignment", alignment)
                if (sizes != null) setString("size-range", sizes)
            }
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder
                .newBuilder()
                .setName("test.avc.decoder")
                .setIsEncoder(false)
                .setCapabilities(
                    MediaCodecInfoBuilder.CodecCapabilitiesBuilder
                        .newBuilder()
                        .setMediaFormat(capabilities)
                        .setIsEncoder(false)
                        .setProfileLevels(levels)
                        .setColorFormats(intArrayOf(0x7F420888))
                        .build(),
                ).build(),
        )
    }

    private fun level(
        profile: Int,
        level: Int,
    ) = CodecProfileLevel().apply {
        this.profile = profile
        this.level = level
    }

    private fun codecs() = MediaCodecList(MediaCodecList.REGULAR_CODECS)

    /** Scripts [file] as a video with a video track [video] (none if `null`) and the retriever's [metadata]. */
    private fun script(
        file: File,
        video: TrackFormat?,
        metadata: Map<Int, String>,
    ) {
        val source = DataSource.toDataSource(file.path)
        ShadowMediaExtractor.addTrack(source, TrackFormat.createAudioFormat(TrackFormat.MIMETYPE_AUDIO_AAC, 48_000, 2), ByteArray(16))
        if (video != null) ShadowMediaExtractor.addTrack(source, video, ByteArray(16))
        for ((key, value) in metadata) ShadowMediaMetadataRetriever.addMetadata(source, key, value)
    }

    private fun clipMetadata(rotation: Int = 90) =
        mapOf(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH to "1920",
            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT to "1080",
            MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION to "$rotation",
            MediaMetadataRetriever.METADATA_KEY_DURATION to "12500",
            MediaMetadataRetriever.METADATA_KEY_DATE to "20240601T101530.000Z",
            MediaMetadataRetriever.METADATA_KEY_LOCATION to "+43.3188+011.3308/",
            MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO to "yes",
        )

    private fun skipReason(block: () -> Unit): SkipReason {
        try {
            block()
        } catch (e: ImageException) {
            return e.reason
        }
        fail("ImageException expected")
        throw AssertionError()
    }

    /** Design decision 2: the API 21 rule. The frame rate leaves the format and is returned for the capabilities. */
    @Test
    fun `The frame rate is taken out of the format, as an integer or a float`() {
        val integer = track(frameRate = 30)
        assertEquals(30.0, AndroidVideo.takeFrameRate(integer)!!, 0.0)
        assertNull("cleared for the lookup", integer.getString(TrackFormat.KEY_FRAME_RATE))
        val float = track(frameRate = 29.97f)
        assertEquals(29.97, AndroidVideo.takeFrameRate(float)!!, 0.001)
        assertNull(float.getString(TrackFormat.KEY_FRAME_RATE))
        assertNull(AndroidVideo.takeFrameRate(track(frameRate = null)))
        assertNull("already cleared", AndroidVideo.takeFrameRate(integer))
    }

    @Test
    @Config(sdk = [29])
    fun `From API 29 the frame rate is removed from the format`() {
        val format = track(frameRate = 60)
        assertEquals(60.0, AndroidVideo.takeFrameRate(format)!!, 0.0)
        assertTrue(!format.containsKey(TrackFormat.KEY_FRAME_RATE))
    }

    /** An H.264 sequence parameter set as `csd-0` holds it: start code, NAL header 0x67, profile, flags, level. */
    private fun sps(
        profileIdc: Int,
        levelIdc: Int,
        constraints: Int = 0,
    ) = byteArrayOf(0, 0, 0, 1, 0x67, profileIdc.toByte(), constraints.toByte(), levelIdc.toByte(), 0x0a, 0xf8.toByte())

    private fun avcTrack(sps: ByteArray) = track(width = 1280, height = 720).apply { setByteBuffer("csd-0", ByteBuffer.wrap(sps)) }

    @Test
    fun `The profile and level come from the sequence parameter set`() {
        assertEquals(
            AndroidVideo.Profile(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCLevel31),
            AndroidVideo.avcProfile(sps(100, 31)),
        )
        assertEquals(
            "constrained baseline is baseline",
            AndroidVideo.Profile(CodecProfileLevel.AVCProfileBaseline, CodecProfileLevel.AVCLevel31),
            AndroidVideo.avcProfile(sps(66, 31, constraints = 0xc0)),
        )
        assertEquals(
            "level 1b",
            AndroidVideo.Profile(CodecProfileLevel.AVCProfileBaseline, CodecProfileLevel.AVCLevel1b),
            AndroidVideo.avcProfile(sps(66, 11, constraints = 0x10)),
        )
        assertEquals(
            "a three-byte start code",
            AndroidVideo.Profile(CodecProfileLevel.AVCProfileMain, CodecProfileLevel.AVCLevel4),
            AndroidVideo.avcProfile(sps(77, 40).copyOfRange(1, 10)),
        )
        assertEquals(
            "an avcC record",
            AndroidVideo.Profile(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCLevel51),
            AndroidVideo.avcProfile(byteArrayOf(1, 100, 0, 51, 0xff.toByte())),
        )
        assertNull("not a sequence parameter set", AndroidVideo.avcProfile(byteArrayOf(0, 0, 0, 1, 0x68, 100, 0, 31)))
        assertNull("an unknown profile", AndroidVideo.avcProfile(sps(1, 31)))
        assertNull(AndroidVideo.avcProfile(byteArrayOf(0, 0)))
        assertEquals(
            "the extractor's keys first",
            AndroidVideo.Profile(CodecProfileLevel.AVCProfileMain, null),
            AndroidVideo.trackProfile(avcTrack(sps(100, 31)).apply { setInteger("profile", CodecProfileLevel.AVCProfileMain) }),
        )
        assertNull("without csd-0 or keys", AndroidVideo.trackProfile(track()))
    }

    /** Spec `photo-library` › Supported videos › Codec the device cannot play: a profile the decoder does not list. */
    @Test
    fun `A High profile track on a Baseline decoder is unsupported`() {
        avcDecoder(levels = arrayOf(level(CodecProfileLevel.AVCProfileBaseline, CodecProfileLevel.AVCLevel31)))
        assertNull(AndroidVideo.videoDecoder(codecs(), avcTrack(sps(100, 31))))
        assertEquals("test.avc.decoder", AndroidVideo.videoDecoder(codecs(), avcTrack(sps(66, 31, constraints = 0xc0))))
        assertNull("above the decoder's level", AndroidVideo.videoDecoder(codecs(), avcTrack(sps(66, 40))))
        assertEquals(
            "without a known profile as before",
            "test.avc.decoder",
            AndroidVideo.videoDecoder(codecs(), track(width = 1280, height = 720)),
        )
        val clip = mp4("high.mp4")
        script(clip, avcTrack(sps(100, 31)), clipMetadata())
        assertEquals(SkipReason.UNSUPPORTED, skipReason { engine.probe(clip) })
    }

    @Test
    fun `Baseline and High tracks play on a High decoder`() {
        avcDecoder()
        assertEquals("test.avc.decoder", AndroidVideo.videoDecoder(codecs(), avcTrack(sps(66, 31))))
        assertEquals("test.avc.decoder", AndroidVideo.videoDecoder(codecs(), avcTrack(sps(77, 31))))
        assertEquals("test.avc.decoder", AndroidVideo.videoDecoder(codecs(), avcTrack(sps(100, 42))))
        assertNull("level 5.1 above 4.2", AndroidVideo.videoDecoder(codecs(), avcTrack(sps(100, 51))))
        assertNull("High 10 above High", AndroidVideo.videoDecoder(codecs(), avcTrack(sps(110, 31))))
        val clip = mp4("baseline.mp4")
        script(clip, avcTrack(sps(66, 31)), clipMetadata())
        assertEquals(1080 to 1920, engine.probe(clip).let { it.width to it.height })
    }

    /** Spec `photo-library` › Supported videos: a format with `KEY_FRAME_RATE` finds its decoder, checked at that rate. */
    @Test
    fun `The decoder is found for a format with a frame rate and checked at that rate`() {
        avcDecoder(rates = "1-30")
        val format = track(frameRate = 30)
        assertEquals("test.avc.decoder", AndroidVideo.videoDecoder(codecs(), format))
        assertNull("the lookup ran without the frame rate", format.getString(TrackFormat.KEY_FRAME_RATE))
        assertEquals("test.avc.decoder", AndroidVideo.videoDecoder(codecs(), track(frameRate = 29.97f)))
        assertEquals("without a rate the size decides", "test.avc.decoder", AndroidVideo.videoDecoder(codecs(), track(frameRate = null)))
        assertNull("over the decoder's rates", AndroidVideo.videoDecoder(codecs(), track(frameRate = 120)))
        assertNull("over the decoder's size", AndroidVideo.videoDecoder(codecs(), track(width = 3840, height = 2160)))
        assertNull(
            "no decoder for the codec",
            AndroidVideo.videoDecoder(codecs(), track(mime = TrackFormat.MIMETYPE_VIDEO_HEVC)),
        )
    }

    /**
     * Spec `photo-library` › Supported videos › Size off the decoder's alignment: the Frameo's H.264 decoder declares an
     * alignment of 8 × 8 and rejects 1066 × 800 in `findDecoderForFormat`, but decodes it.
     */
    @Test
    fun `A size off the decoder's alignment counts rounded up`() {
        avcDecoder(alignment = "8x8", sizes = "176x144-1920x1088")
        assertNull(
            "the lookup alone rejects it",
            codecs().findDecoderForFormat(TrackFormat.createVideoFormat(TrackFormat.MIMETYPE_VIDEO_AVC, 1066, 800)),
        )
        val unaligned = track(width = 1066, height = 800)
        assertEquals("test.avc.decoder", AndroidVideo.videoDecoder(codecs(), unaligned))
        assertEquals(
            "the track keeps its size",
            1066 to 800,
            unaligned.getInteger(TrackFormat.KEY_WIDTH) to unaligned.getInteger(TrackFormat.KEY_HEIGHT),
        )
        assertEquals(
            "with a profile the size is checked rounded up",
            "test.avc.decoder",
            AndroidVideo.videoDecoder(
                codecs(),
                track(width = 1066, height = 800).apply { setByteBuffer("csd-0", ByteBuffer.wrap(sps(100, 31))) },
            ),
        )
        assertEquals(
            "an aligned size as before",
            "test.avc.decoder",
            AndroidVideo.videoDecoder(codecs(), track(width = 1072, height = 800)),
        )
        assertNull("rounded up over the decoder's size", AndroidVideo.videoDecoder(codecs(), track(width = 1914, height = 1090)))
        assertNull("over the decoder's rates", AndroidVideo.videoDecoder(codecs(), track(width = 1066, height = 800, frameRate = 120)))
        assertNull(
            "no decoder for the codec",
            AndroidVideo.videoDecoder(codecs(), track(mime = TrackFormat.MIMETYPE_VIDEO_HEVC, width = 1066)),
        )
        val clip = mp4("unaligned.mp4")
        val metadata =
            clipMetadata(rotation = 0) +
                mapOf(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH to "1066", MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT to "800")
        script(clip, track(width = 1066, height = 800), metadata)
        assertEquals(1066 to 800, engine.probe(clip).let { it.width to it.height })
    }

    @Test
    fun `Sizes are rounded up to the alignment`() {
        assertEquals(1072, AndroidVideo.aligned(1066, 8))
        assertEquals(1072, AndroidVideo.aligned(1072, 8))
        assertEquals(1088, AndroidVideo.aligned(1080, 16))
        assertEquals(1066, AndroidVideo.aligned(1066, 2))
        assertEquals(1067, AndroidVideo.aligned(1067, 1))
        assertEquals(1067, AndroidVideo.aligned(1067, 0))
    }

    /** Spec `photo-library` › Metadata of videos › Portrait clip and Clip with a location. */
    @Test
    fun `A portrait clip is probed with its rotated size, length, date and location`() {
        avcDecoder()
        val clip = mp4("clip.mp4")
        script(clip, track(), clipMetadata())
        assertEquals(
            MediaInfo(
                MediaFormat.MP4,
                1080,
                1920,
                Instant.parse("2024-06-01T10:15:30Z"),
                GeoPoint(43.3188, 11.3308),
                durationMs = 12_500,
                rotation = 90,
            ),
            engine.probe(clip),
        )
        val landscape = mp4("landscape.mp4")
        script(landscape, track(), clipMetadata(rotation = 180) - MediaMetadataRetriever.METADATA_KEY_DATE)
        val info = engine.probe(landscape)
        assertEquals(1920 to 1080, info.width to info.height)
        assertEquals(180, info.rotation)
        val negative = mp4("negative.mp4")
        script(negative, track(), clipMetadata(rotation = -90))
        assertEquals("stored as 0 to 270", 270, engine.probe(negative).rotation)
        assertNull("the core takes the file date", info.takenAt)
    }

    /** Spec `photo-library` › Supported videos: audio only or no length is corrupt, no decoder unsupported. */
    @Test
    fun `A clip without a video track or a length is corrupt, one without a decoder unsupported`() {
        avcDecoder()
        val audio = mp4("audio.mp4")
        script(
            audio,
            null,
            clipMetadata() - MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH - MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
        )
        assertEquals(SkipReason.CORRUPT, skipReason { engine.probe(audio) })
        val endless = mp4("endless.mp4")
        script(endless, track(), clipMetadata() - MediaMetadataRetriever.METADATA_KEY_DURATION)
        assertEquals(SkipReason.CORRUPT, skipReason { engine.probe(endless) })
        val hevc = mp4("hevc.mp4")
        script(hevc, track(mime = TrackFormat.MIMETYPE_VIDEO_HEVC), clipMetadata())
        assertEquals(SkipReason.UNSUPPORTED, skipReason { engine.probe(hevc) })
        val broken = mp4("broken.mp4")
        ShadowMediaMetadataRetriever.addException(DataSource.toDataSource(broken.path), IllegalArgumentException("no extractor"))
        assertEquals(SkipReason.CORRUPT, skipReason { engine.probe(broken) })
    }

    @Test
    fun `Dates and locations of the container`() {
        assertEquals(Instant.parse("2024-06-01T10:15:30.250Z"), AndroidVideo.parseDate("20240601T101530.250Z"))
        assertEquals(Instant.parse("2024-06-01T10:15:30Z"), AndroidVideo.parseDate("20240601T101530Z"))
        assertNull("a camera without a set clock", AndroidVideo.parseDate("19040101T000000.000Z"))
        assertNull(AndroidVideo.parseDate("20240230T101530.000Z"))
        assertNull(AndroidVideo.parseDate("2024"))
        assertNull(AndroidVideo.parseDate(null))
        assertEquals(GeoPoint(-22.9, -43.2), AndroidVideo.parseLocation("-22.9000-043.2000+012.000/"))
        assertNull("no fix", AndroidVideo.parseLocation("+00.0000+000.0000/"))
        assertNull(AndroidVideo.parseLocation("somewhere"))
    }

    /** A frame of 200×100: red on the left half, blue on the right; [mark] fills the left half instead. */
    private fun frame(mark: Int = Color.RED): Bitmap =
        Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply {
            val canvas = Canvas(this)
            canvas.drawRect(0f, 0f, 100f, 100f, Paint().apply { color = mark })
            canvas.drawRect(100f, 0f, 200f, 100f, Paint().apply { color = Color.BLUE })
        }

    /** Design decision 3: the first frame for DISPLAY, the one at one second for PREVIEW, with the region of a photo. */
    @Test
    fun `The poster is the first or the preview frame, cut to the region`() {
        val clip = mp4("clip.mp4")
        script(clip, track(), clipMetadata(rotation = 0))
        ShadowMediaMetadataRetriever.addFrame(DataSource.toDataSource(clip.path), 0, frame(Color.RED))
        ShadowMediaMetadataRetriever.addFrame(DataSource.toDataSource(clip.path), 1_000_000, frame(Color.GREEN))

        fun near(
            p: Int,
            color: Int,
        ) = Math.abs(Color.red(p) - Color.red(color)) < 60 &&
            Math.abs(Color.green(p) - Color.green(color)) < 60 &&
            Math.abs(Color.blue(p) - Color.blue(color)) < 60

        val first = File(tmp.root, "first.jpg")
        engine.render(clip, first, 100, 50, frame = PosterFrame.FIRST)
        val f = BitmapFactory.decodeFile(first.path)
        assertEquals(100 to 50, f.width to f.height)
        assertTrue("left red, was ${Integer.toHexString(f.getPixel(20, 25))}", near(f.getPixel(20, 25), Color.RED))
        assertTrue("right blue, was ${Integer.toHexString(f.getPixel(80, 25))}", near(f.getPixel(80, 25), Color.BLUE))

        val preview = File(tmp.root, "preview.jpg")
        engine.render(clip, preview, 100, 100, Region(0.0, 0.0, 0.5, 1.0), frame = PosterFrame.PREVIEW)
        val p = BitmapFactory.decodeFile(preview.path)
        assertEquals(100 to 100, p.width to p.height)
        assertTrue("all green, was ${Integer.toHexString(p.getPixel(90, 50))}", near(p.getPixel(90, 50), Color.GREEN))
        assertTrue("all green, was ${Integer.toHexString(p.getPixel(10, 50))}", near(p.getPixel(10, 50), Color.GREEN))

        val missing = mp4("missing.mp4")
        script(missing, track(), clipMetadata())
        assertEquals("no frame", SkipReason.CORRUPT, skipReason { engine.render(missing, File(tmp.root, "m.jpg"), 10, 10) })
    }

    /** Design decision 7 of `rotate-photos`: the poster of a turned video is turned, its region in the turned picture. */
    @Test
    fun `The poster of a turned video is turned and cut in the turned picture`() {
        val clip = mp4("turned.mp4")
        script(clip, track(), clipMetadata(rotation = 0))
        ShadowMediaMetadataRetriever.addFrame(DataSource.toDataSource(clip.path), 0, frame(Color.RED))

        fun near(
            p: Int,
            color: Int,
        ) = Math.abs(Color.red(p) - Color.red(color)) < 60 &&
            Math.abs(Color.green(p) - Color.green(color)) < 60 &&
            Math.abs(Color.blue(p) - Color.blue(color)) < 60

        // Red left, blue right, turned a quarter clockwise: red on top, blue below.
        val whole = File(tmp.root, "whole.jpg")
        engine.render(clip, whole, 50, 100, frame = PosterFrame.FIRST, turn = 90)
        val w = BitmapFactory.decodeFile(whole.path)
        assertEquals(50 to 100, w.width to w.height)
        assertTrue("top red, was ${Integer.toHexString(w.getPixel(25, 20))}", near(w.getPixel(25, 20), Color.RED))
        assertTrue("bottom blue, was ${Integer.toHexString(w.getPixel(25, 80))}", near(w.getPixel(25, 80), Color.BLUE))

        // The lower half of the turned picture is the blue half of the frame.
        val lower = File(tmp.root, "lower.jpg")
        engine.render(clip, lower, 50, 50, Region(0.0, 0.5, 1.0, 0.5), frame = PosterFrame.FIRST, turn = 90)
        val l = BitmapFactory.decodeFile(lower.path)
        for ((x, y) in listOf(5 to 5, 45 to 5, 5 to 45, 45 to 45, 25 to 25)) {
            assertTrue("blue at $x,$y, was ${Integer.toHexString(l.getPixel(x, y))}", near(l.getPixel(x, y), Color.BLUE))
        }

        // Upside down, blue is on the left.
        val upsideDown = File(tmp.root, "upside.jpg")
        engine.render(clip, upsideDown, 100, 50, frame = PosterFrame.FIRST, turn = 180)
        val u = BitmapFactory.decodeFile(upsideDown.path)
        assertTrue("left blue, was ${Integer.toHexString(u.getPixel(20, 25))}", near(u.getPixel(20, 25), Color.BLUE))
        assertTrue("right red, was ${Integer.toHexString(u.getPixel(80, 25))}", near(u.getPixel(80, 25), Color.RED))
    }

    /** A decoder named [name] for [mime] up to 1920 × 1088, software only from API 29 if [softwareOnly]. */
    private fun decoder(
        name: String,
        mime: String,
        softwareOnly: Boolean = false,
    ) {
        val capabilities =
            TrackFormat().apply {
                setString(TrackFormat.KEY_MIME, mime)
                setString("frame-rate-range", "1-60")
                setString("size-range", "64x64-1920x1088")
            }
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder
                .newBuilder()
                .setName(name)
                .setIsEncoder(false)
                .setIsSoftwareOnly(softwareOnly)
                .setCapabilities(
                    MediaCodecInfoBuilder.CodecCapabilitiesBuilder
                        .newBuilder()
                        .setMediaFormat(capabilities)
                        .setIsEncoder(false)
                        .setProfileLevels(
                            if (mime == TrackFormat.MIMETYPE_VIDEO_HEVC) {
                                arrayOf(level(CodecProfileLevel.HEVCProfileMain, CodecProfileLevel.HEVCMainTierLevel41))
                            } else {
                                arrayOf(level(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCLevel42))
                            },
                        ).setColorFormats(intArrayOf(0x7F420888))
                        .build(),
                ).build(),
        )
    }

    private fun hevc(
        width: Int = 1920,
        height: Int = 1080,
    ) = track(mime = TrackFormat.MIMETYPE_VIDEO_HEVC, width = width, height = height)

    /** Spec `photo-library` › Video headers that Android 5 cannot read. */
    @Test
    fun `Parameter sets longer than Android 5's buffer are unsupported there, before the extractor reads them`() {
        decoder("OMX.test.hevc", TrackFormat.MIMETYPE_VIDEO_HEVC)
        val clip = File(tmp.root, "clip-hevc.mov").apply { writeBytes(File("../core/src/test/resources/video/clip-hevc.mov").readBytes()) }
        // Not scripted: on Android 5 the answer comes before the retriever and the extractor see the file.
        for (sdk in 21..22) assertEquals(SkipReason.UNSUPPORTED, skipReason { AndroidMediaEngine(sdkInt = sdk).probe(clip) })
        script(clip, hevc(), clipMetadata())
        for (sdk in listOf(23, 28)) assertEquals(12_500L, AndroidMediaEngine(sdkInt = sdk).probe(clip).durationMs)
    }

    /** Spec `photo-library` › HEVC only with a hardware decoder › Only a software decoder for HEVC. */
    @Test
    fun `HEVC with only a software decoder is unsupported`() {
        decoder("OMX.google.hevc.decoder", TrackFormat.MIMETYPE_VIDEO_HEVC)
        assertNull(AndroidVideo.videoDecoder(codecs(), hevc(width = 1024, height = 768)))
        val clip = mp4("hevc.mp4")
        script(clip, hevc(), clipMetadata())
        assertEquals(SkipReason.UNSUPPORTED, skipReason { engine.probe(clip) })
    }

    @Test
    fun `A vendor's software decoder for HEVC does not count either`() {
        for (name in listOf("OMX.Intel.sw_vd.h265", "c2.android.hevc.decoder", "OMX.vendor.sw.hevc", "OMX.vendor.soft.hevc")) {
            ShadowMediaCodecList.reset()
            decoder(name, TrackFormat.MIMETYPE_VIDEO_HEVC)
            assertNull(name, AndroidVideo.videoDecoder(codecs(), hevc()))
        }
    }

    /** Spec `photo-library` › HEVC only with a hardware decoder › Hardware decoder for HEVC. */
    @Test
    fun `HEVC with a hardware decoder plays`() {
        decoder("OMX.vendor.video.decoder.hevc", TrackFormat.MIMETYPE_VIDEO_HEVC)
        assertEquals("OMX.vendor.video.decoder.hevc", AndroidVideo.videoDecoder(codecs(), hevc()))
    }

    /** Spec `photo-library` › HEVC only with a hardware decoder › H.264 with a software decoder. */
    @Test
    fun `H264 with a software decoder plays`() {
        decoder("OMX.google.h264.decoder", TrackFormat.MIMETYPE_VIDEO_AVC)
        assertEquals("OMX.google.h264.decoder", AndroidVideo.videoDecoder(codecs(), track(width = 1280, height = 720)))
    }

    /** From API 29 the codec says itself whether it decodes in software only. */
    @Test
    @Config(sdk = [29])
    fun `From API 29 a decoder marked software only does not count for HEVC`() {
        decoder("c2.vendor.hevc.decoder", TrackFormat.MIMETYPE_VIDEO_HEVC, softwareOnly = true)
        assertNull(AndroidVideo.videoDecoder(codecs(), hevc()))
        ShadowMediaCodecList.reset()
        decoder("c2.vendor.hevc.decoder", TrackFormat.MIMETYPE_VIDEO_HEVC)
        assertEquals("c2.vendor.hevc.decoder", AndroidVideo.videoDecoder(codecs(), hevc()))
    }
}
