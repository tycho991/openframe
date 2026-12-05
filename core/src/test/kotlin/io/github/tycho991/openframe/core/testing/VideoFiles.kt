package io.github.tycho991.openframe.core.testing

import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.Directory
import com.drew.metadata.mov.QuickTimeDirectory
import com.drew.metadata.mov.media.QuickTimeVideoDirectory
import com.drew.metadata.mov.metadata.QuickTimeMetadataDirectory
import com.drew.metadata.mp4.Mp4Directory
import com.drew.metadata.mp4.media.Mp4VideoDirectory
import io.github.tycho991.openframe.core.platform.GeoPoint
import io.github.tycho991.openframe.core.platform.ImageException
import io.github.tycho991.openframe.core.platform.MediaFormat
import io.github.tycho991.openframe.core.platform.SkipReason
import io.github.tycho991.openframe.core.readAtMost
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToLong

/** What [VideoFiles.read] finds in a video file. */
data class VideoFacts(
    /** Width and height as stored, before [rotation]. */
    val width: Int,
    val height: Int,
    /** The stored rotation, clockwise in degrees as Android reports it, from the video track's header (also negative). */
    val rotation: Int,
    val durationMs: Long,
    /** The video track's codec: `h264`, `hevc`, `mpeg4`, `h263`, `vp8`, `vp9`, `av1`, or its raw name if unknown. */
    val codec: String,
    val createdAt: Instant?,
    val gps: GeoPoint?,
) {
    /** Width and height after the rotation. */
    val rotatedWidth: Int get() = if (swapsAxes) height else width
    val rotatedHeight: Int get() = if (swapsAxes) width else height
    private val swapsAxes: Boolean get() = abs(rotation) % 180 == 90
}

/**
 * Reads the facts of a video on the JVM for [JvmMediaEngine] (design decision 10 of `video-support`): the structure and
 * the video track's codec of MP4, QuickTime and 3GP by walking their boxes, their metadata with metadata-extractor, and
 * WebM by walking its EBML elements up to the first cluster. Nothing is decoded. A file whose boxes run past its end, or
 * without a video track or a length, is [SkipReason.CORRUPT].
 */
object VideoFiles {
    /** Every codec [VideoFacts.codec] names. */
    val CODECS = setOf("h264", "hevc", "mpeg4", "h263", "vp8", "vp9", "av1")

    private val FOURCCS =
        mapOf(
            "avc1" to "h264",
            "avc3" to "h264",
            "hvc1" to "hevc",
            "hev1" to "hevc",
            "mp4v" to "mpeg4",
            "s263" to "h263",
            "h263" to "h263",
            "vp08" to "vp8",
            "vp09" to "vp9",
            "av01" to "av1",
        )

    private val CODEC_IDS = mapOf("V_VP8" to "vp8", "V_VP9" to "vp9", "V_AV1" to "av1")

    /** QuickTime's time 0, which files without a creation time hold. */
    private val QUICKTIME_EPOCH: Instant = Instant.parse("1904-01-01T00:00:00Z")

    fun read(
        file: File,
        format: MediaFormat,
    ): VideoFacts =
        try {
            if (format == MediaFormat.WEBM) readWebm(file) else readIso(file)
        } catch (e: ImageException) {
            throw e
        } catch (e: Exception) {
            throw corrupt("Not readable as a video: ${e.message}")
        }

    private fun corrupt(message: String) = ImageException(SkipReason.CORRUPT, message)

    // ISO base media files (MP4, QuickTime, 3GP).

    private class Box(
        val type: String,
        /** Where the payload starts and the box ends, in the bytes it was read from. */
        val start: Int,
        val end: Int,
    )

    private fun readIso(file: File): VideoFacts {
        val moov = moovOf(file)
        val tracks =
            children(moov, 0, moov.size)
                .filter { it.type == "trak" }
                .map { track(moov, it) }
        val videoTrack = tracks.firstOrNull { it.handler == "vide" }
        val codec = videoTrack?.codec ?: throw corrupt("No video track")
        val metadata = ImageMetadataReader.readMetadata(file)

        fun <T : Directory> dir(type: Class<T>): T? = metadata.getFirstDirectoryOfType(type)
        val mp4 = dir(Mp4Directory::class.java)
        val quickTime = dir(QuickTimeDirectory::class.java)
        val video: Directory =
            dir(Mp4VideoDirectory::class.java) ?: dir(QuickTimeVideoDirectory::class.java) ?: throw corrupt("No video track")
        val (widthTag, heightTag) =
            if (video is Mp4VideoDirectory) {
                Mp4VideoDirectory.TAG_WIDTH to Mp4VideoDirectory.TAG_HEIGHT
            } else {
                QuickTimeVideoDirectory.TAG_WIDTH to QuickTimeVideoDirectory.TAG_HEIGHT
            }
        val movie: Directory = mp4 ?: quickTime ?: throw corrupt("No movie header")
        val (durationTag, scaleTag, createdTag) =
            if (movie is Mp4Directory) {
                listOf(Mp4Directory.TAG_DURATION, Mp4Directory.TAG_TIME_SCALE, Mp4Directory.TAG_CREATION_TIME)
            } else {
                listOf(QuickTimeDirectory.TAG_DURATION, QuickTimeDirectory.TAG_TIME_SCALE, QuickTimeDirectory.TAG_CREATION_TIME)
            }
        val scale = movie.getLongObject(scaleTag) ?: 0L
        val duration = movie.getLongObject(durationTag) ?: 0L
        if (scale <= 0 || duration <= 0) throw corrupt("No length")
        val gps =
            if (mp4 != null && mp4.containsTag(Mp4Directory.TAG_LATITUDE)) {
                GeoPoint.fromExif(mp4.getDouble(Mp4Directory.TAG_LATITUDE), mp4.getDouble(Mp4Directory.TAG_LONGITUDE))
            } else {
                dir(QuickTimeMetadataDirectory::class.java)?.getString(QuickTimeMetadataDirectory.TAG_LOCATION_ISO6709)?.let(::iso6709)
            }
        return VideoFacts(
            width = video.getInt(widthTag),
            height = video.getInt(heightTag),
            // metadata-extractor counts the rotation the other way round; the matrix is read directly instead.
            rotation = videoTrack.rotation,
            durationMs = duration * 1000 / scale,
            codec = codec,
            createdAt = movie.getDate(createdTag)?.toInstant()?.takeIf { it.isAfter(QUICKTIME_EPOCH) },
            gps = gps,
        )
    }

    /** The bytes of the `moov` box, after checking that every top-level box ends within the file. */
    private fun moovOf(file: File): ByteArray =
        RandomAccessFile(file, "r").use { input ->
            val length = input.length()
            var position = 0L
            var moov: ByteArray? = null
            val header = ByteArray(16)
            while (position < length) {
                if (length - position < 8) throw corrupt("A box header is cut off")
                input.seek(position)
                input.readFully(header, 0, 8)
                var size = u32(header, 0)
                val type = String(header, 4, 4, Charsets.US_ASCII)
                var headerSize = 8
                if (size == 1L) {
                    input.readFully(header, 8, 8)
                    size = (u32(header, 8) shl 32) or u32(header, 12)
                    headerSize = 16
                } else if (size == 0L) {
                    size = length - position
                }
                if (size < headerSize || position + size > length) throw corrupt("The box $type runs past the end of the file")
                if (type == "moov") {
                    if (size > MAX_MOOV_BYTES) throw corrupt("The movie box is too large for this test engine")
                    moov = ByteArray((size - headerSize).toInt()).also { input.readFully(it) }
                }
                position += size
            }
            moov ?: throw corrupt("No movie box")
        }

    private class Track(
        val handler: String?,
        val codec: String?,
        /** Clockwise in degrees, from the track header's matrix. */
        val rotation: Int,
    )

    /** The handler type, the codec and the rotation of the track in [trak]. */
    private fun track(
        bytes: ByteArray,
        trak: Box,
    ): Track {
        val inTrak = children(bytes, trak.start, trak.end)
        val rotation = inTrak.firstOrNull { it.type == "tkhd" }?.let { rotationOf(bytes, it) } ?: 0
        val mdia = inTrak.firstOrNull { it.type == "mdia" } ?: return Track(null, null, rotation)
        val inMdia = children(bytes, mdia.start, mdia.end)
        val handler = inMdia.firstOrNull { it.type == "hdlr" }?.let { String(bytes, it.start + 8, 4, Charsets.US_ASCII) }
        val stsd =
            inMdia
                .firstOrNull { it.type == "minf" }
                ?.let { minf -> children(bytes, minf.start, minf.end).firstOrNull { it.type == "stbl" } }
                ?.let { stbl -> children(bytes, stbl.start, stbl.end).firstOrNull { it.type == "stsd" } }
        // Version and flags, the entry count, then the first entry's size and format.
        val fourcc = stsd?.takeIf { it.end - it.start >= 16 }?.let { String(bytes, it.start + 12, 4, Charsets.US_ASCII) }
        return Track(handler, fourcc?.let { FOURCCS[it] ?: it }, rotation)
    }

    /**
     * The rotation in the matrix of the track header [tkhd]: its first column (a, b) is where the picture's x axis
     * points on screen, with y downwards, so (0, 1) is a clockwise rotation by 90°, as Android reports it.
     */
    private fun rotationOf(
        bytes: ByteArray,
        tkhd: Box,
    ): Int {
        val version = bytes[tkhd.start].toInt()
        // Version and flags, times, track ID, reserved, duration (64-bit times in version 1), reserved, layer,
        // alternate group, volume, reserved.
        val matrix = tkhd.start + 4 + (if (version == 1) 32 else 20) + 8 + 8
        if (matrix + 8 > tkhd.end) return 0
        val a = u32(bytes, matrix).toInt()
        val b = u32(bytes, matrix + 4).toInt()
        return Math.toDegrees(Math.atan2(b.toDouble(), a.toDouble())).roundToLong().toInt()
    }

    private fun children(
        bytes: ByteArray,
        from: Int,
        to: Int,
    ): List<Box> {
        val boxes = ArrayList<Box>()
        var position = from
        while (position + 8 <= to) {
            val size = u32(bytes, position)
            val type = String(bytes, position + 4, 4, Charsets.US_ASCII)
            if (size < 8 || position + size > to) throw corrupt("The box $type runs past its parent")
            boxes += Box(type, position + 8, (position + size).toInt())
            position += size.toInt()
        }
        return boxes
    }

    private fun u32(
        bytes: ByteArray,
        at: Int,
    ): Long = (0 until 4).fold(0L) { value, i -> (value shl 8) or (bytes[at + i].toLong() and 0xff) }

    /** `+43.3188+011.3308/` and the like: latitude and longitude in degrees. */
    private fun iso6709(text: String): GeoPoint? {
        val match = Regex("""^([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""").find(text) ?: return null
        return GeoPoint.fromExif(match.groupValues[1].toDouble(), match.groupValues[2].toDouble())
    }

    private const val MAX_MOOV_BYTES = 16L * 1024 * 1024

    // WebM.

    private class Element(
        val id: Long,
        val start: Int,
        /** `-1` for an unknown size, which only the segment and clusters have here. */
        val end: Int,
    )

    private const val SEGMENT = 0x18538067L
    private const val INFO = 0x1549A966L
    private const val TIMECODE_SCALE = 0x2AD7B1L
    private const val DURATION = 0x4489L
    private const val TRACKS = 0x1654AE6BL
    private const val TRACK_ENTRY = 0xAEL
    private const val TRACK_TYPE = 0x83L
    private const val CODEC_ID = 0x86L
    private const val VIDEO = 0xE0L
    private const val PIXEL_WIDTH = 0xB0L
    private const val PIXEL_HEIGHT = 0xBAL
    private const val CLUSTER = 0x1F43B675L
    private const val WEBM_HEAD_BYTES = 1024 * 1024

    private fun readWebm(file: File): VideoFacts {
        val bytes = file.inputStream().use { it.readAtMost(WEBM_HEAD_BYTES) }
        val top = elements(bytes, 0, bytes.size)
        val segment = top.firstOrNull { it.id == SEGMENT } ?: throw corrupt("No segment")
        var scale = 1_000_000L
        var duration: Double? = null
        var video: Triple<Int, Int, String>? = null
        for (child in elements(bytes, segment.start, endOf(segment, bytes))) {
            when (child.id) {
                CLUSTER -> {
                    break
                }

                INFO -> {
                    for (e in elements(bytes, child.start, child.end)) {
                        if (e.id == TIMECODE_SCALE) scale = unsigned(bytes, e)
                        if (e.id == DURATION) duration = float(bytes, e)
                    }
                }

                TRACKS -> {
                    for (entry in elements(bytes, child.start, child.end).filter { it.id == TRACK_ENTRY }) {
                        val fields = elements(bytes, entry.start, entry.end)
                        if (fields.firstOrNull { it.id == TRACK_TYPE }?.let { unsigned(bytes, it) } != 1L) continue
                        val codecId =
                            fields.firstOrNull { it.id == CODEC_ID }?.let {
                                String(
                                    bytes,
                                    it.start,
                                    it.end - it.start,
                                    Charsets.US_ASCII,
                                )
                            }
                        val pixels = fields.firstOrNull { it.id == VIDEO }?.let { elements(bytes, it.start, it.end) }.orEmpty()
                        val width = pixels.firstOrNull { it.id == PIXEL_WIDTH }?.let { unsigned(bytes, it).toInt() } ?: 0
                        val height = pixels.firstOrNull { it.id == PIXEL_HEIGHT }?.let { unsigned(bytes, it).toInt() } ?: 0
                        if (video == null) video = Triple(width, height, codecId?.trimEnd('\u0000').let { CODEC_IDS[it] ?: it.orEmpty() })
                    }
                }
            }
        }
        val (width, height, codec) = video ?: throw corrupt("No video track")
        val ms = duration?.let { (it * scale / 1_000_000).roundToLong() } ?: 0L
        if (ms <= 0) throw corrupt("No length")
        return VideoFacts(width, height, 0, ms, codec, createdAt = null, gps = null)
    }

    private fun endOf(
        element: Element,
        bytes: ByteArray,
    ) = if (element.end < 0) bytes.size else element.end

    /** The elements from [from] to [to]; one cut off by the end of the bytes read ends the list, as clusters are. */
    private fun elements(
        bytes: ByteArray,
        from: Int,
        to: Int,
    ): List<Element> {
        val list = ArrayList<Element>()
        var position = from
        while (position < to) {
            val (id, idLength) = vint(bytes, position, keepMarker = true) ?: break
            val (size, sizeLength) = vint(bytes, position + idLength, keepMarker = false) ?: break
            val start = position + idLength + sizeLength
            val unknown = size == (1L shl (7 * sizeLength)) - 1
            if (unknown) {
                list += Element(id, start, -1)
                break
            }
            if (start + size > to) {
                if (id == CLUSTER || to == bytes.size) list += Element(id, start, -1)
                break
            }
            list += Element(id, start, (start + size).toInt())
            position = (start + size).toInt()
        }
        return list
    }

    /** A variable-length integer at [at] and its length; IDs keep their length marker. */
    private fun vint(
        bytes: ByteArray,
        at: Int,
        keepMarker: Boolean,
    ): Pair<Long, Int>? {
        if (at >= bytes.size) return null
        val first = bytes[at].toInt() and 0xff
        if (first == 0) return null
        val length = Integer.numberOfLeadingZeros(first) - 23
        if (at + length > bytes.size) return null
        var value = (if (keepMarker) first else first and (0xff shr length)).toLong()
        for (i in 1 until length) value = (value shl 8) or (bytes[at + i].toLong() and 0xff)
        return value to length
    }

    private fun unsigned(
        bytes: ByteArray,
        e: Element,
    ): Long = (e.start until e.end).fold(0L) { value, i -> (value shl 8) or (bytes[i].toLong() and 0xff) }

    private fun float(
        bytes: ByteArray,
        e: Element,
    ): Double {
        val bits = unsigned(bytes, e)
        return if (e.end - e.start ==
            4
        ) {
            java.lang.Float
                .intBitsToFloat(bits.toInt())
                .toDouble()
        } else {
            java.lang.Double.longBitsToDouble(bits)
        }
    }
}
