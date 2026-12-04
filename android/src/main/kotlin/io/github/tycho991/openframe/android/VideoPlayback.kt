package io.github.tycho991.openframe.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.view.View
import java.io.File
import java.io.FileInputStream

/**
 * The display's `TextureView` as the [VideoScreen] of [VideoLayer]. It is transparent (`alpha` 0) while a video
 * prepares, so that the poster below stays visible, and invisible while no video is on screen. Unlike a `SurfaceView`
 * it fades and slides with the views and stays below the overlays (design decision 4 of `video-support`).
 */
internal class TextureVideoScreen(
    private val view: TextureView,
) : VideoScreen,
    TextureView.SurfaceTextureListener {
    override var listener: VideoScreen.Listener? = null

    private var surface: Surface? = null
    private var pending: ((Surface) -> Unit)? = null
    private val matrix = Matrix()
    private val textureMatrix = FloatArray(16)

    init {
        view.surfaceTextureListener = this
        // Not opaque: in `fit` the transformed video covers only part of the view, and the poster's black borders
        // below it must still be drawn, not skipped as hidden behind an opaque view.
        view.isOpaque = false
    }

    override val width: Int get() = view.width
    override val height: Int get() = view.height

    override fun open(ready: (Surface) -> Unit) {
        // The surface texture is created when the view is first drawn, so the view is visible but transparent.
        view.alpha = 0f
        view.visibility = View.VISIBLE
        val s = surface
        if (s != null) {
            pending = null
            ready(s)
        } else {
            pending = ready
        }
    }

    override fun transform(values: FloatArray) {
        matrix.setValues(values)
        view.setTransform(matrix)
    }

    override fun reveal() {
        view.alpha = 1f
    }

    override fun capture(into: Bitmap): Bitmap? {
        val viewW = view.width
        val viewH = view.height
        if (viewW <= 0 || viewH <= 0 || into.isRecycled) return null
        val w = into.width
        val h = into.height
        // getBitmap gives the texture stretched over the bitmap, without the transform: it is applied here.
        val raw =
            try {
                view.getBitmap(w, h)
            } catch (e: OutOfMemoryError) {
                null
            } ?: return null
        val target =
            if (into.isMutable) {
                into
            } else {
                try {
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                } catch (e: OutOfMemoryError) {
                    raw.recycle()
                    return null
                }
            }
        val m = Matrix(matrix)
        m.preScale(viewW.toFloat() / w, viewH.toFloat() / h)
        m.postScale(w.toFloat() / viewW, h.toFloat() / viewH)
        Canvas(target).apply {
            drawColor(Color.BLACK)
            drawBitmap(raw, m, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        raw.recycle()
        return target
    }

    override fun close() {
        pending = null
        view.alpha = 0f
        view.visibility = View.INVISIBLE
    }

    override fun onSurfaceTextureAvailable(
        texture: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        val s = Surface(texture)
        surface = s
        listener?.resized()
        pending?.let {
            pending = null
            it(s)
        }
    }

    override fun onSurfaceTextureSizeChanged(
        texture: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        listener?.resized()
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        surface?.release()
        surface = null
        listener?.lost()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        texture.getTransformMatrix(textureMatrix)
        listener?.frame(textureMatrix)
    }
}

/**
 * [VideoPlayer] with the framework's `MediaPlayer`, which decodes in Android's media server, not in the app (spec
 * `kiosk-host`). Audio goes to the media stream (`STREAM_MUSIC`) at Android's media volume, without audio focus,
 * and its volume is only ever set to 0 or 1 on the player itself (design decision 7). A new one plays each video.
 */
internal class MediaVideoPlayer : VideoPlayer {
    private val player = MediaPlayer()

    override fun open(
        file: File,
        surface: Surface,
        volume: Float,
        listener: VideoPlayer.Listener,
    ) {
        player.setAudioAttributes(
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build(),
        )
        player.setOnPreparedListener { listener.prepared() }
        player.setOnVideoSizeChangedListener { _, width, height -> listener.videoSize(width, height) }
        player.setOnInfoListener { _, what, _ ->
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) listener.renderingStarted()
            false
        }
        player.setOnCompletionListener { listener.completed() }
        player.setOnErrorListener { _, what, extra ->
            listener.error(what, extra)
            true
        }
        player.setSurface(surface)
        player.setVolume(volume, volume)
        // Through a descriptor: the media server may not read files in the app's own folders by path.
        FileInputStream(file).use { player.setDataSource(it.fd) }
        player.prepareAsync()
    }

    override fun start() = player.start()

    override fun pause() = player.pause()

    override fun setVolume(volume: Float) = player.setVolume(volume, volume)

    override fun release() = player.release()
}
