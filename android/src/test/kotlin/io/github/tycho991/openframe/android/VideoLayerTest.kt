package io.github.tycho991.openframe.android

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.media.MediaPlayer
import android.os.Looper
import android.view.Surface
import android.widget.ImageView
import io.github.tycho991.openframe.core.library.PhotoEntry
import io.github.tycho991.openframe.core.platform.MediaType
import io.github.tycho991.openframe.core.settings.Transition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

/**
 * Spec `video-playback` (design decision 4 of `video-support`): the order in which [SlideRenderer] and [VideoLayer]
 * drive the player and the screen, with a fake player whose callbacks the test sends. Video in the slideshow, Length
 * of a video item (the end is reported), Pause during playback, Next and previous during playback, Playback errors,
 * Resources of playback (one player at a time), No playback while the display is off or dark, Sound of videos.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class VideoLayerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val calls = mutableListOf<String>()

    private inner class FakePlayer(
        val number: Int,
    ) : VideoPlayer {
        lateinit var listener: VideoPlayer.Listener
        var released = false

        override fun open(
            file: File,
            surface: Surface,
            volume: Float,
            listener: VideoPlayer.Listener,
        ) {
            this.listener = listener
            calls += "player$number.open ${file.name} volume $volume"
        }

        override fun start() {
            calls += "player$number.start"
        }

        override fun pause() {
            calls += "player$number.pause"
        }

        override fun setVolume(volume: Float) {
            calls += "player$number.volume $volume"
        }

        override fun release() {
            released = true
            calls += "player$number.release"
        }
    }

    private inner class FakeScreen : VideoScreen {
        override val width = 1024
        override val height = 600
        override var listener: VideoScreen.Listener? = null
        var values: FloatArray? = null

        // A surface without a texture; the fake player never draws into it.
        private val surface = Surface::class.java.getDeclaredConstructor().newInstance()

        override fun open(ready: (Surface) -> Unit) {
            calls += "screen.open"
            ready(surface)
        }

        override fun transform(values: FloatArray) {
            this.values = values
        }

        override fun reveal() {
            calls += "screen.reveal"
        }

        /** The "frame on screen" is red. */
        override fun capture(into: Bitmap): Bitmap? {
            calls += "screen.capture"
            into.eraseColor(Color.RED)
            return into
        }

        override fun close() {
            calls += "screen.close"
        }

        /** A frame reaches the screen, with the texture transform [textureMatrix]. */
        fun frame(textureMatrix: FloatArray = FLIP_ONLY) = listener!!.frame(textureMatrix)
    }

    private class Decoder : AbstractExecutorService() {
        override fun execute(command: Runnable) = command.run()

        override fun shutdown() {}

        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()

        override fun isShutdown() = false

        override fun isTerminated() = false

        override fun awaitTermination(
            timeout: Long,
            unit: TimeUnit,
        ) = true
    }

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val screen = FakeScreen()
    private val reports =
        object : VideoLayer.Reports {
            override fun started(seq: Long) {
                calls += "started $seq"
            }

            override fun ended(seq: Long) {
                calls += "ended $seq"
            }

            override fun failed(seq: Long) {
                calls += "failed $seq"
            }
        }
    private val layer =
        VideoLayer(
            screen,
            {
                assertTrue("at most one player at a time", players.all { it.released })
                FakePlayer(players.size + 1).also { players += it }
            },
            { null },
            reports,
        )
    private val a = view()
    private val b = view()
    private val renderer = SlideRenderer(a, b, {}, decoder = Decoder(), video = layer)
    private val looper get() = shadowOf(Looper.getMainLooper())

    private fun view() = ImageView(RuntimeEnvironment.getApplication()).apply { layout(0, 0, 1024, 600) }

    private fun poster(name: String): File {
        val stream = requireNotNull(javaClass.getResourceAsStream("/fixtures/landscape.jpg"))
        return File(tmp.root, "$name.jpg").also { f -> stream.use { s -> f.outputStream().use { s.copyTo(it) } } }
    }

    private fun entry(
        name: String,
        video: Boolean,
    ) = PhotoEntry(
        PhotoEntry.idFor("local", name),
        "local",
        name,
        1280,
        720,
        0,
        1,
        1,
        1,
        mediaType = if (video) MediaType.VIDEO else MediaType.PHOTO,
        durationMs = if (video) 2_000 else null,
    )

    private val photo = entry("photo.jpg", video = false)
    private val clip = entry("clip.mp4", video = true)
    private val clipFile = File("clip-720p.mp4")

    private fun showPhoto(
        seq: Long,
        entry: PhotoEntry = photo,
    ) {
        renderer.show(entry, poster("p$seq"), 1, seq, Transition.FADE, 1_000)
        looper.idle()
    }

    /** Shows the clip's poster; only the posted swap runs, the fade has not ended yet. */
    private fun startClip(
        seq: Long,
        step: Int = 1,
        posterName: String = "clip",
        item: PhotoEntry = clip,
    ) {
        renderer.show(item, poster(posterName), step, seq, Transition.FADE, 1_000, clipFile)
        looper.runOneTask()
    }

    private fun endTransition() = looper.idleFor(Duration.ofMillis(1_200))

    private fun bitmapOf(view: ImageView): Bitmap? = (view.drawable as? BitmapDrawable)?.bitmap

    /** The clip plays and its first frame is on screen. */
    private fun playClip(seq: Long) {
        startClip(seq)
        endTransition()
        player.listener.prepared()
        player.listener.renderingStarted()
        screen.frame()
        calls.clear()
    }

    @Test
    fun `The video plays after the transition to its poster, appears on its first frame and keeps its last frame`() {
        showPhoto(1)
        startClip(2)
        assertTrue("nothing plays during the transition", calls.isEmpty())
        endTransition()
        assertEquals(listOf("screen.open", "player1.open clip-720p.mp4 volume 0.0"), calls)
        assertTrue("the presentation window is mapped onto the view", screen.values != null)

        player.listener.prepared()
        player.listener.videoSize(1280, 720)
        screen.frame()
        player.listener.renderingStarted()
        // A frame that reaches the screen before the first frame was reported is not revealed.
        assertEquals(listOf("screen.open", "player1.open clip-720p.mp4 volume 0.0", "player1.start", "started 2"), calls)
        screen.frame()
        screen.frame()
        assertEquals("screen.reveal", calls.last())
        assertEquals("revealed once", 1, calls.count { it == "screen.reveal" })

        calls.clear()
        val posterBitmap = bitmapOf(a) ?: bitmapOf(b)
        player.listener.completed()
        assertEquals(listOf("screen.capture", "player1.release", "screen.close", "ended 2"), calls)
        val shown = listOfNotNull(bitmapOf(a), bitmapOf(b)).single()
        assertTrue("the poster's bitmap holds the last frame", shown === posterBitmap && shown.getPixel(10, 10) == Color.RED)
        assertNull(layer.playingId)
    }

    @Test
    fun `Next during playback ends the video at once and starts the transition from the frame on screen`() {
        showPhoto(1)
        playClip(2)
        renderer.show(photo, poster("next"), 1, 3, Transition.FADE, 1_000)
        assertEquals("before the next photo is even decoded", listOf("screen.capture", "player1.release", "screen.close"), calls)
        looper.runOneTask()
        val outgoing = listOfNotNull(bitmapOf(a), bitmapOf(b)).filter { it.getPixel(10, 10) == Color.RED }
        assertEquals("the transition starts from the captured frame", 1, outgoing.size)
        endTransition()
        assertTrue("the video does not continue in the background", calls.none { it.startsWith("ended") || it.contains("start") })
        assertTrue(players.all { it.released })
    }

    @Test
    fun `An error stops the video and reports it, a leaving video reports nothing`() {
        showPhoto(1)
        playClip(2)
        player.listener.error(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0)
        assertEquals(listOf("screen.capture", "player1.release", "screen.close", "failed 2"), calls)

        calls.clear()
        // Not yet on screen: no frame to keep.
        startClip(3)
        endTransition()
        player.listener.error(MediaPlayer.MEDIA_ERROR_UNKNOWN, -1004)
        assertEquals(listOf("screen.open", "player2.open clip-720p.mp4 volume 0.0", "player2.release", "screen.close", "failed 3"), calls)

        calls.clear()
        player.listener.completed()
        assertTrue("callbacks of a released player are ignored", calls.isEmpty())
    }

    @Test
    fun `Pause holds the video and resume continues it, also before it was prepared`() {
        showPhoto(1)
        layer.setPaused(true)
        startClip(2)
        endTransition()
        player.listener.prepared()
        assertTrue("prepared but held", calls.none { it.endsWith("start") })
        layer.setPaused(false)
        assertEquals("player1.start", calls.last())
        player.listener.renderingStarted()
        screen.frame()

        calls.clear()
        layer.setPaused(true)
        layer.setPaused(false)
        assertEquals(listOf("player1.pause", "player1.start"), calls)
    }

    @Test
    fun `Resting stops the video, and the item shown again on wake plays from its start`() {
        showPhoto(1)
        playClip(2)
        layer.setHeld(true)
        assertEquals(listOf("screen.capture", "player1.release", "screen.close"), calls)
        layer.setHeld(false)
        assertEquals("waits for the core to show the item again", 3, calls.size)

        calls.clear()
        startClip(3, step = 0)
        endTransition()
        assertEquals(listOf("screen.open", "player2.open clip-720p.mp4 volume 0.0"), calls)
        player.listener.prepared()
        player.listener.renderingStarted()
        assertEquals("started 3", calls.last())

        // The item comes again while the display is still resting: it plays when the resting ends.
        layer.setHeld(true)
        calls.clear()
        startClip(4, step = 0)
        endTransition()
        assertTrue("no playback while resting", calls.isEmpty())
        layer.setHeld(false)
        assertEquals(listOf("screen.open", "player3.open clip-720p.mp4 volume 0.0"), calls)
    }

    @Test
    fun `A new display size of the playing video changes the poster below it without playing it again`() {
        showPhoto(1)
        playClip(2)
        startClip(3, step = 0, posterName = "clip-new-size")
        endTransition()
        assertTrue("no capture, no new player", calls.isEmpty())
        player.listener.completed()
        assertEquals("reported with the newest slide", "ended 3", calls.last())

        calls.clear()
        startClip(4, step = 0, posterName = "clip-other-size")
        endTransition()
        assertTrue("an ended video is not played again for a new size", calls.isEmpty())

        startClip(5, step = 1)
        endTransition()
        assertEquals("the only item again by a step plays again", "player2.open clip-720p.mp4 volume 0.0", calls.last())
    }

    /** Spec `slideshow-display` › Current part of the photo on screen › Video playing turned (`rotate-photos`). */
    @Test
    fun `Turning the playing video applies the new transform without starting over`() {
        showPhoto(1)
        playClip(2)
        assertTrue(screen.values!!.contentEquals(VideoTransform.values(1024, 600, VideoTransform.Window.WHOLE, 1280, 720, turn = 0)))
        startClip(3, step = 0, posterName = "clip-turned", item = clip.copy(turn = 180))
        endTransition()
        assertTrue(
            "upside down from now on",
            screen.values!!.contentEquals(VideoTransform.values(1024, 600, VideoTransform.Window.WHOLE, 1280, 720, turn = 180)),
        )
        // A quarter: the shown picture is portrait, 720×1280.
        startClip(4, step = 0, posterName = "clip-quarter", item = clip.copy(turn = 90))
        endTransition()
        assertTrue(screen.values!!.contentEquals(VideoTransform.values(1024, 600, VideoTransform.Window.WHOLE, 720, 1280, turn = 90)))
        assertTrue("the same player goes on, nothing opened again", calls.none { it.contains(".open") })
        assertEquals(1, players.size)
        player.listener.completed()
        assertEquals("ended 4", calls.last())
    }

    @Test
    fun `Sound follows the setting, also during playback`() {
        showPhoto(1)
        playClip(2)
        layer.setSound(true)
        assertEquals(listOf("player1.volume 1.0"), calls)
        showPhoto(3)
        calls.clear()
        startClip(4)
        endTransition()
        assertEquals("player2.open clip-720p.mp4 volume 1.0", calls.last())
    }

    /** Spec `video-playback` › Presentation of a video › Portrait clip on a landscape frame. */
    @Test
    fun `A portrait clip is turned by the matrix where the platform does not turn it, before it is shown`() {
        val portrait = clip.copy(width = 720, height = 1280, rotation = 90)
        val plain = VideoTransform.values(1024, 600, VideoTransform.Window.WHOLE, 720, 1280, turn = 0)
        val turned = VideoTransform.values(1024, 600, VideoTransform.Window.WHOLE, 720, 1280, turn = 90)
        showPhoto(1)
        startClip(2, item = portrait)
        endTransition()
        assertTrue("assumed turned by the platform until a frame says otherwise", screen.values!!.contentEquals(plain))
        player.listener.prepared()
        player.listener.videoSize(720, 1280)
        player.listener.renderingStarted()
        // Android 5: the texture of the first frame is not turned. The matrix turns it, the frame after is shown.
        screen.frame(FLIP_ONLY)
        assertTrue(screen.values!!.contentEquals(turned))
        assertTrue("not shown with the old matrix", calls.none { it == "screen.reveal" })
        screen.frame(FLIP_ONLY)
        assertEquals("screen.reveal", calls.last())
        assertTrue(screen.values!!.contentEquals(turned))

        // A platform that turns the texture: shown on its first frame, without a turn of its own.
        showPhoto(3)
        calls.clear()
        startClip(4, item = portrait)
        endTransition()
        player.listener.prepared()
        player.listener.renderingStarted()
        screen.frame(SWAPPED)
        assertEquals("screen.reveal", calls.last())
        assertTrue(screen.values!!.contentEquals(plain))
    }

    @Test
    fun `Clear and release end the player without keeping a frame`() {
        showPhoto(1)
        playClip(2)
        renderer.clear()
        assertEquals(listOf("player1.release", "screen.close"), calls)
        playClip(3)
        renderer.release()
        assertEquals(listOf("player2.release", "screen.close"), calls)
        assertTrue(players.all { it.released })
    }
}

/** `SurfaceTexture.getTransformMatrix` of a texture that is not turned: only the vertical flip. */
private val FLIP_ONLY = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)

/** … of a texture the platform turns by 90°. */
private val SWAPPED = floatArrayOf(0f, -1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
