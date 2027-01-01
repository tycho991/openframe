package io.github.tycho991.openframe.android

import android.graphics.Bitmap
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.os.Build
import io.github.tycho991.openframe.core.platform.GeoPoint
import io.github.tycho991.openframe.core.platform.ImageException
import io.github.tycho991.openframe.core.platform.MediaFormat
import io.github.tycho991.openframe.core.platform.MediaInfo
import io.github.tycho991.openframe.core.platform.ParameterSets
import io.github.tycho991.openframe.core.platform.PosterFrame
import io.github.tycho991.openframe.core.platform.SkipReason
import java.io.File
import java.io.IOException
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import android.media.MediaFormat as TrackFormat

/**
 * Probe and poster frames of videos with the media framework (design decisions 2 and 3 of `video-support`), in the
 * process `:decode` like every image decode. Width, height, rotation, length, creation time and location come from
 * `MediaMetadataRetriever`, the video track's format from `MediaExtractor`, and whether the device plays it from
 * `MediaCodecList`.
 */
internal class AndroidVideo(
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val codecs: () -> MediaCodecList = { MediaCodecList(MediaCodecList.REGULAR_CODECS) },
) {
    fun probe(
        file: File,
        format: MediaFormat,
    ): MediaInfo {
        checkParameterSets(file)
        val retriever = open(file)
        val facts =
            try {
                Facts(
                    width = retriever.int(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
                    height = retriever.int(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                    rotation = retriever.int(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: 0,
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.trim()?.toLongOrNull(),
                    createdAt = parseDate(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)),
                    gps = parseLocation(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)),
                )
            } finally {
                retriever.release()
            }
        val durationMs = facts.durationMs?.takeIf { it > 0 } ?: throw ImageException(SkipReason.CORRUPT, "The video has no length")
        val track = videoTrack(file) ?: throw ImageException(SkipReason.CORRUPT, "The file has no video track")
        val storedW = facts.width ?: track.intOrNull(TrackFormat.KEY_WIDTH)
        val storedH = facts.height ?: track.intOrNull(TrackFormat.KEY_HEIGHT)
        if (storedW == null || storedH == null || storedW <= 0 || storedH <= 0) {
            throw ImageException(SkipReason.CORRUPT, "The video has no dimensions")
        }
        val mime = track.getString(TrackFormat.KEY_MIME)
        val decoder = videoDecoder(codecs(), track)
        if (decoder == null) throw ImageException(SkipReason.UNSUPPORTED, "No decoder of this device plays $mime")
        val swap = swapsAxes(facts.rotation)
        return MediaInfo(
            format = format,
            width = if (swap) storedH else storedW,
            height = if (swap) storedW else storedH,
            takenAt = facts.createdAt,
            gps = facts.gps,
            durationMs = durationMs,
            rotation = MediaInfo.normalizedRotation(facts.rotation),
        )
    }

    /**
     * The [frame] of [file] as the framework hands it out: already turned by the rotation stored in the file, so in the
     * coordinates of the index. The retriever is released in every case.
     */
    fun frame(
        file: File,
        frame: PosterFrame,
    ): Bitmap {
        val retriever = open(file)
        try {
            val bitmap =
                when (frame) {
                    PosterFrame.FIRST -> {
                        retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST)
                    }

                    PosterFrame.PREVIEW -> {
                        val durationMs =
                            retriever
                                .extractMetadata(
                                    MediaMetadataRetriever.METADATA_KEY_DURATION,
                                )?.trim()
                                ?.toLongOrNull()
                                ?.takeIf { it > 0 }
                                ?: throw ImageException(SkipReason.CORRUPT, "The video has no length")
                        retriever.getFrameAtTime(PosterFrame.previewAtMs(durationMs) * 1_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                }
            return bitmap ?: throw ImageException(SkipReason.CORRUPT, "No frame of the video is decodable")
        } catch (e: RuntimeException) {
            throw ImageException(SkipReason.CORRUPT, "No frame of the video is decodable: ${e.message}", e)
        } finally {
            retriever.release()
        }
    }

    /**
     * Refuses a clip whose parameter sets are longer than the buffer that Android 5 copies them into
     * ([ParameterSets]): its extractor ends this process on them, also for a clip that a decoder would play. Versions
     * from 6.0 on grow the buffer (design decision 6 of `android-review-fixes`).
     */
    private fun checkParameterSets(file: File) {
        if (sdkInt >= Build.VERSION_CODES.M) return
        val longest = ParameterSets.longest(file)
        if (longest <= ParameterSets.ANDROID_5_BUFFER) return
        throw ImageException(SkipReason.UNSUPPORTED, "Android 5 cannot read a video header with parameter sets of $longest bytes")
    }

    private class Facts(
        val width: Int?,
        val height: Int?,
        val rotation: Int,
        val durationMs: Long?,
        val createdAt: Instant?,
        val gps: GeoPoint?,
    )

    private fun open(file: File): MediaMetadataRetriever {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.path)
        } catch (e: RuntimeException) {
            retriever.release()
            throw ImageException(SkipReason.CORRUPT, "Not a readable video: ${e.message}", e)
        }
        return retriever
    }

    private fun MediaMetadataRetriever.int(key: Int): Int? = extractMetadata(key)?.trim()?.toIntOrNull()

    /** The format of the first video track of [file], `null` if it has none. */
    private fun videoTrack(file: File): TrackFormat? {
        val extractor = MediaExtractor()
        try {
            try {
                extractor.setDataSource(file.path)
            } catch (e: IOException) {
                throw ImageException(SkipReason.CORRUPT, "Not a readable video: ${e.message}", e)
            } catch (e: RuntimeException) {
                throw ImageException(SkipReason.CORRUPT, "Not a readable video: ${e.message}", e)
            }
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                if (format.getString(TrackFormat.KEY_MIME)?.startsWith("video/") == true) return format
            }
            return null
        } finally {
            extractor.release()
        }
    }

    /** A track's profile and level as `CodecProfileLevel` constants; [level] `null` if not known. */
    data class Profile(
        val profile: Int,
        val level: Int?,
    )

    companion object {
        private val QUICKTIME_EPOCH: Instant = Instant.parse("1904-01-01T00:00:00Z")
        private val DATE = Regex("""^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})(?:\.(\d{1,9}))?Z?$""")
        private val ISO_6709 = Regex("""^([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""")

        /** Whether a stored rotation of [degrees] swaps width and height: 90° and 270°. */
        fun swapsAxes(degrees: Int): Boolean = Math.floorMod(degrees, 180) == 90

        /**
         * The creation time `METADATA_KEY_DATE` reports, such as `20240601T101530.000Z`, in UTC as the container stores
         * it. `null` for a value that is not on the calendar, or for the QuickTime epoch 1904-01-01 and earlier, which
         * a camera without a set clock writes as zero; the core then takes the file date.
         */
        fun parseDate(value: String?): Instant? {
            val match = value?.trim()?.let(DATE::find) ?: return null
            val (y, mo, d, h, mi, s) = match.destructured
            val fraction = match.groupValues[7]
            val instant =
                try {
                    LocalDateTime
                        .of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), s.toInt())
                        .toInstant(ZoneOffset.UTC)
                        .plusNanos(if (fraction.isEmpty()) 0 else fraction.padEnd(9, '0').toLong())
                } catch (e: DateTimeException) {
                    return null
                }
            return instant.takeIf { it.isAfter(QUICKTIME_EPOCH) }
        }

        /** The position of an ISO 6709 location such as `+43.3188+011.3308/`, through [GeoPoint.fromExif]. */
        fun parseLocation(value: String?): GeoPoint? {
            val match = value?.trim()?.let(ISO_6709::find) ?: return null
            val lat = match.groupValues[1].toDoubleOrNull() ?: return null
            val lon = match.groupValues[2].toDoubleOrNull() ?: return null
            return GeoPoint.fromExif(lat, lon)
        }

        /**
         * Takes the frame rate out of [track] and returns it, `null` if the format holds none. On API 21
         * `findDecoderForFormat` finds no decoder for a format with `KEY_FRAME_RATE`, so the rate is cleared before the
         * lookup, as its documentation asks, and checked through the decoder's capabilities instead. The extractor
         * stores the rate as an integer or a float.
         */
        fun takeFrameRate(track: TrackFormat): Double? {
            if (!track.containsKey(TrackFormat.KEY_FRAME_RATE)) return null
            val rate =
                try {
                    track.getInteger(TrackFormat.KEY_FRAME_RATE).toDouble()
                } catch (e: ClassCastException) {
                    try {
                        track.getFloat(TrackFormat.KEY_FRAME_RATE).toDouble()
                    } catch (e: ClassCastException) {
                        null
                    }
                } catch (e: NullPointerException) {
                    // Cleared before with a null value.
                    null
                }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                track.removeKey(TrackFormat.KEY_FRAME_RATE)
            } else {
                track.setString(TrackFormat.KEY_FRAME_RATE, null)
            }
            return rate?.takeIf { it > 0 && !it.isNaN() }
        }

        /**
         * The name of a decoder of [codecs] that plays the video track [track], `null` if none does: the decoder that
         * `findDecoderForFormat` picks for the format without its frame rate ([takeFrameRate]), if it lists the track's
         * profile and level ([trackProfile], [supportsProfile]) and its video capabilities take the track's size at its
         * rate. A track whose profile is not known is not checked for it. The size counts rounded up to the decoder's
         * alignment ([alignedDecoder]). HEVC counts only with a hardware decoder ([softwareOnly], spec `photo-library`,
         * "HEVC only with a hardware decoder"). Changes [track].
         */
        fun videoDecoder(
            codecs: MediaCodecList,
            track: TrackFormat,
        ): String? {
            val rate = takeFrameRate(track)
            val profile = trackProfile(track)
            val name = findDecoder(codecs, track) ?: alignedDecoder(codecs, track) ?: return null
            val mime = track.getString(TrackFormat.KEY_MIME) ?: return null
            val info = codecs.codecInfos.firstOrNull { !it.isEncoder && it.name == name }
            if (mime.equals(TrackFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) && softwareOnly(name, info)) return null
            if (rate == null && profile == null) return name
            val capabilities = info?.let { capabilities(it, mime) } ?: return name
            if (profile != null && !supportsProfile(mime, capabilities.profileLevels, profile)) return null
            if (rate == null) return name
            val width = track.intOrNull(TrackFormat.KEY_WIDTH) ?: return name
            val height = track.intOrNull(TrackFormat.KEY_HEIGHT) ?: return name
            val video = capabilities.videoCapabilities ?: return name
            return name.takeIf {
                video.areSizeAndRateSupported(aligned(width, video.widthAlignment), aligned(height, video.heightAlignment), rate)
            }
        }

        /**
         * The decoder that `findDecoderForFormat` picks for [track] once its size is rounded up to the alignment that a
         * decoder of its type declares, trying the decoders in the list's order; `null` if none takes it. A decoder
         * rejects sizes off its alignment (8 × 8 on the Frameo's H.264 decoder), but an H.264 or HEVC stream is always
         * coded in whole blocks and cropped to its size, so the decoder plays a clip of 1066 × 800 as one of 1072 × 800.
         * [track] keeps its size.
         */
        fun alignedDecoder(
            codecs: MediaCodecList,
            track: TrackFormat,
        ): String? {
            val mime = track.getString(TrackFormat.KEY_MIME) ?: return null
            val width = track.intOrNull(TrackFormat.KEY_WIDTH) ?: return null
            val height = track.intOrNull(TrackFormat.KEY_HEIGHT) ?: return null
            try {
                for (info in codecs.codecInfos) {
                    if (info.isEncoder || info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) continue
                    val video = capabilities(info, mime)?.videoCapabilities ?: continue
                    val alignedWidth = aligned(width, video.widthAlignment)
                    val alignedHeight = aligned(height, video.heightAlignment)
                    if (alignedWidth == width && alignedHeight == height) continue
                    track.setInteger(TrackFormat.KEY_WIDTH, alignedWidth)
                    track.setInteger(TrackFormat.KEY_HEIGHT, alignedHeight)
                    findDecoder(codecs, track)?.let { return it }
                }
                return null
            } finally {
                track.setInteger(TrackFormat.KEY_WIDTH, width)
                track.setInteger(TrackFormat.KEY_HEIGHT, height)
            }
        }

        /**
         * Whether the decoder [name] decodes in software only: from API 29 as [info] says, below it by the name, since
         * Android's own software codecs start with `OMX.google.` or `c2.android.` and vendors mark theirs with `.sw.`,
         * `sw_vd` or `.soft` (design decision 5 of `android-review-fixes`).
         */
        fun softwareOnly(
            name: String,
            info: MediaCodecInfo?,
        ): Boolean {
            if (info != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return info.isSoftwareOnly
            val lower = name.lowercase(Locale.ROOT)
            return lower.startsWith("omx.google.") ||
                lower.startsWith("c2.android.") ||
                ".sw." in lower ||
                "sw_vd" in lower ||
                ".soft" in lower
        }

        /** [value] rounded up to a multiple of [alignment]. */
        fun aligned(
            value: Int,
            alignment: Int,
        ): Int = if (alignment <= 1) value else (value + alignment - 1) / alignment * alignment

        private fun findDecoder(
            codecs: MediaCodecList,
            format: TrackFormat,
        ): String? =
            try {
                codecs.findDecoderForFormat(format)
            } catch (e: IllegalArgumentException) {
                null
            }

        private fun capabilities(
            info: MediaCodecInfo,
            mime: String,
        ): MediaCodecInfo.CodecCapabilities? =
            try {
                info.getCapabilitiesForType(mime)
            } catch (e: IllegalArgumentException) {
                null
            }

        /**
         * The profile and level of [track]: from `profile` and `level` where the extractor gives them, otherwise for
         * H.264 from the sequence parameter set in `csd-0` ([avcProfile]). `null` if not known.
         */
        fun trackProfile(track: TrackFormat): Profile? {
            track.intOrNull(KEY_PROFILE)?.let { return Profile(it, track.intOrNull(KEY_LEVEL)) }
            if (track.getString(TrackFormat.KEY_MIME) != TrackFormat.MIMETYPE_VIDEO_AVC) return null
            val csd =
                try {
                    track.getByteBuffer("csd-0")
                } catch (e: ClassCastException) {
                    null
                } ?: return null
            val bytes = ByteArray(csd.remaining()).also { csd.duplicate().get(it) }
            return avcProfile(bytes)
        }

        /**
         * The profile and level of an H.264 sequence parameter set [csd]: after an Annex B start code and the NAL
         * header (type 7), or in an `avcC` record (version 1), come `profile_idc`, the constraint flags and
         * `level_idc`. `null` for anything else or a profile without a constant.
         */
        fun avcProfile(csd: ByteArray): Profile? {
            val at =
                when {
                    csd.startsWith(0, 0, 0, 1) && csd.size >= 8 && csd[4].toInt() and 0x1f == 7 -> 5
                    csd.startsWith(0, 0, 1) && csd.size >= 7 && csd[3].toInt() and 0x1f == 7 -> 4
                    csd.size >= 4 && csd[0].toInt() == 1 -> 1
                    else -> return null
                }
            val profileIdc = csd[at].toInt() and 0xff
            val constraints = csd[at + 1].toInt() and 0xff
            val levelIdc = csd[at + 2].toInt() and 0xff
            val profile = AVC_PROFILES[profileIdc] ?: return null
            // Level 1b: level_idc 11 with constraint_set3 in Baseline and Main, or level_idc 9.
            val oneB = levelIdc == 9 || (levelIdc == 11 && constraints and 0x10 != 0 && profileIdc in intArrayOf(66, 77))
            return Profile(profile, if (oneB) CodecProfileLevel.AVCLevel1b else AVC_LEVELS[levelIdc])
        }

        /**
         * Whether a decoder with [levels] plays [track]'s profile and level. An H.264 decoder of a higher profile in
         * the line Baseline, Main, High, High 10, High 4:2:2, High 4:4:4 also plays the lower ones; other profiles
         * must be listed themselves. A decoder that lists nothing is taken at its word.
         */
        fun supportsProfile(
            mime: String,
            levels: Array<CodecProfileLevel>?,
            track: Profile,
        ): Boolean {
            if (levels.isNullOrEmpty()) return true
            val avc = mime == TrackFormat.MIMETYPE_VIDEO_AVC
            val wanted = if (avc) AVC_RANKS[track.profile] else null
            return levels.any { offered ->
                val profileFits =
                    if (wanted != null) {
                        (AVC_RANKS[offered.profile] ?: -1) >= wanted
                    } else {
                        offered.profile == track.profile
                    }
                profileFits && (track.level == null || offered.level >= track.level)
            }
        }

        private fun ByteArray.startsWith(vararg prefix: Int) = size >= prefix.size && prefix.indices.all { this[it].toInt() == prefix[it] }

        /** `MediaFormat.KEY_PROFILE` (API 21) and `KEY_LEVEL` (API 23), as their values. */
        private const val KEY_PROFILE = "profile"
        private const val KEY_LEVEL = "level"

        /** `AVCProfileConstrainedBaseline` and `AVCProfileConstrainedHigh`, from API 27. */
        private const val AVC_CONSTRAINED_BASELINE = 0x10000
        private const val AVC_CONSTRAINED_HIGH = 0x80000

        private val AVC_PROFILES =
            mapOf(
                66 to CodecProfileLevel.AVCProfileBaseline,
                77 to CodecProfileLevel.AVCProfileMain,
                88 to CodecProfileLevel.AVCProfileExtended,
                100 to CodecProfileLevel.AVCProfileHigh,
                110 to CodecProfileLevel.AVCProfileHigh10,
                122 to CodecProfileLevel.AVCProfileHigh422,
                244 to CodecProfileLevel.AVCProfileHigh444,
            )

        /** Where an H.264 profile stands in the line of profiles that include the lower ones; Extended is not in it. */
        private val AVC_RANKS =
            mapOf(
                CodecProfileLevel.AVCProfileBaseline to 0,
                AVC_CONSTRAINED_BASELINE to 0,
                CodecProfileLevel.AVCProfileMain to 1,
                CodecProfileLevel.AVCProfileHigh to 2,
                AVC_CONSTRAINED_HIGH to 2,
                CodecProfileLevel.AVCProfileHigh10 to 3,
                CodecProfileLevel.AVCProfileHigh422 to 4,
                CodecProfileLevel.AVCProfileHigh444 to 5,
            )

        /** `level_idc` to the level constants, which grow with the level; 5.2 to 6.2 as their values (API 21 and 29). */
        private val AVC_LEVELS =
            mapOf(
                10 to CodecProfileLevel.AVCLevel1,
                11 to CodecProfileLevel.AVCLevel11,
                12 to CodecProfileLevel.AVCLevel12,
                13 to CodecProfileLevel.AVCLevel13,
                20 to CodecProfileLevel.AVCLevel2,
                21 to CodecProfileLevel.AVCLevel21,
                22 to CodecProfileLevel.AVCLevel22,
                30 to CodecProfileLevel.AVCLevel3,
                31 to CodecProfileLevel.AVCLevel31,
                32 to CodecProfileLevel.AVCLevel32,
                40 to CodecProfileLevel.AVCLevel4,
                41 to CodecProfileLevel.AVCLevel41,
                42 to CodecProfileLevel.AVCLevel42,
                50 to CodecProfileLevel.AVCLevel5,
                51 to CodecProfileLevel.AVCLevel51,
                52 to 0x10000,
                60 to 0x20000,
                61 to 0x40000,
                62 to 0x80000,
            )

        private fun TrackFormat.intOrNull(key: String): Int? =
            if (!containsKey(key)) {
                null
            } else {
                try {
                    getInteger(key)
                } catch (e: ClassCastException) {
                    null
                } catch (e: NullPointerException) {
                    null
                }
            }
    }
}
