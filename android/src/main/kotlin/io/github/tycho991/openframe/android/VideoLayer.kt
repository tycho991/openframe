package io.github.tycho991.openframe.android

import android.graphics.Bitmap
import android.util.Log
import android.view.Surface
import io.github.tycho991.openframe.core.library.PhotoEntry
import io.github.tycho991.openframe.core.library.Presentation
import java.io.File
import kotlin.math.abs
import kotlin.math.min

/**
 * Plays the video of the item on screen over its poster (design decision 4 of `video-support`, spec `video-playback`).
 * [SlideRenderer] shows the poster with the normal transition and calls [play] when the transition has ended. The
 * player then prepares the file on the [screen]'s surface, the [screen] maps the presentation window onto the view
 * ([VideoTransform]), and the first frame that reached the screen after `MEDIA_INFO_VIDEO_RENDERING_START` makes it
 * visible over the poster. When the video leaves the screen or has ended, the frame on screen is copied into the
 * poster's bitmap through [frameHolder], the screen is hidden and the player released, so the next transition starts
 * from that frame. There is at most one player at a time.
 *
 * Pause holds the player ([setPaused]); a resting slideshow ([setHeld]: display off or dark) stops it, and the core
 * emits the item again on wake, which plays it from its start. Everything runs on the main thread.
 */
class VideoLayer(
    private val screen: VideoScreen,
    private val newPlayer: () -> VideoPlayer,
    /** The part of the picture the frame shows, as for the poster; `null` shows the whole picture. */
    private val presentation: (PhotoEntry) -> Presentation?,
    private val reports: Reports,
) {
    /** What the layer tells the core, with the seq of the slide on screen ([FrameCore.videoStarted] and so on). */
    interface Reports {
        fun started(seq: Long)

        fun ended(seq: Long)

        fun failed(seq: Long)
    }

    private enum class Phase {
        /** Waits for the surface, or for the slideshow to stop resting. */
        WAITING,

        /** The player prepares, or is prepared and waits for the end of a pause. */
        PREPARING,

        /** The player was started; a pause holds it. */
        PLAYING,
        ENDED,
        FAILED,

        /** Stopped while the slideshow rests; only a new [play] starts it again. */
        STOPPED,
    }

    private inner class Run(
        var photo: PhotoEntry,
        val file: File,
        var seq: Long,
    ) : VideoPlayer.Listener {
        var phase = Phase.WAITING
        var player: VideoPlayer? = null

        /** The screen was opened for it and is not closed yet. */
        var opened = false
        var prepared = false
        var renderingStarted = false
        var revealed = false
        var reportedWidth = photo.width
        var reportedHeight = photo.height

        /** The surface texture's transform of the latest frame, `null` before the first. */
        var textureMatrix: FloatArray? = null

        /** The turn the matrix on screen adds ([VideoTransform.turn]). */
        var turn = 0

        private val live get() = run === this && player != null

        override fun prepared() {
            if (!live) return
            prepared = true
            if (!paused) start(this)
        }

        override fun videoSize(
            width: Int,
            height: Int,
        ) {
            if (!live || width <= 0 || height <= 0) return
            // For the device test of rotated clips (design decision 4, Rotation).
            Log.i(TAG, "Video size ${width}x$height reported, ${photo.width}x${photo.height} and ${photo.rotation}° in the index")
            reportedWidth = width
            reportedHeight = height
            applyTransform()
        }

        override fun renderingStarted() {
            if (!live || renderingStarted) return
            renderingStarted = true
            reports.started(seq)
        }

        override fun completed() {
            if (!live) return
            end(this, capture = true)
            phase = Phase.ENDED
            reports.ended(seq)
        }

        override fun error(
            what: Int,
            extra: Int,
        ) {
            if (!live) return
            Log.w(TAG, "Playback failed: what $what, extra $extra")
            fail(this)
        }
    }

    private var run: Run? = null
    private var paused = false
    private var held = false
    private var sound = false

    /**
     * Set by [SlideRenderer]: calls `capture` with the bitmap of the view below, which then holds the frame on screen;
     * `capture` returns the bitmap that holds it (the same, or a new one), or `null` if nothing could be copied.
     */
    var frameHolder: ((capture: (Bitmap) -> Bitmap?) -> Unit)? = null

    /** The item of the running video, for tests. */
    internal val playingId: String? get() = run?.takeIf { it.player != null }?.photo?.id

    init {
        screen.listener =
            object : VideoScreen.Listener {
                override fun frame(textureMatrix: FloatArray) {
                    val r = run ?: return
                    if (r.player == null) return
                    r.textureMatrix = textureMatrix.copyOf()
                    val turn = turnOf(r)
                    if (turn != r.turn) {
                        // The platform does not turn the frames as assumed: the next frame is shown with the new matrix.
                        Log.i(TAG, "The matrix turns the video by $turn° (stored rotation ${r.photo.rotation}°)")
                        applyTransform()
                        return
                    }
                    if (r.renderingStarted && !r.revealed) {
                        r.revealed = true
                        screen.reveal()
                    }
                }

                override fun resized() = applyTransform()

                override fun lost() {
                    val r = run ?: return
                    if (r.player == null) return
                    end(r, capture = false)
                    r.phase = Phase.STOPPED
                }
            }
    }

    /**
     * Whether a `Showing` of [photo] with [video] at [step] goes on with the video of this layer instead of playing it
     * again: the same item at step 0 (a new display size, see [SlideState.Showing]), unless resting stopped it.
     */
    fun continues(
        photo: PhotoEntry,
        video: File,
        step: Int,
    ): Boolean {
        val r = run ?: return false
        return step == 0 && r.photo.id == photo.id && r.file == video && r.phase != Phase.STOPPED
    }

    /** The same item with a new [seq] (and maybe a new section): reports carry it, the transform follows it. */
    fun update(
        photo: PhotoEntry,
        seq: Long,
    ) {
        val r = run ?: return
        r.photo = photo
        r.seq = seq
        applyTransform()
    }

    /** The poster of [photo], the slide [seq], is on screen: plays [video] once from its start. */
    fun play(
        photo: PhotoEntry,
        video: File,
        seq: Long,
    ) {
        clear()
        val r = Run(photo, video, seq)
        run = r
        if (!held) begin(r)
    }

    /** The item leaves the screen: the frame on screen stays in the view below, the player is released. */
    fun leave() {
        val r = run ?: return
        end(r, capture = true)
        run = null
    }

    /** Ends the video without keeping its frame, for example when the slideshow view is cleared. */
    fun clear() {
        val r = run ?: return
        end(r, capture = false)
        run = null
    }

    fun setPaused(paused: Boolean) {
        if (this.paused == paused) return
        this.paused = paused
        val r = run ?: return
        val player = r.player ?: return
        when {
            paused && r.phase == Phase.PLAYING -> guarded(r) { player.pause() }
            !paused && r.phase == Phase.PLAYING -> guarded(r) { player.start() }
            !paused && r.phase == Phase.PREPARING && r.prepared -> start(r)
        }
    }

    /**
     * The slideshow rests (display off or dark): no video plays and no sound is heard. A video that was playing
     * stops and keeps its frame; the core plays it again from its start on wake. One that should start while resting
     * starts when the resting ends.
     */
    fun setHeld(held: Boolean) {
        if (this.held == held) return
        this.held = held
        val r = run ?: return
        if (held) {
            if (r.phase == Phase.WAITING) {
                // Not started yet: it starts when the resting ends.
                if (r.opened) screen.close()
                r.opened = false
                return
            }
            end(r, capture = true)
            r.phase = Phase.STOPPED
        } else if (r.phase == Phase.WAITING) {
            begin(r)
        }
    }

    /** The setting `videoSound`: volume 1 or 0, applied at once to a running video. */
    fun setSound(on: Boolean) {
        sound = on
        val r = run ?: return
        val player = r.player ?: return
        guarded(r) { player.setVolume(volume()) }
    }

    /** The fill mode or the screen changed: the running video follows. */
    fun relayout() = applyTransform()

    fun release() {
        clear()
        screen.listener = null
    }

    private fun begin(r: Run) {
        r.opened = true
        screen.open { surface ->
            if (run !== r || r.phase != Phase.WAITING || held) return@open
            val player = newPlayer()
            r.player = player
            r.phase = Phase.PREPARING
            applyTransform()
            guarded(r) { player.open(r.file, surface, volume(), r) }
        }
    }

    private fun start(r: Run) {
        val player = r.player ?: return
        r.phase = Phase.PLAYING
        guarded(r) { player.start() }
    }

    private fun fail(r: Run) {
        end(r, capture = true)
        r.phase = Phase.FAILED
        reports.failed(r.seq)
    }

    /** Copies the frame on screen into the view below if it is visible, hides the screen, releases the player. */
    private fun end(
        r: Run,
        capture: Boolean,
    ) {
        if (capture && r.revealed) frameHolder?.invoke { into -> screen.capture(into) }
        r.revealed = false
        r.renderingStarted = false
        r.prepared = false
        val player = r.player
        r.player = null
        try {
            player?.release()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Releasing the player failed", e)
        }
        if (r.opened) screen.close()
        r.opened = false
    }

    /** A player call that throws (`IllegalStateException`, `IOException`) counts as a playback error. */
    private inline fun guarded(
        r: Run,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "Playback failed", e)
            if (run === r && r.player != null) fail(r)
        }
    }

    private fun volume() = if (sound) 1f else 0f

    private fun applyTransform() {
        val r = run ?: return
        if (screen.width <= 0 || screen.height <= 0) return
        val p = presentation(r.photo)
        r.turn = turnOf(r)
        screen.transform(
            VideoTransform.valuesFor(
                screen.width,
                screen.height,
                p?.let { VideoTransform.Window(it.x, it.y, it.width, it.height) } ?: VideoTransform.Window.WHOLE,
                r.photo,
                r.turn,
            ),
        )
    }

    private fun turnOf(r: Run) =
        VideoTransform.turn(r.photo.rotation, r.textureMatrix, r.photo.width, r.photo.height, r.reportedWidth, r.reportedHeight)

    private companion object {
        const val TAG = "VideoLayer"
    }
}

/** Where a video is drawn: the `TextureView` of the display ([TextureVideoScreen]), a fake in tests. */
interface VideoScreen {
    val width: Int
    val height: Int

    /** Told about frames, size changes and the loss of the surface. */
    var listener: Listener?

    /** Prepares the screen for a video, still transparent; [ready] gets its surface, at once or once it exists. */
    fun open(ready: (Surface) -> Unit)

    /** The values of the matrix for `Matrix.setValues`, from [VideoTransform]. */
    fun transform(values: FloatArray)

    /** Shows the video over the poster. */
    fun reveal()

    /**
     * Draws the frame on screen into [into] as the view shows it, with black around it. Returns [into], a new bitmap
     * of its size if [into] cannot be drawn into, or `null` if there is no frame.
     */
    fun capture(into: Bitmap): Bitmap?

    /** Hides the screen again; a pending [open] is dropped. */
    fun close()

    interface Listener {
        /** A new frame has reached the screen; [textureMatrix] is its `SurfaceTexture.getTransformMatrix`. */
        fun frame(textureMatrix: FloatArray)

        fun resized()

        /** The surface was destroyed. */
        fun lost()
    }
}

/** The framework's `MediaPlayer` behind a small interface, so that a test can drive its callbacks. */
interface VideoPlayer {
    /** Called on the main thread. */
    interface Listener {
        fun prepared()

        /** The size `onVideoSizeChanged` reports. */
        fun videoSize(
            width: Int,
            height: Int,
        )

        /** `MEDIA_INFO_VIDEO_RENDERING_START`. */
        fun renderingStarted()

        fun completed()

        /** `onError`, including `MEDIA_ERROR_SERVER_DIED`. */
        fun error(
            what: Int,
            extra: Int,
        )
    }

    /** Prepares [file] asynchronously on [surface] at [volume]; [Listener.prepared] follows. */
    fun open(
        file: File,
        surface: Surface,
        volume: Float,
        listener: Listener,
    )

    fun start()

    fun pause()

    fun setVolume(volume: Float)

    fun release()
}

/**
 * The matrix for `TextureView.setTransform` (design decision 4 of `video-support`, spec `video-playback` › Presentation
 * of a video). Without a transform the texture stretches the video over the whole view; the matrix maps the
 * presentation window (`Presentation.of`, the same part as the poster) onto the view, centered and without distortion,
 * as the poster's `FIT_CENTER` does. The rest of the view shows the poster's black borders below.
 *
 * The stored rotation of a video ([PhotoEntry.rotation]) is applied by the platform on most devices: the surface
 * texture's transform turns the frames. Where it does not (Android 5 plays a portrait clip with the rotated size but an
 * unturned texture), the matrix turns them itself ([turn]).
 */
internal object VideoTransform {
    /** The window as fractions of the picture after rotation: left, top, width, height. */
    data class Window(
        val x: Double,
        val y: Double,
        val width: Double,
        val height: Double,
    ) {
        companion object {
            val WHOLE = Window(0.0, 0.0, 1.0, 1.0)
        }
    }

    /**
     * The 3×3 values for a view of [viewWidth]×[viewHeight] showing [window] of a video of [videoWidth]×[videoHeight]
     * (after rotation, as in the index). [turn] (0, 90, 180, 270, clockwise) is the rotation the matrix adds because the
     * texture holds the frames as stored.
     */
    fun values(
        viewWidth: Int,
        viewHeight: Int,
        window: Window,
        videoWidth: Int,
        videoHeight: Int,
        turn: Int = 0,
    ): FloatArray {
        val w = viewWidth.toDouble()
        val h = viewHeight.toDouble()
        // Screen pixels per video pixel, so that the window fits the view.
        val scale = min(w / (window.width * videoWidth), h / (window.height * videoHeight))
        val shownW = window.width * videoWidth * scale
        val shownH = window.height * videoHeight * scale
        // From the picture in fractions (0..1, after rotation) to the view.
        val a = shownW / window.width
        val b = shownH / window.height
        val tx = (w - shownW) / 2 - window.x * a
        val ty = (h - shownH) / 2 - window.y * b
        // From the view, which the texture fills, to the upright picture in fractions (u, v); (u', v') = (x / w, y / h)
        // is the place in the texture.
        val (u, v) =
            when (turn) {
                // A clockwise turn by 90° takes the stored top left corner to the top right: u = 1 - v', v = u'.
                90 -> doubleArrayOf(0.0, -1 / h, 1.0) to doubleArrayOf(1 / w, 0.0, 0.0)

                180 -> doubleArrayOf(-1 / w, 0.0, 1.0) to doubleArrayOf(0.0, -1 / h, 1.0)

                // u = v', v = 1 - u'.
                270 -> doubleArrayOf(0.0, 1 / h, 0.0) to doubleArrayOf(-1 / w, 0.0, 1.0)

                else -> doubleArrayOf(1 / w, 0.0, 0.0) to doubleArrayOf(0.0, 1 / h, 0.0)
            }
        return floatArrayOf(
            (a * u[0]).toFloat(),
            (a * u[1]).toFloat(),
            (a * u[2] + tx).toFloat(),
            (b * v[0]).toFloat(),
            (b * v[1]).toFloat(),
            (b * v[2] + ty).toFloat(),
            0f,
            0f,
            1f,
        )
    }

    /**
     * The values for [photo] with its own rotation (design decision 9 of `rotate-photos`): [window] is in the picture as
     * shown, after the own rotation, and the own rotation adds to [platformTurn], the turn of [turn] the texture still
     * needs. The texture holds either the stored frames or upright ones, and the shown picture is the upright one turned
     * by the own rotation, so the two add up.
     */
    fun valuesFor(
        viewWidth: Int,
        viewHeight: Int,
        window: Window,
        photo: PhotoEntry,
        platformTurn: Int,
    ): FloatArray = values(viewWidth, viewHeight, window, photo.shownWidth, photo.shownHeight, (platformTurn + photo.turn) % 360)

    /**
     * The turn the matrix has to add for a video with the stored [rotation]: none if the platform turns the frames.
     * That is decided by the surface texture's transform of a frame ([textureMatrix]) once there is one. Before it, the
     * size the player reports decides: the size before rotation ([reportsUnrotated]) means the texture is unturned too;
     * otherwise the platform is assumed to turn, and the first frame corrects it.
     */
    fun turn(
        rotation: Int,
        textureMatrix: FloatArray?,
        videoWidth: Int,
        videoHeight: Int,
        reportedWidth: Int,
        reportedHeight: Int,
    ): Int {
        if (rotation !in ROTATIONS || rotation == 0) return 0
        val applied =
            if (textureMatrix != null) {
                textureTurns(rotation, textureMatrix)
            } else {
                !(rotation % 180 == 90 && reportsUnrotated(videoWidth, videoHeight, reportedWidth, reportedHeight))
            }
        return if (applied) 0 else rotation
    }

    /**
     * Whether the surface texture's transform [m] (column-major 4×4, as `SurfaceTexture.getTransformMatrix` gives it)
     * holds the [rotation]. Without one it is a vertical flip, x stays x (m[0] = 1, m[5] = -1, maybe scaled a little by
     * a crop); 90° and 270° swap the axes (m[0] = m[5] = 0), 180° turns x around (m[0] = -1).
     */
    fun textureTurns(
        rotation: Int,
        m: FloatArray,
    ): Boolean =
        when (rotation) {
            90, 270 -> abs(m[0]) < 0.5f && abs(m[5]) < 0.5f
            180 -> m[0] < -0.5f
            else -> true
        }

    /** The player reports the size before rotation: its axes are swapped against the index's (and not square). */
    fun reportsUnrotated(
        videoWidth: Int,
        videoHeight: Int,
        reportedWidth: Int,
        reportedHeight: Int,
    ): Boolean =
        videoWidth != videoHeight &&
            reportedWidth != reportedHeight &&
            (videoWidth > videoHeight) != (reportedWidth > reportedHeight)

    private val ROTATIONS = setOf(0, 90, 180, 270)
}
