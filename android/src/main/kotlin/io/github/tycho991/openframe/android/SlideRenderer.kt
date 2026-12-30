package io.github.tycho991.openframe.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import io.github.tycho991.openframe.core.library.PhotoEntry
import io.github.tycho991.openframe.core.settings.Transition
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Shows photos with two stacked `ImageView`s. Decoding happens on a thread of its own, only the pre-rendered display
 * size. The display size already is the part of the photo the frame shows; the fill mode and the section change only
 * the rendered files. [BitmapFit] scales each decoded bitmap down to the size of the views and pads it to their aspect
 * ratio with black pixels, so the borders are part of the bitmap and fade with it, and the views have no background.
 * There are at most two bitmaps: the current and the next.
 * Transitions run through `ViewPropertyAnimator`. Deliberately without `withLayer()`: an `ImageView` without a
 * background does not overlap itself, so `alpha` and `translationX` need no
 * hardware layer. The layer cost about every fifth vsync on the Frameo (measured: 22 % missed
 * with it, 2 to 4 % without).
 * Every swap is reported to [onSwap] the moment it starts, so that what belongs to a photo (its caption) changes
 * with it and not when the state changes, which can come before the photo is decoded.
 *
 * A video item shows its poster the same way; when its transition has ended, [video] plays it over the poster. When
 * it leaves the screen or has ended, the frame on screen is copied into the poster's bitmap (decoded mutable for
 * that), so the next transition starts from it and there are still at most two bitmaps.
 */
class SlideRenderer(
    private var front: ImageView,
    private var back: ImageView,
    /** A photo could not be decoded. */
    private val onUndecodable: (PhotoEntry) -> Unit,
    /** Decodes the bitmaps; a test passes one that runs at once or when it says. */
    private val decoder: ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, "decode").apply { priority = Thread.NORM_PRIORITY - 1 } },
    /** Plays videos over their posters; `null` shows only the posters. */
    private val video: VideoLayer? = null,
    /** The swap to the slide `seq` starts: animated over `durationMs`, or at once. */
    private val onSwap: (seq: Long, animated: Boolean, durationMs: Long) -> Unit = { _, _, _ -> },
) {
    /** The video to play when the transition to its poster has ended. */
    private class VideoStart(
        val photo: PhotoEntry,
        val file: File,
        val seq: Long,
    )

    private class Decoded(
        val photo: PhotoEntry,
        val file: File,
        val bitmap: Bitmap,
        /** What the bitmap was scaled for. */
        val target: Target,
    )

    private val main = Handler(Looper.getMainLooper())
    private var current: Decoded? = null
    private var preloaded: Decoded? = null
    private var preloading: Pair<String, File>? = null
    private var generation = 0L
    private var animating = false
    private var pendingOld: Decoded? = null
    private var lastNext: Pair<PhotoEntry, File>? = null
    private var videoStart: VideoStart? = null

    /** A [preload] or a [refit] came during a transition; [done] runs it afterwards, instead of polling. */
    private var preloadPending = false
    private var refitPending = false

    /**
     * Raised by [clear], so that a decode of [preload] that ends after it is dropped; [generation] is raised by [show] and
     * [clear], never by [refit], which must not drop a change under way (spec `slideshow-display`, "New view size during
     * a change").
     */
    private var clears = 0L

    /** [release] ran: nothing is decoded any more. */
    private var released = false

    /** The photo decoded ahead, for tests. */
    internal val preloadedId: String? get() = preloaded?.photo?.id

    /** The photo on screen, for tests. */
    internal val currentId: String? get() = current?.photo?.id

    /** The size of the views at the moment: bitmaps are scaled down to it, see [BitmapFit]. */
    private data class Target(
        val width: Int,
        val height: Int,
    )

    private fun target() = Target(front.width, front.height)

    init {
        // The black borders are part of the bitmaps (BitmapFit), so a fade blends them too; a background of the views
        // instead would make them overlap themselves and need a layer for `alpha`.
        for (view in listOf(front, back)) view.scaleType = ImageView.ScaleType.FIT_CENTER
        // A new size, for example after switching the frame's orientation, needs bitmaps scaled for it.
        val onResize =
            View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) main.post { refit() }
            }
        front.addOnLayoutChangeListener(onResize)
        back.addOnLayoutChangeListener(onResize)
        video?.frameHolder = ::holdFrame
    }

    /**
     * Shows [photo], the slide [seq], with the transition [transition]. [step] +1 comes from the right, -1 from the
     * left. For a video, [file] is its poster and [video] the file to play after the transition; a new display size
     * of the video playing ([VideoLayer.continues]) changes the poster below it and does not play it again.
     */
    fun show(
        photo: PhotoEntry,
        file: File,
        step: Int,
        seq: Long,
        transition: Transition,
        durationMs: Long,
        video: File? = null,
    ) {
        if (released) return
        val layer = this.video
        val start =
            if (layer != null && video != null && layer.continues(photo, video, step)) {
                layer.update(photo, seq)
                null
            } else {
                // Next, previous or a new item: the video ends at once, its frame on screen stays for the transition.
                leaveVideo()
                video?.let { VideoStart(photo, it, seq) }
            }
        val gen = ++generation
        val ready = preloaded?.takeIf { it.photo.id == photo.id && it.photo.version == photo.version && it.file == file }
        if (ready != null) {
            preloaded = null
            swapTo(ready, step, seq, transition, durationMs, start)
            return
        }
        // Not decoded ahead, for example after swiping back: decode now.
        preloaded?.bitmap?.recycle()
        preloaded = null
        val target = target()
        decoder.execute {
            val bitmap = decode(file, target, photo.isVideo)
            main.post {
                if (gen != generation || released) {
                    bitmap?.recycle()
                } else if (bitmap == null) {
                    onUndecodable(photo)
                } else {
                    swapTo(Decoded(photo, file, bitmap, target), step, seq, transition, durationMs, start)
                }
            }
        }
    }

    /** Decodes the next photo ahead so that the transition starts without waiting. */
    fun preload(next: Pair<PhotoEntry, File>?) {
        if (next == null || released) return
        lastNext = next
        val (photo, file) = next
        if (preloaded?.photo?.id == photo.id && preloaded?.file == file) return
        if (preloading == photo.id to file) return
        // At most two bitmaps: during a transition both are in use. The end of the transition decodes it.
        if (animating) {
            preloadPending = true
            return
        }
        preloaded?.bitmap?.recycle()
        preloaded = null
        preloading = photo.id to file
        val target = target()
        val clearsAtStart = clears
        decoder.execute {
            val bitmap = decode(file, target, photo.isVideo)
            main.post {
                if (released || clears != clearsAtStart) {
                    bitmap?.recycle()
                    return@post
                }
                preloading = null
                if (bitmap == null) return@post
                if (current?.photo?.id == photo.id) {
                    bitmap.recycle()
                } else {
                    preloaded?.bitmap?.recycle()
                    preloaded = Decoded(photo, file, bitmap, target)
                }
            }
        }
    }

    /**
     * The views changed their size: the shown photo and the one decoded ahead are decoded again for it.
     * A running transition is waited for. A [show] under way goes on; its photo is refitted when it comes ([swapTo]).
     */
    private fun refit() {
        if (released) return
        val shown = current ?: return
        val target = target()
        if (shown.target == target) return
        if (animating) {
            refitPending = true
            return
        }
        preloaded?.bitmap?.recycle()
        preloaded = null
        preloading = null
        decoder.execute {
            val bitmap = decode(shown.file, target, shown.photo.isVideo)
            main.post {
                if (bitmap == null || released || current !== shown || animating) {
                    bitmap?.recycle()
                    return@post
                }
                val replacement = Decoded(shown.photo, shown.file, bitmap, target)
                current = replacement
                front.setImageBitmap(bitmap)
                shown.bitmap.recycle()
                preload(lastNext)
            }
        }
    }

    /**
     * Shows nothing any more, for example in the empty state. A transition cancelled halfway leaves nothing behind:
     * its old bitmap is recycled, and the views are back at their place, opaque and on the same level. A decode that
     * ends afterwards is dropped.
     */
    fun clear() {
        generation++
        clears++
        videoStart = null
        video?.clear()
        // cancel() does not run withEndAction, so what done() would do happens here.
        front.animate().cancel()
        back.animate().cancel()
        animating = false
        pendingOld?.let { if (it !== current) it.bitmap.recycle() }
        pendingOld = null
        front.setImageDrawable(null)
        back.setImageDrawable(null)
        current?.bitmap?.recycle()
        preloaded?.bitmap?.recycle()
        current = null
        preloaded = null
        preloading = null
        preloadPending = false
        refitPending = false
        for (view in listOf(front, back)) {
            view.translationX = 0f
            view.alpha = 1f
            view.translationZ = 0f
        }
    }

    /**
     * Ends the renderer with its activity: no decode starts afterwards, so none can be refused on the main thread, and
     * one still running ends on its own and is dropped.
     */
    fun release() {
        released = true
        clear()
        video?.release()
        main.removeCallbacksAndMessages(null)
        decoder.shutdown()
    }

    private fun swapTo(
        next: Decoded,
        step: Int,
        seq: Long,
        transition: Transition,
        durationMs: Long,
        start: VideoStart?,
    ) {
        // A running transition is completed before the next one begins. cancel() does not trigger withEndAction.
        if (animating) {
            front.animate().cancel()
            back.animate().cancel()
            done(pendingOld)
        }
        // Set after completing the running transition, which starts the video of its own item.
        if (start != null) videoStart = start
        back.setImageBitmap(next.bitmap)
        back.translationX = 0f
        back.alpha = 1f
        val old = current
        current = next
        val width = front.width.toFloat().coerceAtLeast(1f)
        val instant = transition == Transition.NONE || durationMs <= 0 || old == null
        onSwap(seq, !instant, if (instant) 0 else durationMs)
        // Decoded for a size the views no longer have: decoded again once it is on screen.
        val stale = next.target != target()
        if (instant) {
            raiseBack()
            exchangeViews()
            finishSwap(old)
            startVideo()
            if (stale) refit()
            return
        }
        if (stale) refitPending = true
        animating = true
        pendingOld = old
        when (transition) {
            Transition.FADE -> {
                back.alpha = 0f
                raiseBack()
                back
                    .animate()
                    .alpha(1f)
                    .setDuration(durationMs)
                    .withEndAction { done(old) }
                    .start()
            }

            Transition.SLIDE -> {
                val direction = if (step < 0) -1f else 1f
                back.translationX = width * direction
                raiseBack()
                back
                    .animate()
                    .translationX(0f)
                    .setDuration(durationMs)
                    .withEndAction { done(old) }
                    .start()
                front
                    .animate()
                    .translationX(-width * direction)
                    .setDuration(durationMs)
                    .start()
            }

            Transition.NONE -> {
                Unit
            }
        }
    }

    private fun done(old: Decoded?) {
        animating = false
        pendingOld = null
        exchangeViews()
        finishSwap(old)
        startVideo()
        // What came during the transition, posted: a swapTo that ends the transition itself finishes first, so the photo
        // it shows is not decoded twice.
        if (preloadPending || refitPending) {
            main.post {
                val refitting = refitPending
                val preloading = preloadPending
                refitPending = false
                preloadPending = false
                if (refitting) refit()
                if (preloading) preload(lastNext)
            }
        }
    }

    /** The transition to a video's poster has ended: the video plays over it. */
    private fun startVideo() {
        val start = videoStart ?: return
        videoStart = null
        if (current?.photo?.id == start.photo.id) video?.play(start.photo, start.file, start.seq)
    }

    /** The video ends at once; the frame on screen stays in the current view. */
    private fun leaveVideo() {
        videoStart = null
        video?.leave()
    }

    /**
     * Lets [capture] copy the frame on screen into the bitmap of the current photo (the video's poster). A new bitmap
     * from it replaces the poster's, which is recycled.
     */
    private fun holdFrame(capture: (Bitmap) -> Bitmap?) {
        val shown = current ?: return
        if (shown.bitmap.isRecycled) return
        // During a transition the current photo is in the back view, which becomes the front at its end.
        val view = if (animating) back else front
        val bitmap = capture(shown.bitmap) ?: return
        if (bitmap === shown.bitmap) {
            view.invalidate()
            return
        }
        current = Decoded(shown.photo, shown.file, bitmap, shown.target)
        view.setImageBitmap(bitmap)
        shown.bitmap.recycle()
    }

    /** The back view to the front, but below the overlays (their translationZ is higher). */
    private fun raiseBack() {
        back.translationZ = 1f
        front.translationZ = 0f
    }

    private fun exchangeViews() {
        val t = front
        front = back
        back = t
    }

    /** Clears the back view and releases the old bitmap. */
    private fun finishSwap(old: Decoded? = null) {
        back.setImageDrawable(null)
        back.alpha = 0f
        back.translationX = 0f
        front.alpha = 1f
        front.translationX = 0f
        if (old != null && old !== current) old.bitmap.recycle()
    }

    /**
     * The photo from [file], scaled down for [target]. `null` if it cannot be decoded. A video's poster is [mutable], so
     * that the frame on screen can be drawn into it at the end ([holdFrame]).
     */
    private fun decode(
        file: File,
        target: Target,
        mutable: Boolean,
    ): Bitmap? =
        try {
            BitmapFactory
                .decodeFile(
                    file.path,
                    BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                        inMutable = mutable
                    },
                )?.let { BitmapFit.forView(it, target.width, target.height) }
        } catch (e: OutOfMemoryError) {
            null
        }
}
