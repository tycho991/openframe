package io.github.tycho991.openframe.core.platform

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The length of the parameter sets that an MP4 or QuickTime file stores in front of its H.264 or HEVC video.
 *
 * Android 5.0 copies them into a buffer of [ANDROID_5_BUFFER] bytes without checking their length, so its
 * `MediaExtractor.getTrackFormat` ends the process on longer ones (design decision 6 of `android-review-fixes`). The
 * encoder x265 writes its settings, more than 2000 bytes, next to them. Read here without the media framework.
 */
object ParameterSets {
    /** The buffer of Android 5.0's `convertMetaDataToMessage`, for the sets with a start code before each. */
    const val ANDROID_5_BUFFER = 1024

    private const val START_CODE = 4
    private const val VIDEO_ENTRY_FIELDS = 78
    private val CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl")
    private val VIDEO_ENTRIES = setOf("avc1", "avc3", "hvc1", "hev1")

    /** More boxes than the header of a real clip has; a file with more is not read further. */
    private const val MAX_BOXES = 10_000

    /** Far more than the parameter sets of a real clip; a longer box counts with its whole length. */
    private const val MAX_CONFIG_BYTES = 1 shl 20

    /**
     * The bytes that the longest of Android's buffers needs for the parameter sets of a video track in [file]: all sets
     * of an HEVC track together, the sequence and the picture parameter sets of an H.264 track each. 0 if the file has
     * none or is no such container. A damaged file counts as far as it can be read.
     */
    @Throws(IOException::class)
    fun longest(file: File): Int = RandomAccessFile(file, "r").use { Reader(it).run { boxes(0, it.length()) } }

    private class Reader(
        private val file: RandomAccessFile,
    ) {
        private var boxes = 0

        /** The longest buffer of the boxes between [start] and [end]. */
        fun boxes(
            start: Long,
            end: Long,
        ): Int {
            var longest = 0
            var at = start
            while (at + 8 <= end && boxes++ < MAX_BOXES) {
                file.seek(at)
                val size32 = file.readInt().toLong() and 0xffffffffL
                val type = ByteArray(4).also(file::readFully).toString(Charsets.US_ASCII)
                val large = size32 == 1L
                if (large && at + 16 > end) break
                val size =
                    when (size32) {
                        0L -> end - at
                        1L -> file.readLong()
                        else -> size32
                    }
                val body = at + if (large) 16 else 8
                // A size beyond the end, or one below its own header, is damage: nothing after it can be found.
                if (size < body - at || size > end - at) break
                longest = maxOf(longest, box(type, body, at + size))
                at += size
            }
            return longest
        }

        private fun box(
            type: String,
            body: Long,
            end: Long,
        ): Int =
            when (type) {
                in CONTAINERS -> boxes(body, end)

                // Version, flags and the number of entries come first.
                "stsd" -> boxes(body + 8, end)

                in VIDEO_ENTRIES -> boxes(body + VIDEO_ENTRY_FIELDS, end)

                "avcC" -> config(body, end, ::avc)

                "hvcC" -> config(body, end, ::hevc)

                else -> 0
            }

        private fun config(
            body: Long,
            end: Long,
            longest: (Config) -> Int,
        ): Int {
            if (end - body > MAX_CONFIG_BYTES) return MAX_CONFIG_BYTES
            file.seek(body)
            return longest(Config(ByteArray((end - body).toInt()).also(file::readFully)))
        }

        /** `AVCDecoderConfigurationRecord`: the sequence parameter sets, then the picture parameter sets. */
        private fun avc(config: Config): Int {
            config.skip(5)
            val sequence = config.sets(config.byte() and 0x1f)
            return maxOf(sequence, config.sets(config.byte()))
        }

        /** `HEVCDecoderConfigurationRecord`: arrays of sets of one type each, which share one buffer. */
        private fun hevc(config: Config): Int {
            config.skip(22)
            return (0 until config.byte()).sumOf {
                config.skip(1)
                config.sets(config.short())
            }
        }
    }

    /** Reads [bytes] in order; past their end everything is 0, so that a cut box gives what it holds. */
    private class Config(
        private val bytes: ByteArray,
    ) {
        private var at = 0

        fun skip(count: Int) {
            at += count
        }

        fun byte(): Int = (bytes.getOrElse(at) { 0 }.toInt() and 0xff).also { at++ }

        fun short(): Int = (byte() shl 8) or byte()

        /** The length of the next [count] sets with a start code before each. */
        fun sets(count: Int): Int {
            var length = 0
            repeat(count) {
                if (at >= bytes.size) return length
                val set = short()
                skip(set)
                length += START_CODE + set
            }
            return length
        }
    }
}
