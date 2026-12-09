package io.github.tycho991.openframe.android

import android.graphics.Matrix
import io.github.tycho991.openframe.core.library.Crop
import io.github.tycho991.openframe.core.library.PhotoEntry
import io.github.tycho991.openframe.core.library.PixelSize
import io.github.tycho991.openframe.core.library.Presentation
import io.github.tycho991.openframe.core.settings.FillMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Spec `video-playback` › Presentation of a video (design decision 4 of `video-support`): the matrix of the
 * `TextureView` shows the same part of a 1920×1080 video on a 1024×600 screen as its poster. Without a transform the
 * texture stretches the video over the view, so a point at the fractions (u, v) of the picture is at (u·1024, v·600).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class VideoTransformTest {
    private val screen = PixelSize(1024, 600)

    private fun window(p: Presentation) = VideoTransform.Window(p.x, p.y, p.width, p.height)

    private fun matrixFor(
        crop: Crop?,
        fillMode: FillMode,
    ): Pair<Presentation, Matrix> {
        val p = Presentation.of(1920, 1080, screen, crop, fillMode)
        val values = VideoTransform.values(1024, 600, window(p), 1920, 1080)
        return p to Matrix().apply { setValues(values) }
    }

    /** Where the point at the fractions [u], [v] of the picture lands on the screen. */
    private fun Matrix.at(
        u: Double,
        v: Double,
    ): Pair<Float, Float> {
        val point = floatArrayOf((u * 1024).toFloat(), (v * 600).toFloat())
        mapPoints(point)
        return point[0] to point[1]
    }

    private fun assertAt(
        x: Float,
        y: Float,
        actual: Pair<Float, Float>,
    ) {
        assertEquals("x", x, actual.first, 0.01f)
        assertEquals("y", y, actual.second, 0.01f)
    }

    @Test
    fun `Fit shows the whole video with black bars above and below`() {
        val (p, m) = matrixFor(null, FillMode.FIT)
        assertEquals(1.0, p.width, 0.0)
        assertEquals(1.0, p.height, 0.0)
        // 1920×1080 at 1024/1920 is 1024×576: 12 pixels of black above and below.
        assertArrayEquals(
            floatArrayOf(1f, 0f, 0f, 0f, 0.96f, 12f, 0f, 0f, 1f),
            VideoTransform.values(1024, 600, window(p), 1920, 1080),
            0.0001f,
        )
        assertAt(0f, 12f, m.at(0.0, 0.0))
        assertAt(1024f, 588f, m.at(1.0, 1.0))
        assertAt(512f, 300f, m.at(0.5, 0.5))
    }

    @Test
    fun `Fill covers the screen and crops the sides as the poster does`() {
        val (p, m) = matrixFor(null, FillMode.FILL)
        // 16:9 is wider than 1024:600: the window is the full height and 96 % of the width, centered.
        assertEquals(1.0, p.height, 1e-9)
        assertEquals(0.96, p.width, 1e-9)
        assertEquals(0.02, p.x, 1e-9)
        assertAt(0f, 0f, m.at(p.x, p.y))
        assertAt(1024f, 600f, m.at(p.x + p.width, p.y + p.height))
        assertAt(512f, 300f, m.at(0.5, 0.5))
        // Without distortion: one video pixel is as wide as it is high on the screen.
        val one = m.at(0.5 + 1.0 / 1920, 0.5 + 1.0 / 1080)
        assertEquals(one.first - 512f, one.second - 300f, 0.0001f)
    }

    @Test
    fun `A section shows the part of the video around its focus point, the same part as the poster`() {
        val (p, m) = matrixFor(Crop(0.5, 0.3, 1.5), FillMode.FIT)
        assertEquals(1.5, p.zoom, 1e-9)
        assertTrue("a detail", p.width < 1 && p.height < 1)
        // The poster is this window scaled to the screen; the video's window lands exactly on the screen too.
        assertAt(0f, 0f, m.at(p.x, p.y))
        assertAt(1024f, 600f, m.at(p.x + p.width, p.y + p.height))
        val one = m.at(p.x + 1.0 / 1920, p.y + 1.0 / 1080)
        assertEquals("without distortion", one.first, one.second, 0.0001f)
    }

    @Test
    fun `A portrait clip the platform turns is fitted as it is, one it does not turn is turned by the matrix`() {
        // A portrait clip, 1080×1920 after its rotation of 90°, in fit: 337.5 pixels wide in the middle.
        val window = VideoTransform.Window.WHOLE
        val turned = Matrix().apply { setValues(VideoTransform.values(1024, 600, window, 1080, 1920, turn = 0)) }
        assertAt(343.25f, 0f, turned.at(0.0, 0.0))
        assertAt(680.75f, 600f, turned.at(1.0, 1.0))

        // The texture holds the frames as stored: the matrix turns them by 90° clockwise.
        val unturned = Matrix().apply { setValues(VideoTransform.values(1024, 600, window, 1080, 1920, turn = 90)) }
        // The stored frame's top left corner becomes the top right corner of the upright picture.
        assertAt(680.75f, 0f, unturned.at(0.0, 0.0))
        assertAt(343.25f, 600f, unturned.at(1.0, 1.0))
        assertAt(680.75f, 600f, unturned.at(1.0, 0.0))

        val backwards = Matrix().apply { setValues(VideoTransform.values(1024, 600, window, 1080, 1920, turn = 270)) }
        assertAt(343.25f, 600f, backwards.at(0.0, 0.0))
        assertAt(343.25f, 0f, backwards.at(1.0, 0.0))

        // A landscape clip stored upside down: the corners swap.
        val upsideDown = Matrix().apply { setValues(VideoTransform.values(1024, 600, window, 1920, 1080, turn = 180)) }
        assertAt(1024f, 588f, upsideDown.at(0.0, 0.0))
        assertAt(0f, 12f, upsideDown.at(1.0, 1.0))
    }

    /** Design decision 9 of `rotate-photos`: the own rotation adds to the turn the platform leaves to the matrix. */
    @Test
    fun `An own rotation adds to the platform's turn`() {
        val window = VideoTransform.Window.WHOLE
        val landscape = PhotoEntry("c", "local", "c.mp4", 1920, 1080, 0, 1, 1, 1)
        for (own in listOf(0, 90, 180, 270)) {
            val clip = landscape.copy(turn = own)
            for (platform in listOf(0, 90)) {
                val expected = VideoTransform.values(1024, 600, window, clip.shownWidth, clip.shownHeight, (platform + own) % 360)
                assertArrayEquals("own $own, platform $platform", expected, VideoTransform.valuesFor(1024, 600, window, clip, platform), 0f)
            }
        }
        // A landscape clip the platform shows upright, turned a quarter by the user: portrait in fit, 337.5 wide, and the
        // frame's top left corner at the top right.
        val quarter = Matrix().apply { setValues(VideoTransform.valuesFor(1024, 600, window, landscape.copy(turn = 90), 0)) }
        assertAt(680.75f, 0f, quarter.at(0.0, 0.0))
        assertAt(343.25f, 600f, quarter.at(1.0, 1.0))
        // A portrait clip (stored turned) the platform does not turn, turned a quarter by the user: 180° in all, landscape.
        val portrait = landscape.copy(width = 1080, height = 1920, rotation = 90, turn = 90)
        val both = Matrix().apply { setValues(VideoTransform.valuesFor(1024, 600, window, portrait, 90)) }
        assertAt(1024f, 588f, both.at(0.0, 0.0))
        assertAt(0f, 12f, both.at(1.0, 1.0))
    }

    /** `SurfaceTexture.getTransformMatrix` without a rotation: the vertical flip every texture has. */
    private val flipOnly = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)

    /** … with the rotation of a portrait clip: the axes swapped. */
    private val swapped = floatArrayOf(0f, -1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)

    /** … turned by 180°. */
    private val upsideDown = floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f, 0f, 1f)

    @Test
    fun `The matrix turns the video only where the platform does not`() {
        // Android 5 (the API 21 emulator): the player reports the rotated size, the texture is not turned.
        assertEquals(90, VideoTransform.turn(90, flipOnly, 720, 1280, 720, 1280))
        // Later versions turn the texture.
        assertEquals(0, VideoTransform.turn(90, swapped, 720, 1280, 720, 1280))
        assertEquals(0, VideoTransform.turn(270, swapped, 720, 1280, 720, 1280))
        assertEquals(180, VideoTransform.turn(180, flipOnly, 1280, 720, 1280, 720))
        assertEquals(0, VideoTransform.turn(180, upsideDown, 1280, 720, 1280, 720))
        // Before the first frame: the reported size decides, the platform is assumed to turn.
        assertEquals(0, VideoTransform.turn(90, null, 720, 1280, 720, 1280))
        assertEquals("size before the rotation", 270, VideoTransform.turn(270, null, 720, 1280, 1280, 720))
        // Nothing to turn.
        assertEquals(0, VideoTransform.turn(0, flipOnly, 1280, 720, 1280, 720))
        assertEquals(0, VideoTransform.turn(0, swapped, 1280, 720, 1280, 720))
        assertTrue(VideoTransform.reportsUnrotated(1080, 1920, 1920, 1080))
    }

    @Test
    fun `A square or correctly reported size is never taken as unrotated`() {
        assertFalse(VideoTransform.reportsUnrotated(1920, 1080, 1920, 1080))
        assertFalse(VideoTransform.reportsUnrotated(1080, 1080, 1080, 1080))
        assertFalse(VideoTransform.reportsUnrotated(1080, 1920, 1080, 1920))
    }
}
