package io.github.tycho991.openframe.core.testing

import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import com.drew.metadata.exif.ExifSubIFDDirectory
import com.drew.metadata.exif.GpsDirectory
import io.github.tycho991.openframe.core.platform.ExifOrientation
import io.github.tycho991.openframe.core.platform.GeoPoint
import io.github.tycho991.openframe.core.platform.ImageException
import io.github.tycho991.openframe.core.platform.ImageMetadata
import io.github.tycho991.openframe.core.platform.MediaEngine
import io.github.tycho991.openframe.core.platform.MediaFormat
import io.github.tycho991.openframe.core.platform.MediaFormats
import io.github.tycho991.openframe.core.platform.MediaInfo
import io.github.tycho991.openframe.core.platform.PosterFrame
import io.github.tycho991.openframe.core.platform.Region
import io.github.tycho991.openframe.core.platform.SkipReason
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.File
import java.time.ZoneOffset
import java.util.Collections
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.roundToInt

/**
 * [MediaEngine] on the JVM with ImageIO (WebP through TwelveMonkeys) and
 * metadata-extractor. Counts how often files are opened and decoded.
 *
 * Videos (design decision 10 of `video-support`): [VideoFiles] reads their facts without decoding, a video "plays" if its
 * codec is in [playableCodecs], and its poster is a flat grey JPEG of the requested size, since the JVM decodes no video
 * and the tests need only the geometry.
 */
class JvmMediaEngine(
    private val supportsHeic: Boolean = false,
    playableCodecs: Set<String> = VideoFiles.CODECS,
) : MediaEngine {
    /** The video codecs a decoder of this "device" plays (names as in [VideoFacts.codec]); others are unsupported. */
    @Volatile var playableCodecs: Set<String> = playableCodecs

    /** The poster frame of every render, in order; a photo's render records one as well. */
    val frames: MutableList<PosterFrame> = Collections.synchronizedList(mutableListOf())

    val probes = AtomicInteger()
    val renders = AtomicInteger()
    val metadataReads = AtomicInteger()

    /** Every decode of image data, by a probe or a render. */
    val decodes = AtomicInteger()

    /** The region of every render, in order. */
    val regions: MutableList<Region> = Collections.synchronizedList(mutableListOf())

    /** The own rotation of every render, in order. */
    val turns: MutableList<Int> = Collections.synchronizedList(mutableListOf())

    /** What a probe or a render of a file throws instead of decoding it, for example an [OutOfMemoryError]. */
    @Volatile var probeFailure: (File) -> Throwable? = { null }

    @Volatile var renderFailure: (File) -> Throwable? = { null }

    @Volatile var metadataFailure: (File) -> Throwable? = { null }

    /** The capture date a probe reports instead of the file's own, as a device's EXIF parser may; `null` for its own. */
    @Volatile var takenAtOverride: ((File) -> java.time.Instant?)? = null

    /** What [canDecode] says for HEIF: by default whether this engine decodes HEIC at all. */
    @Volatile var canDecodeHeif: Boolean = supportsHeic

    override fun canDecode(format: MediaFormat): Boolean = format != MediaFormat.HEIF || canDecodeHeif

    override fun probe(file: File): MediaInfo {
        probes.incrementAndGet()
        probeFailure(file)?.let { throw it }
        val format = MediaFormats.detect(file) ?: throw ImageException(SkipReason.CORRUPT, "No known image format")
        if (format.isVideo) return probeVideo(file, format)
        if (format == MediaFormat.HEIF && !supportsHeic) throw ImageException(SkipReason.UNSUPPORTED, "HEIC not decodable")
        bounds(file)?.let { (w, h) -> MediaEngine.checkLimits(w, h) }
        val orientation = orientation(file)
        val image = decode(file)
        val swap = orientation in 5..8
        return MediaInfo(
            format = format,
            width = if (swap) image.height else image.width,
            height = if (swap) image.width else image.height,
            takenAt = takenAtOverride?.invoke(file) ?: takenAt(file),
            gps = gps(file),
        )
    }

    private fun probeVideo(
        file: File,
        format: MediaFormat,
    ): MediaInfo {
        val facts = VideoFiles.read(file, format)
        if (facts.codec !in playableCodecs) throw ImageException(SkipReason.UNSUPPORTED, "No decoder plays ${facts.codec}")
        return MediaInfo(
            format = format,
            width = facts.rotatedWidth,
            height = facts.rotatedHeight,
            takenAt = takenAtOverride?.invoke(file) ?: facts.createdAt,
            gps = facts.gps,
            durationMs = facts.durationMs,
            rotation = MediaInfo.normalizedRotation(facts.rotation),
        )
    }

    override fun readMetadata(file: File): ImageMetadata {
        metadataReads.incrementAndGet()
        metadataFailure(file)?.let { throw it }
        val format = runCatching { MediaFormats.detect(file) }.getOrNull()
        if (format != null && format.isVideo) {
            return runCatching { ImageMetadata(gps = VideoFiles.read(file, format).gps) }.getOrDefault(ImageMetadata.NONE)
        }
        return ImageMetadata(gps = gps(file))
    }

    override fun render(
        source: File,
        target: File,
        width: Int,
        height: Int,
        region: Region,
        quality: Int,
        frame: PosterFrame,
        turn: Int,
    ) {
        renders.incrementAndGet()
        regions += region
        frames += frame
        turns += turn
        renderFailure(source)?.let { throw it }
        val format = runCatching { MediaFormats.detect(source) }.getOrNull()
        if (format != null && format.isVideo) {
            // Damaged files fail here as on a device.
            VideoFiles.read(source, format)
            decodes.incrementAndGet()
            write(poster(width, height), target, quality)
            return
        }
        // The own rotation composes with the EXIF orientation, as on the device (design decision 7 of rotate-photos).
        val rotated = rotate(decode(source), ExifOrientation.turned(orientation(source), turn))
        val x = (region.x * rotated.width).roundToInt().coerceIn(0, rotated.width - 1)
        val y = (region.y * rotated.height).roundToInt().coerceIn(0, rotated.height - 1)
        val part =
            rotated.getSubimage(
                x,
                y,
                (region.width * rotated.width).roundToInt().coerceIn(1, rotated.width - x),
                (region.height * rotated.height).roundToInt().coerceIn(1, rotated.height - y),
            )
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(part, 0, 0, width, height, null)
            dispose()
        }
        write(out, target, quality)
    }

    /** The poster of a video: flat grey, of the requested size. */
    private fun poster(
        width: Int,
        height: Int,
    ): BufferedImage =
        BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply {
                color = java.awt.Color(POSTER_GREY, POSTER_GREY, POSTER_GREY)
                fillRect(0, 0, width, height)
                dispose()
            }
        }

    private fun write(
        out: BufferedImage,
        target: File,
        quality: Int,
    ) {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        target.parentFile.mkdirs()
        ImageIO.createImageOutputStream(target).use { stream ->
            writer.output = stream
            val param =
                writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = quality / 100f
                }
            writer.write(null, IIOImage(out, null, null), param)
            writer.dispose()
        }
    }

    /** Width and height from the header, without decoding, as `BitmapFactory` reads the bounds first. */
    private fun bounds(file: File): Pair<Int, Int>? =
        runCatching {
            ImageIO.createImageInputStream(file).use { input ->
                val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return null
                try {
                    reader.input = input
                    reader.getWidth(0) to reader.getHeight(0)
                } finally {
                    reader.dispose()
                }
            }
        }.getOrNull()

    private fun decode(file: File): BufferedImage =
        try {
            decodes.incrementAndGet()
            ImageIO.read(file) ?: throw ImageException(SkipReason.CORRUPT, "Not decodable")
        } catch (e: ImageException) {
            throw e
        } catch (e: Exception) {
            throw ImageException(SkipReason.CORRUPT, "Not decodable: ${e.message}", e)
        }

    private fun orientation(file: File): Int =
        runCatching {
            ImageMetadataReader
                .readMetadata(file)
                .getFirstDirectoryOfType(ExifIFD0Directory::class.java)
                ?.takeIf { it.containsTag(ExifIFD0Directory.TAG_ORIENTATION) }
                ?.getInt(ExifIFD0Directory.TAG_ORIENTATION)
        }.getOrNull() ?: 1

    private fun takenAt(file: File) =
        runCatching {
            ImageMetadataReader
                .readMetadata(file)
                .getFirstDirectoryOfType(ExifSubIFDDirectory::class.java)
                ?.getDateOriginal(TimeZone.getTimeZone(ZoneOffset.UTC))
                ?.toInstant()
        }.getOrNull()

    private fun gps(file: File): GeoPoint? =
        runCatching {
            ImageMetadataReader
                .readMetadata(file)
                .getFirstDirectoryOfType(GpsDirectory::class.java)
                ?.geoLocation
                ?.let { GeoPoint.fromExif(it.latitude, it.longitude) }
        }.getOrNull()

    private fun rotate(
        image: BufferedImage,
        orientation: Int,
    ): BufferedImage {
        if (orientation !in 2..8) return image
        val w = image.width.toDouble()
        val h = image.height.toDouble()
        val swap = orientation in 5..8
        val t = AffineTransform()
        when (orientation) {
            2 -> {
                t.translate(w, 0.0)
                t.scale(-1.0, 1.0)
            }

            3 -> {
                t.translate(w, h)
                t.rotate(Math.PI)
            }

            4 -> {
                t.translate(0.0, h)
                t.scale(1.0, -1.0)
            }

            5 -> {
                t.rotate(Math.PI / 2)
                t.scale(1.0, -1.0)
            }

            6 -> {
                t.translate(h, 0.0)
                t.rotate(Math.PI / 2)
            }

            7 -> {
                t.scale(-1.0, 1.0)
                t.translate(-h, 0.0)
                t.translate(0.0, w)
                t.rotate(3 * Math.PI / 2)
            }

            8 -> {
                t.translate(0.0, w)
                t.rotate(3 * Math.PI / 2)
            }
        }
        val out =
            BufferedImage(if (swap) image.height else image.width, if (swap) image.width else image.height, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            drawImage(image, t, null)
            dispose()
        }
        return out
    }

    companion object {
        /** The grey of every poster, so that a test can tell a poster from a photo. */
        const val POSTER_GREY = 0x80
    }
}
