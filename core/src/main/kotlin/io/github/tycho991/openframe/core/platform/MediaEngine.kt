package io.github.tycho991.openframe.core.platform

import io.github.tycho991.openframe.core.readFully
import kotlinx.serialization.Serializable
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.time.Instant

/** Whether an item of the library is a still image or a video (design decision 1 of `video-support`). */
@Serializable
enum class MediaType {
    PHOTO,
    VIDEO,
}

/**
 * A format the library knows, told by the content ([MediaFormats.detect]): the image formats, and the containers of
 * videos, whose codec only a probe tells (design decision 2 of `video-support`).
 */
enum class MediaFormat(
    /** The extension an uploaded file without one gets. */
    val extension: String,
    val kind: MediaType,
    val mimeType: String,
) {
    JPEG("jpg", MediaType.PHOTO, "image/jpeg"),
    PNG("png", MediaType.PHOTO, "image/png"),
    WEBP("webp", MediaType.PHOTO, "image/webp"),
    GIF("gif", MediaType.PHOTO, "image/gif"),
    HEIF("heic", MediaType.PHOTO, "image/heic"),
    MP4("mp4", MediaType.VIDEO, "video/mp4"),
    QUICKTIME("mov", MediaType.VIDEO, "video/quicktime"),
    THREE_GPP("3gp", MediaType.VIDEO, "video/3gpp"),
    WEBM("webm", MediaType.VIDEO, "video/webm"),
    ;

    val isVideo: Boolean get() = kind == MediaType.VIDEO
}

/**
 * What a probe found: for a photo its dimensions after EXIF rotation, and capture date and GPS position from EXIF, if
 * present; for a video its dimensions after the stored rotation, its creation time and location, and its length.
 */
data class MediaInfo(
    val format: MediaFormat,
    val width: Int,
    val height: Int,
    val takenAt: Instant?,
    val gps: GeoPoint? = null,
    /** The length of a video in milliseconds, `null` for a photo. */
    val durationMs: Long? = null,
    /**
     * The rotation stored in a video, clockwise in degrees: 0, 90, 180 or 270 ([normalizedRotation]). [width] and
     * [height] already include it; the display needs it to turn the playing video where the platform does not. 0 for a
     * photo, whose EXIF orientation the rendering applies.
     */
    val rotation: Int = 0,
) {
    val mediaType: MediaType get() = format.kind

    companion object {
        /** [degrees] as the container stores it (also negative, or not a multiple of 90) as 0, 90, 180 or 270. */
        fun normalizedRotation(degrees: Int): Int {
            val quarter = Math.round(degrees / 90.0).toInt() % 4
            return (quarter + 4) % 4 * 90
        }
    }
}

/**
 * Which frame of a video [MediaEngine.render] renders (design decision 3 of `video-support`); ignored for a photo.
 */
enum class PosterFrame {
    /** The first frame, for the display size: the poster hands over to the playing video without a jump. */
    FIRST,

    /** The frame at one second, or at half the length below two seconds, for the thumbnail and the full size. */
    PREVIEW,
    ;

    companion object {
        /** Where [PREVIEW] is taken in a video of [durationMs], in milliseconds. */
        fun previewAtMs(durationMs: Long): Long = if (durationMs < 2_000) durationMs / 2 else 1_000
    }
}

/** What [MediaEngine.readMetadata] reads from EXIF without decoding the image. */
data class ImageMetadata(
    val gps: GeoPoint?,
) {
    companion object {
        val NONE = ImageMetadata(gps = null)
    }
}

/** A position in degrees, north and east positive. */
@Serializable
data class GeoPoint(
    val lat: Double,
    val lon: Double,
) {
    companion object {
        /**
         * The position of a photo's EXIF data, or `null` if it does not count (spec `photo-library`, "Valid GPS
         * position"): outside ±90°/±180°, or 0/0, which cameras without a fix write. Every engine goes through this.
         */
        fun fromExif(
            lat: Double,
            lon: Double,
        ): GeoPoint? {
            if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            if (lat == 0.0 && lon == 0.0) return null
            return GeoPoint(lat, lon)
        }
    }
}

/**
 * Why a file with an image or video extension cannot be accepted. Reasons that are not [legacy] are stored as [CORRUPT] with
 * a detail, so that an older build still reads the index (see `SkippedFile`).
 */
enum class SkipReason(
    val apiName: String,
    val legacy: Boolean = false,
    /**
     * A file skipped for this reason is checked once more after an update of the app, because the reason depends on the
     * decoders and the checks of the app, not on the file alone (spec `photo-library` › Skipped files after an update).
     */
    val recheckedAfterUpdate: Boolean = false,
) {
    /** Format cannot be decoded on this device, for example HEIC before API 28, or a video no decoder plays. */
    UNSUPPORTED("unsupported", legacy = true, recheckedAfterUpdate = true),

    /** File damaged, not an image, or a video without a video track or without a length. */
    CORRUPT("corrupt", legacy = true),

    /**
     * Over [MediaEngine.MAX_PIXELS] or with an aspect ratio over [MediaEngine.MAX_ASPECT]:1, too big for the heap, or a
     * video over [MediaEngine.MAX_VIDEO_BYTES].
     */
    TOO_LARGE("too_large"),

    /** The decoder process died or hung on the file (spec `photo-library`, "Skipped after a decoder crash"). */
    CRASHED("crashed", recheckedAfterUpdate = true),
    ;

    companion object {
        fun ofApiName(name: String): SkipReason? = entries.firstOrNull { it.apiName == name }
    }
}

class ImageException(
    val reason: SkipReason,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * The decoder could not be started, so the file says nothing about itself: scan, sync and backfill record nothing
 * for it and check it at their next run, and an upload answers 503 `decoder_unavailable`.
 */
class DecoderUnavailableException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Image and video operations of the platform. In :android through `BitmapFactory` and the media framework, in tests as
 * a JVM fake. All methods block,
 * and they are called from several threads at once: the render worker, scans, syncs, the metadata backfill and
 * uploads.
 *
 * Only [ImageException] and [IOException] (among them [DecoderUnavailableException]) are thrown. An image over [MAX_PIXELS] pixels or with an aspect
 * ratio over [MAX_ASPECT]:1 is rejected as [SkipReason.TOO_LARGE] after reading its bounds (spec `photo-library`,
 * "Image size limits"); so is one whose probe runs out of memory, while running out of memory in [render] fails that
 * rendering as [SkipReason.CORRUPT].
 */
interface MediaEngine {
    /**
     * Reads format, dimensions and capture date and checks by a probe decode of at most about [PROBE_PIXELS] that
     * the file is decodable. For a video it reads dimensions after rotation, creation time, location and length, and
     * checks that a decoder of the device plays its video track ([SkipReason.UNSUPPORTED] if none does,
     * [SkipReason.CORRUPT] without a video track or a length). Throws [ImageException].
     */
    fun probe(file: File): MediaInfo

    /**
     * Reads the metadata of [file] from its EXIF data only, without a probe decode, for photos already in the index
     * (spec "Metadata of photos already in the index"). A file without readable EXIF data gives [ImageMetadata.NONE].
     */
    fun readMetadata(file: File): ImageMetadata

    /**
     * Whether this device can decode [format] at all, such as HEIC only from Android 9. Answered without the decoder and
     * without a file, so that a download can end after the first bytes of a file (spec `remote-sources`, "Undecodable
     * formats are not downloaded"). True for every video container, whose header does not tell the codec. Never throws.
     */
    fun canDecode(format: MediaFormat): Boolean = true

    /**
     * Renders [region] of [source], EXIF-rotated and in rotated coordinates, to exactly [width]×[height]
     * pixels as JPEG with quality [quality] to [target]. The caller determines the aspect ratio. For a video it renders
     * its [frame], rotated as stored; for a photo [frame] is ignored. After that the picture is turned clockwise by
     * [turn] degrees (0, 90, 180, 270), the item's own rotation, and [region], [width] and [height] are in the turned
     * picture (design decision 7 of `rotate-photos`).
     */
    fun render(
        source: File,
        target: File,
        width: Int,
        height: Int,
        region: Region = Region.FULL,
        quality: Int = JPEG_QUALITY,
        frame: PosterFrame = PosterFrame.FIRST,
        turn: Int = 0,
    )

    companion object {
        const val JPEG_QUALITY = 85

        /** 100 megapixels: a 48 MP photo passes, a 200 MP one does not. */
        const val MAX_PIXELS = 100_000_000L
        const val MAX_ASPECT = 32

        /**
         * The largest video file the library takes (design decision 8 of `video-support`): 1 GiB, also in
         * `api/fixtures/limits.json`. The length of a video is not limited.
         */
        const val MAX_VIDEO_BYTES = 1L shl 30

        /** About what a probe decodes at most. */
        const val PROBE_PIXELS = 1_000_000L

        /** Throws [SkipReason.TOO_LARGE] for an image of [width]×[height] over the limits. */
        fun checkLimits(
            width: Int,
            height: Int,
        ) {
            val long = maxOf(width, height).toLong()
            val short = minOf(width, height).toLong()
            if (width.toLong() * height > MAX_PIXELS) {
                throw ImageException(SkipReason.TOO_LARGE, "$width×$height is over ${MAX_PIXELS / 1_000_000} megapixels")
            }
            if (long > short * MAX_ASPECT) throw ImageException(SkipReason.TOO_LARGE, "$width×$height is over $MAX_ASPECT:1")
        }
    }
}

/** Recognizes image and video formats by their first bytes, independent of the file extension. */
object MediaFormats {
    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif")
    val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mov", "3gp", "webm")

    /** The extensions of the files the library looks at. */
    val EXTENSIONS = IMAGE_EXTENSIONS + VIDEO_EXTENSIONS

    /** How many first bytes [detect] needs at most. */
    const val HEADER_BYTES = 32

    private val HEIF_BRANDS = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1", "heif")
    private val MP4_BRANDS =
        setOf("isom", "mp41", "mp42", "mp71", "avc1", "M4V ", "M4VH", "M4VP", "MSNV", "XAVC", "dash") + (2..9).map { "iso$it" }

    /** Major brands of files that are no video although they name a brand of MP4 as compatible: audio, AVIF, Canon raw. */
    private val NO_MP4_BRANDS = setOf("M4A ", "M4B ", "M4P ", "avif", "avis", "crx ")
    private const val QUICKTIME_BRAND = "qt  "

    private fun extensionOf(name: String) = name.substringAfterLast('.', "").lowercase()

    /** Whether the library looks at a file of this name: one with an image or video extension. */
    fun hasMediaExtension(name: String) = extensionOf(name) in EXTENSIONS

    /** Whether [name] has a video extension, before its content is known, as for a listed file of a source. */
    fun hasVideoExtension(name: String) = extensionOf(name) in VIDEO_EXTENSIONS

    fun detect(header: ByteArray): MediaFormat? {
        fun at(
            i: Int,
            vararg bytes: Int,
        ) = header.size >= i + bytes.size && bytes.indices.all { header[i + it].toInt() and 0xff == bytes[it] }

        fun ascii(
            i: Int,
            s: String,
        ) = at(i, *s.map { it.code }.toIntArray())
        return when {
            at(0, 0xFF, 0xD8, 0xFF) -> MediaFormat.JPEG
            at(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> MediaFormat.PNG
            ascii(0, "GIF87a") || ascii(0, "GIF89a") -> MediaFormat.GIF
            ascii(0, "RIFF") && ascii(8, "WEBP") -> MediaFormat.WEBP
            ascii(4, "ftyp") && header.size >= 12 -> isoFormat(header)
            at(0, 0x1A, 0x45, 0xDF, 0xA3) -> if (ebmlDocType(header) == "webm") MediaFormat.WEBM else null
            else -> null
        }
    }

    /**
     * The format of an ISO base media file by the major brand of its `ftyp` box, for an unknown one by the compatible
     * brands within [header] (design decision 4 of `core-review-fixes-2`). They follow the major brand and its version.
     */
    private fun isoFormat(header: ByteArray): MediaFormat? {
        fun brand(i: Int) = String(header, i, 4, Charsets.US_ASCII)

        val brand = brand(8)
        val box = (0 until 4).fold(0L) { size, i -> (size shl 8) or (header[i].toLong() and 0xff) }
        val end = minOf(box, header.size.toLong(), HEADER_BYTES.toLong()).toInt()
        return when {
            brand in HEIF_BRANDS -> MediaFormat.HEIF
            brand == QUICKTIME_BRAND -> MediaFormat.QUICKTIME
            brand.startsWith("3gp") || brand.startsWith("3g2") -> MediaFormat.THREE_GPP
            brand in MP4_BRANDS -> MediaFormat.MP4
            brand in NO_MP4_BRANDS -> null
            (16..end - 4 step 4).any { brand(it) in MP4_BRANDS } -> MediaFormat.MP4
            else -> null
        }
    }

    /**
     * The `DocType` of the EBML header at the start of [header], `null` if it is not within these bytes. Elements are an
     * ID and a size, each a variable-length integer; the header's children are read one after the other.
     */
    private fun ebmlDocType(header: ByteArray): String? {
        /** The length of the variable-length integer whose first byte is [first], 1 to 8; 0 for an invalid one. */
        fun length(first: Int): Int = if (first == 0) 0 else Integer.numberOfLeadingZeros(first) - 23

        fun unsigned(i: Int) = header[i].toInt() and 0xff
        var i = 4
        if (i >= header.size) return null
        val sizeLength = length(unsigned(i))
        if (sizeLength == 0) return null
        i += sizeLength
        while (i < header.size) {
            val idLength = length(unsigned(i))
            if (idLength == 0 || idLength > 4 || i + idLength >= header.size) return null
            var id = 0
            for (k in 0 until idLength) id = (id shl 8) or unsigned(i + k)
            i += idLength
            val lengthOfSize = length(unsigned(i))
            if (lengthOfSize == 0 || i + lengthOfSize > header.size) return null
            var size = (unsigned(i) and (0xff shr lengthOfSize)).toLong()
            for (k in 1 until lengthOfSize) size = (size shl 8) or unsigned(i + k).toLong()
            i += lengthOfSize
            if (size < 0 || i + size > header.size) return null
            if (id == EBML_DOCTYPE) return String(header, i, size.toInt(), Charsets.US_ASCII).trimEnd('\u0000')
            i += size.toInt()
        }
        return null
    }

    private const val EBML_DOCTYPE = 0x4282

    fun detect(file: File): MediaFormat? =
        file.inputStream().use { input ->
            val header = ByteArray(HEADER_BYTES)
            val n = input.readFully(header)
            detect(header.copyOf(n))
        }

    /** The frame headers (SOF) of progressive JPEGs: Huffman and arithmetic, each also differential. */
    private val PROGRESSIVE_SOF = setOf(0xC2, 0xC6, 0xCA, 0xCE)

    /** All frame headers; `C4` (DHT), `C8` (JPG) and `CC` (DAC) share the range but are none. */
    private val SOF = (0xC0..0xCF).toSet() - setOf(0xC4, 0xC8, 0xCC)

    /**
     * Whether [file] is a progressive JPEG: reads the marker segments up to the first frame header, not the image data.
     * `false` for anything else, a damaged file included.
     */
    fun isProgressiveJpeg(file: File): Boolean =
        DataInputStream(BufferedInputStream(file.inputStream())).use { input ->
            try {
                progressiveFrame(input)
            } catch (e: EOFException) {
                false
            }
        }

    private fun progressiveFrame(input: DataInputStream): Boolean {
        if (input.readUnsignedShort() != 0xFFD8) return false
        while (true) {
            if (input.readUnsignedByte() != 0xFF) return false
            var marker = input.readUnsignedByte()
            while (marker == 0xFF) marker = input.readUnsignedByte()
            when {
                marker in SOF -> return marker in PROGRESSIVE_SOF

                // Start of scan or end of image before a frame header.
                marker == 0xDA || marker == 0xD9 -> return false

                // Markers without a length.
                marker == 0x01 || marker in 0xD0..0xD7 -> continue
            }
            var left = input.readUnsignedShort() - 2
            while (left > 0) {
                val skipped = input.skipBytes(left)
                if (skipped <= 0) return false
                left -= skipped
            }
        }
    }
}
