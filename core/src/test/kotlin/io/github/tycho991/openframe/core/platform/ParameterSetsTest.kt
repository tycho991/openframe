package io.github.tycho991.openframe.core.platform

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.ByteBuffer

/** Spec `photo-library`, "Video headers that Android 5.0 cannot read" (design decision 6 of `android-review-fixes`). */
class ParameterSetsTest {
    @TempDir
    lateinit var tmp: File

    private fun fixture(name: String) = File(javaClass.getResource("/video/$name")!!.toURI())

    private fun file(bytes: ByteArray) = File(tmp, "clip.mp4").apply { writeBytes(bytes) }

    private fun box(
        type: String,
        vararg parts: ByteArray,
    ): ByteArray {
        val body = parts.fold(ByteArray(0)) { all, part -> all + part }
        return ByteBuffer
            .allocate(8)
            .putInt(8 + body.size)
            .array()
            .also { type.toByteArray().copyInto(it, 4) } + body
    }

    private fun set(length: Int) = byteArrayOf((length shr 8).toByte(), length.toByte()) + ByteArray(length)

    private fun avcC(
        sequence: List<Int>,
        picture: List<Int>,
    ) = box(
        "avcC",
        ByteArray(5),
        byteArrayOf((0xe0 or sequence.size).toByte()),
        *sequence.map(::set).toTypedArray(),
        byteArrayOf(picture.size.toByte()),
        *picture.map(::set).toTypedArray(),
    )

    private fun hvcC(vararg arrays: List<Int>) =
        box(
            "hvcC",
            ByteArray(22),
            byteArrayOf(arrays.size.toByte()),
            *arrays
                .map { sets -> byteArrayOf(0x20, 0, sets.size.toByte()) + sets.fold(ByteArray(0)) { all, n -> all + set(n) } }
                .toTypedArray(),
        )

    private fun movie(
        entry: String,
        config: ByteArray,
    ) = box(
        "moov",
        box("mvhd", ByteArray(100)),
        box(
            "trak",
            box("tkhd", ByteArray(84)),
            box("mdia", box("minf", box("stbl", box("stsd", ByteArray(8), box(entry, ByteArray(78), box("pasp", ByteArray(8)), config))))),
        ),
    )

    @Test
    fun `The settings of x265 make the sets longer than the buffer`() {
        assertTrue(ParameterSets.longest(fixture("clip-hevc.mov")) > ParameterSets.ANDROID_5_BUFFER)
    }

    @Test
    fun `H264 clips have short sets`() {
        for (name in listOf("clip-720p.mp4", "clip-rotated.mp4", "clip-short.mp4")) {
            assertTrue(ParameterSets.longest(fixture(name)) in 1..100, name)
        }
    }

    @Test
    fun `Files without a video track or a movie box have none`() {
        for (name in listOf("audio-only.mp4", "truncated.mp4", "clip-vp8.webm")) assertEquals(0, ParameterSets.longest(fixture(name)), name)
        assertEquals(0, ParameterSets.longest(file(ByteArray(0))))
    }

    @Test
    fun `All sets of HEVC share a buffer, those of H264 have one per kind`() {
        assertEquals(
            4 * 4 + 24 + 42 + 7 + 2328,
            ParameterSets.longest(file(movie("hvc1", hvcC(listOf(24), listOf(42), listOf(7), listOf(2328))))),
        )
        assertEquals(2 * 4 + 1000, ParameterSets.longest(file(movie("hev1", hvcC(listOf(400, 600))))))
        assertEquals(2 * 4 + 900, ParameterSets.longest(file(movie("avc1", avcC(listOf(300, 600), listOf(200))))))
        assertEquals(4 + 800, ParameterSets.longest(file(movie("avc3", avcC(listOf(30), listOf(800))))))
    }

    @Test
    fun `The movie box is found behind the media data, also one with a 64-bit size`() {
        val movie = movie("hvc1", hvcC(listOf(1500)))
        assertEquals(1504, ParameterSets.longest(file(box("ftyp", ByteArray(16)) + box("mdat", ByteArray(500)) + movie)))
        val large =
            ByteBuffer
                .allocate(16)
                .putInt(1)
                .put("mdat".toByteArray())
                .putLong(516)
                .array() + ByteArray(500)
        assertEquals(1504, ParameterSets.longest(file(large + movie)))
    }

    @Test
    fun `A damaged file ends the search`() {
        val movie = movie("hvc1", hvcC(listOf(1500)))
        for (cut in movie.indices step 7) ParameterSets.longest(file(movie.copyOf(cut)))
        val sizes = listOf(0xffffffffL, 2L, 7L, 1L, 0L)
        for (size in sizes) {
            assertEquals(
                0,
                ParameterSets.longest(
                    file(
                        ByteBuffer
                            .allocate(40)
                            .putInt(size.toInt())
                            .put("free".toByteArray())
                            .array(),
                    ),
                ),
            )
        }
        // The counts of the record promise more sets than it holds.
        assertEquals(4 + 1500, ParameterSets.longest(file(movie("hvc1", hvcC(listOf(1500)).also { it[8 + 22] = 9 }))))
    }
}
