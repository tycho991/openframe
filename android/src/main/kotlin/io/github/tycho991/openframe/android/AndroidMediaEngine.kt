package io.github.tycho991.openframe.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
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
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * [MediaEngine] with `BitmapFactory`. Decodes in two passes: first only
 * the dimensions, then with `inSampleSize` as small as possible so that even photos
 * with 48 MP get through on devices with little heap. A section decodes only its region
 * with `BitmapRegionDecoder`. Rotation from the framework class `ExifInterface`, not
 * from AndroidX (minSdk 21). Videos go through [AndroidVideo]: their poster frame then takes the same way from the
 * region to the JPEG as a photo.
 */
class AndroidMediaEngine internal constructor(
    private val sdkInt: Int,
    /** Off in tests that check the pixels of the fallback: Robolectric's region decoder returns empty bitmaps. */
    private val regionDecoding: Boolean,
    private val video: AndroidVideo,
) : MediaEngine {
    constructor(
        sdkInt: Int = android.os.Build.VERSION.SDK_INT,
        regionDecoding: Boolean = true,
    ) : this(sdkInt, regionDecoding, AndroidVideo(sdkInt))

    /** BitmapFactory decodes HEIC only from API 28; a download of one ends after its first bytes before that. */
    override fun canDecode(format: MediaFormat): Boolean = canDecode(format, sdkInt)

    override fun probe(file: File): MediaInfo =
        try {
            probeWithinLimits(file)
        } catch (e: OutOfMemoryError) {
            // A valid photo that is only too big for the heap is not damaged.
            throw ImageException(SkipReason.TOO_LARGE, "Out of memory while checking")
        }

    private fun probeWithinLimits(file: File): MediaInfo {
        val format = MediaFormats.detect(file) ?: throw ImageException(SkipReason.CORRUPT, "No known image format")
        if (format.isVideo) {
            return try {
                video.probe(file, format)
            } catch (e: RuntimeException) {
                throw ImageException(SkipReason.CORRUPT, "Not a readable video: ${e.message}", e)
            }
        }
        // BitmapFactory decodes HEIC only from API 28.
        if (format == MediaFormat.HEIF && sdkInt < HEIF_MIN_SDK) throw ImageException(SkipReason.UNSUPPORTED, "HEIC only from Android 9")
        val bounds = bounds(file)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw ImageException(if (format == MediaFormat.HEIF) SkipReason.UNSUPPORTED else SkipReason.CORRUPT, "Not decodable")
        }
        MediaEngine.checkLimits(bounds.outWidth, bounds.outHeight)
        // Probe decode heavily downscaled: detects damaged files and missing decoders without much memory.
        val probe =
            BitmapFactory.decodeFile(
                file.path,
                BitmapFactory.Options().apply { inSampleSize = probeSampleSize(bounds.outWidth, bounds.outHeight) },
            ) ?: throw probeFailure(format, format == MediaFormat.JPEG && MediaFormats.isProgressiveJpeg(file))
        probe.recycle()
        val exif = exif(file)
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) ?: 1
        val swap = ExifOrientation.swapsAxes(orientation)
        return MediaInfo(
            format = format,
            width = if (swap) bounds.outHeight else bounds.outWidth,
            height = if (swap) bounds.outWidth else bounds.outHeight,
            takenAt = exif?.let(::takenAt),
            gps = exif?.let(::gps),
        )
    }

    override fun readMetadata(file: File): ImageMetadata = exif(file)?.let { ImageMetadata(gps = gps(it)) } ?: ImageMetadata.NONE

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
        try {
            if (MediaFormats.detect(source)?.isVideo == true) {
                renderVideo(source, target, width, height, region, quality, frame, turn)
            } else {
                renderDecoded(source, target, width, height, region, quality, turn)
            }
        } catch (e: OutOfMemoryError) {
            // Fails this rendering only; the photo stays in the library.
            throw ImageException(SkipReason.CORRUPT, "Out of memory while rendering")
        }
    }

    private fun renderDecoded(
        source: File,
        target: File,
        width: Int,
        height: Int,
        region: Region,
        quality: Int,
        turn: Int,
    ) {
        val exifOrientation = exif(source)?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) ?: 1
        // The own rotation composes with the EXIF orientation into another orientation, so region decoding, sampling and
        // the memory bound stay as they are (design decision 7 of rotate-photos).
        val orientation = ExifOrientation.turned(exifOrientation, turn)
        val swap = ExifOrientation.swapsAxes(orientation)
        // Target dimensions in the stored, unrotated image.
        val rawW = if (swap) height else width
        val rawH = if (swap) width else height
        val decoded = decodeStored(source, ExifOrientation.toStored(orientation, region), rawW, rawH)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val matrix = orientationMatrix(orientation, decoded.width, decoded.height)
            // Scale to the target size, after the rotation.
            val rotatedW = if (swap) decoded.height else decoded.width
            val rotatedH = if (swap) decoded.width else decoded.height
            matrix.postScale(width.toFloat() / rotatedW, height.toFloat() / rotatedH)
            Canvas(out).drawBitmap(decoded, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            writeJpeg(out, target, quality)
        } finally {
            decoded.recycle()
            out.recycle()
        }
    }

    /**
     * The [frame] of a video, which the framework hands out already rotated: [region] of it in rotated coordinates,
     * scaled to [width]×[height], as for a photo (design decision 3 of `video-support`). With an own rotation [turn] the
     * region is in the turned picture: it is mapped back into the frame and drawn turned (design decision 7 of
     * `rotate-photos`).
     */
    private fun renderVideo(
        source: File,
        target: File,
        width: Int,
        height: Int,
        region: Region,
        quality: Int,
        frame: PosterFrame,
        turn: Int,
    ) {
        val decoded = video.frame(source, frame)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            if (turn == 0) {
                Canvas(out).drawBitmap(decoded, pixels(region, decoded.width, decoded.height), Rect(0, 0, width, height), paint)
            } else {
                Canvas(out).drawBitmap(decoded, turnedMatrix(region, turn, decoded.width, decoded.height, width, height), paint)
            }
            writeJpeg(out, target, quality)
        } finally {
            decoded.recycle()
            out.recycle()
        }
    }

    private fun writeJpeg(
        out: Bitmap,
        target: File,
        quality: Int,
    ) {
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { stream ->
            if (!out.compress(Bitmap.CompressFormat.JPEG, quality, stream)) throw ImageException(SkipReason.CORRUPT, "JPEG not writable")
        }
    }

    /**
     * [region] of the stored, unrotated image, sampled down as far as it stays at least [reqW]×[reqH]. Only the region
     * is decoded, so a detail of a 48 MP photo needs about the memory of the screen. Formats or devices without region
     * decoding (GIF, a failing decoder) get a sampled full decode and a crop instead.
     */
    internal fun decodeStored(
        file: File,
        region: Region,
        reqW: Int,
        reqH: Int,
    ): Bitmap {
        val bounds = bounds(file)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ImageException(SkipReason.CORRUPT, "Not decodable")
        val rect = pixels(region, bounds.outWidth, bounds.outHeight)
        if (!region.isFull && regionDecoding) {
            decodeRegion(file, rect, sampleSize(rect.width(), rect.height(), reqW, reqH))?.let { return it }
        }
        val options =
            BitmapFactory.Options().apply {
                inSampleSize = fallbackSampleSize(bounds.outWidth, bounds.outHeight, region, reqW, reqH)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        val decoded = BitmapFactory.decodeFile(file.path, options) ?: throw ImageException(SkipReason.CORRUPT, "Not decodable")
        if (region.isFull) return decoded
        val part = pixels(region, decoded.width, decoded.height)
        return Bitmap.createBitmap(decoded, part.left, part.top, part.width(), part.height()).also { if (it !== decoded) decoded.recycle() }
    }

    /** `null` if the format or the device cannot decode a region, for example GIF. */
    @Suppress("DEPRECATION")
    private fun decodeRegion(
        file: File,
        rect: Rect,
        sample: Int,
    ): Bitmap? {
        val decoder =
            try {
                // newInstance(String) without the flag exists only from API 31.
                BitmapRegionDecoder.newInstance(file.path, false)
            } catch (e: IOException) {
                return null
            } ?: return null
        return try {
            decoder.decodeRegion(
                rect,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        } catch (e: RuntimeException) {
            null
        } finally {
            decoder.recycle()
        }
    }

    private fun bounds(file: File): BitmapFactory.Options =
        BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            BitmapFactory.decodeFile(file.path, this)
        }

    private fun exif(file: File): ExifInterface? = runCatching { ExifInterface(file.path) }.getOrNull()

    private fun gps(exif: ExifInterface): GeoPoint? {
        val latLong = FloatArray(2)
        if (!exif.getLatLong(latLong)) return null
        return GeoPoint.fromExif(fromFloat(latLong[0]), fromFloat(latLong[1]))
    }

    /**
     * The capture date with the offset the camera recorded for it, if any (EXIF 2.31; the tags are read by name, since
     * their constants need API 24 and an older ExifInterface returns `null` for them).
     */
    private fun takenAt(exif: ExifInterface): java.time.Instant? {
        val original = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        return if (original != null) {
            parseExifDate(original, exif.getAttribute("OffsetTimeOriginal"))
        } else {
            parseExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME), exif.getAttribute("OffsetTime"))
        }
    }

    companion object {
        private const val HEIF_MIN_SDK = 28

        /** Whether a device with [sdkInt] decodes [format] at all, without a file and without the decoder process. */
        fun canDecode(
            format: MediaFormat,
            sdkInt: Int,
        ): Boolean = format != MediaFormat.HEIF || sdkInt >= HEIF_MIN_SDK

        /**
         * The matrix that draws [region] of a picture turned clockwise by [turn] onto [outWidth]×[outHeight], from the
         * unturned picture of [width]×[height] pixels: the region is mapped back into it, moved to the origin, turned
         * like an EXIF orientation and scaled to the output.
         */
        fun turnedMatrix(
            region: Region,
            turn: Int,
            width: Int,
            height: Int,
            outWidth: Int,
            outHeight: Int,
        ): Matrix {
            val orientation = ExifOrientation.ofTurn(turn)
            val src = pixels(ExifOrientation.toStored(orientation, region), width, height)
            val swap = ExifOrientation.swapsAxes(orientation)
            val turnedW = if (swap) src.height() else src.width()
            val turnedH = if (swap) src.width() else src.height()
            return orientationMatrix(orientation, src.width(), src.height()).apply {
                preTranslate(-src.left.toFloat(), -src.top.toFloat())
                postScale(outWidth.toFloat() / turnedW, outHeight.toFloat() / turnedH)
            }
        }

        /**
         * [region] in whole pixels of an image of [width]×[height]: the corner rounded to the nearest pixel and the size
         * rounded on its own, at least one pixel. Rounding both edges outward would make a window of 1920 pixels at a
         * fractional position 1921 wide, and scaling it by that hair to 1920 blurs every fine detail at the sharp zoom.
         */
        fun pixels(
            region: Region,
            width: Int,
            height: Int,
        ): Rect {
            val left = (region.x * width).roundToInt().coerceIn(0, width - 1)
            val top = (region.y * height).roundToInt().coerceIn(0, height - 1)
            val w = (region.width * width).roundToInt().coerceIn(1, width - left)
            val h = (region.height * height).roundToInt().coerceIn(1, height - top)
            return Rect(left, top, left + w, top + h)
        }

        /**
         * Sample size of the fallback that decodes the whole image of [width]×[height] for [region]: as small as keeps
         * the region at least [reqW]×[reqH], but never more than [MAX_FALLBACK_PIXELS] for the whole image. A detail at
         * zoom 4 of a 48 MP photo would otherwise be a full-size decode of 192 MB; the fallback is blurred instead.
         */
        fun fallbackSampleSize(
            width: Int,
            height: Int,
            region: Region,
            reqW: Int,
            reqH: Int,
        ): Int {
            var sample = sampleSize(width, height, ceil(reqW / region.width).toInt(), ceil(reqH / region.height).toInt())
            while ((width / sample).toLong() * (height / sample) > MAX_FALLBACK_PIXELS) sample *= 2
            return sample
        }

        /**
         * Why the probe decode of a file whose bounds were readable failed. Android 5 cannot decode a progressive JPEG
         * from about 4800×3000 at any sample size, because libjpeg keeps all its coefficients within a memory cap of
         * the platform: the file is intact, only not decodable on this device. A damaged progressive JPEG
         * is reported the same way.
         */
        fun probeFailure(
            format: MediaFormat,
            progressiveJpeg: Boolean,
        ): ImageException =
            when {
                format == MediaFormat.HEIF -> ImageException(SkipReason.UNSUPPORTED, "Not decodable")
                progressiveJpeg -> ImageException(SkipReason.UNSUPPORTED, "Progressive JPEG not decodable on this device")
                else -> ImageException(SkipReason.CORRUPT, "Not decodable")
            }

        /** 32 MB as ARGB_8888, the size of a 4K screen. */
        const val MAX_FALLBACK_PIXELS = 8_000_000L

        /**
         * Sample size of the probe decode: the smallest power of two that brings [width]×[height] to at most
         * [MediaEngine.PROBE_PIXELS]. From the area, not the short edge, so a strip of 1,000,000×127 is not decoded
         * at full width.
         */
        fun probeSampleSize(
            width: Int,
            height: Int,
        ): Int {
            var sample = 1
            while ((width / sample).toLong() * (height / sample) > MediaEngine.PROBE_PIXELS) sample *= 2
            return sample
        }

        /** Largest power of two with which the image still stays at least [reqW]×[reqH] in size. */
        fun sampleSize(
            width: Int,
            height: Int,
            reqW: Int,
            reqH: Int,
        ): Int {
            var sample = 1
            while (width / (sample * 2) >= reqW && height / (sample * 2) >= reqH) sample *= 2
            return sample
        }

        /**
         * A degree value of `getLatLong`, which has only a `float[]` before API 26: rounded to the five decimals (about
         * 1 m) a float holds at up to 180°, so the API does not report `43.31880187988281` for 43.3188.
         */
        fun fromFloat(degrees: Float): Double = Math.round(degrees * 100_000.0) / 100_000.0

        /**
         * EXIF date without time zone, as the device's local time. Strict: a date that is not on the calendar, such as
         * `0000:00:00 00:00:00` of a camera without a set clock, is `null` instead of a date rolled into the year 1 BC
         * (spec `photo-library`, "Implausible capture dates"). `CaptureDates` in the core drops dates before 1800 as well.
         * The fields are checked on their own and then placed in the device's zone, so that a time in the gap of the
         * switch to summer time is moved forward as `ZonedDateTime` does instead of being refused.
         */
        fun parseExifDate(
            value: String?,
            /** The EXIF offset of the date, `+02:00`; when present and valid it applies instead of the device's zone. */
            offset: String? = null,
            zone: () -> java.time.ZoneId = { java.time.ZoneId.systemDefault() },
        ): java.time.Instant? {
            if (value.isNullOrBlank()) return null
            val local =
                try {
                    java.time.LocalDateTime.parse(value.trim(), EXIF_DATE)
                } catch (e: java.time.DateTimeException) {
                    return null
                }
            val recorded =
                offset?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    try {
                        java.time.ZoneOffset.of(it)
                    } catch (e: java.time.DateTimeException) {
                        null
                    }
                }
            if (recorded != null) return local.toInstant(recorded)
            // A zone ID the device's time zone data does not know would make every capture date unknown: UTC then.
            val deviceZone =
                try {
                    zone()
                } catch (e: java.time.DateTimeException) {
                    java.time.ZoneOffset.UTC
                }
            return local.atZone(deviceZone).toInstant()
        }

        private val EXIF_DATE: java.time.format.DateTimeFormatter =
            java.time.format.DateTimeFormatter
                .ofPattern("uuuu:MM:dd HH:mm:ss", Locale.US)
                .withResolverStyle(java.time.format.ResolverStyle.STRICT)

        fun orientationMatrix(
            orientation: Int,
            width: Int,
            height: Int,
        ): Matrix {
            val m = Matrix()
            val w = width.toFloat()
            val h = height.toFloat()
            when (orientation) {
                2 -> {
                    m.setScale(-1f, 1f).also { m.postTranslate(w, 0f) }
                }

                3 -> {
                    m.setRotate(180f).also { m.postTranslate(w, h) }
                }

                4 -> {
                    m.setScale(1f, -1f).also { m.postTranslate(0f, h) }
                }

                5 -> {
                    m.setRotate(90f).also { m.postScale(-1f, 1f) }
                }

                6 -> {
                    m.setRotate(90f).also { m.postTranslate(h, 0f) }
                }

                7 -> {
                    m.setRotate(-90f).also {
                        m.postScale(-1f, 1f)
                        m.postTranslate(h, w)
                    }
                }

                8 -> {
                    m.setRotate(-90f).also { m.postTranslate(0f, w) }
                }
            }
            return m
        }
    }
}
