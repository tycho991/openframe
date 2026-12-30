package io.github.tycho991.openframe.android

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import io.github.tycho991.openframe.R
import io.github.tycho991.openframe.core.FrameCore
import io.github.tycho991.openframe.core.auth.PairingDisplay
import io.github.tycho991.openframe.core.http.ServerState
import io.github.tycho991.openframe.core.library.PhotoEntry
import io.github.tycho991.openframe.core.library.Presentation
import io.github.tycho991.openframe.core.qr.QrMatrix
import io.github.tycho991.openframe.core.settings.FrameLanguage
import io.github.tycho991.openframe.core.settings.Orientation
import io.github.tycho991.openframe.core.settings.Settings
import io.github.tycho991.openframe.core.settings.Transition
import io.github.tycho991.openframe.core.slideshow.SlideState
import io.github.tycho991.openframe.core.update.InstallRequest
import io.github.tycho991.openframe.core.update.UpdatePhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import android.provider.Settings as AndroidSettings

/**
 * The display on the frame. Gets the core through the binder of the
 * [FrameService] and shows its state, without HTTP. Starts only once
 * the core has loaded settings and library, independent of server and network.
 */
class DisplayActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    private var core: FrameCore? = null
    private var bound = false

    /** `null` in safe mode, where nothing is decoded and the display shows a static notice. */
    private var renderer: SlideRenderer? = null

    /** Plays the videos of the slideshow over their posters; `null` in safe mode. */
    private var videoLayer: VideoLayer? = null

    /** Safe mode, read once in [onCreate] (spec `kiosk-host`, "Safe mode after repeated crashes"). */
    private var safeMode = false
    private lateinit var clock: ClockOverlay
    private lateinit var caption: CaptionOverlay
    private lateinit var loading: TextView
    private lateinit var emptyState: LinearLayout
    private lateinit var emptyBody: TextView
    private lateinit var emptyCode: TextView
    private lateinit var emptyCodeLabel: TextView
    private lateinit var emptyQr: TextView
    private lateinit var hint: LinearLayout
    private lateinit var hintRow: LinearLayout
    private lateinit var hintQr: TextView
    private lateinit var hintName: TextView
    private lateinit var hintAddress: TextView
    private lateinit var hintUpdate: TextView
    private lateinit var hintCode: TextView
    private lateinit var hintCodeBox: View
    private lateinit var hintPause: Button
    private lateinit var dark: View
    private lateinit var gestures: GestureDetector

    /** The window brightness before a dark wake, `null` outside one. */
    private var brightnessBeforeDark: Float? = null

    private var settings: Settings? = null

    /** The orientation last asked of the system, and when (uptime); see [reportWindow]. */
    private var requested: Orientation? = null
    private var requestedAtMs = 0L
    private val settleCheck = Runnable { reportWindow() }

    /** The texts in the frame's language, and the locale they are in; set by [applyLanguage]. */
    private var localized: Resources? = null
    private var shownLocale: Locale? = null
    private var hintVisible = false
    private var showingEmpty = false

    /** Tells the core whether the frame shows pairing; a new one per [attach], so that its first value goes out. */
    private var pairingSync: PairingShownSync? = null
    private var menuOpen = false

    /** The display came back over a system screen from the device menu: the core still ends the display hold. */
    private var releaseSystemScreenHold = false

    /** … and still checks whether openframe is the HOME app. */
    private var checkHomeAfterSystemScreen = false

    /** Between [onResume] and [onPause]: the slideshow is in front. */
    private var resumed = false
    private var arrangedPortrait: Boolean? = null
    private var qrUrl: String? = null
    private var qrImage: Bitmap? = null

    private val hideHint = Runnable { setHintVisible(false) }
    private val reimmerse = Runnable { enterImmersive() }
    private val longPress = Runnable { openDeviceMenu() }

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName,
                binder: IBinder,
            ) {
                val c = (binder as FrameService.LocalBinder).core
                core = c
                finishSystemScreen(c)
                attach(c)
            }

            override fun onServiceDisconnected(name: ComponentName) {
                core = null
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        setContentView(R.layout.activity_display)
        caption = CaptionOverlay(findViewById(R.id.caption), findViewById(R.id.caption_a), findViewById(R.id.caption_b))
        safeMode = (application as FrameApp).health.safe
        val videoView = findViewById<TextureView>(R.id.video)
        // Above the photo views, even the raised one (translationZ 1), and below the overlays.
        videoView.translationZ = VIDEO_Z
        if (!safeMode) {
            val layer =
                VideoLayer(
                    TextureVideoScreen(videoView),
                    ::MediaVideoPlayer,
                    ::presentationOf,
                    object : VideoLayer.Reports {
                        override fun started(seq: Long) {
                            core?.videoStarted(seq)
                        }

                        override fun ended(seq: Long) {
                            core?.videoEnded(seq)
                        }

                        override fun failed(seq: Long) {
                            core?.videoFailed(seq)
                        }
                    },
                )
            videoLayer = layer
            renderer =
                SlideRenderer(
                    findViewById(R.id.photo_a),
                    findViewById(R.id.photo_b),
                    { core?.slideshow?.reportUndecodable(it) },
                    onSwap = caption::swapStarted,
                    video = layer,
                )
        }
        clock = ClockOverlay(this, findViewById(R.id.clock), findViewById(R.id.clock_time), findViewById(R.id.clock_date))
        // The caption stands next to the clock in a shared corner, so it moves with every change of the clock's size.
        findViewById<View>(R.id.clock).addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) main.post { updateCaptionOffsets() }
        }
        loading = findViewById(R.id.loading)
        emptyState = findViewById(R.id.empty_state)
        emptyBody = findViewById(R.id.empty_body)
        emptyCode = findViewById(R.id.empty_code)
        emptyCodeLabel = findViewById(R.id.empty_code_label)
        emptyQr = findViewById(R.id.empty_qr)
        hint = findViewById(R.id.hint)
        hintRow = findViewById(R.id.hint_row)
        hintQr = findViewById(R.id.hint_qr)
        hintName = findViewById(R.id.hint_name)
        hintAddress = findViewById(R.id.hint_address)
        hintUpdate = findViewById(R.id.hint_update)
        hintCode = findViewById(R.id.hint_code)
        hintCodeBox = findViewById(R.id.hint_code_box)
        hintPause = findViewById(R.id.hint_pause)
        hintPause.setOnClickListener { core?.slideshow?.togglePause() }
        applyTypefaces()
        // Overlays are always above the photos, even if the renderer raises the image views.
        for (id in intArrayOf(R.id.loading, R.id.empty_state, R.id.caption, R.id.clock, R.id.hint)) {
            findViewById<View>(id).translationZ = OVERLAY_Z
        }
        dark = findViewById(R.id.dark)
        dark.translationZ = DARK_Z
        gestures = GestureDetector(this, GestureListener())
        arrangeForOrientation()

        @Suppress("DEPRECATION")
        window.decorView.setOnSystemUiVisibilityChangeListener { visibility ->
            // System bars shown: hide them again after a short time.
            if (visibility and View.SYSTEM_UI_FLAG_FULLSCREEN == 0) {
                main.removeCallbacks(reimmerse)
                main.postDelayed(reimmerse, REIMMERSE_MS)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { setHintVisible(false) }
        }
        FrameService.start(this)
        // The display is back, by the system, the user or the restart itself: a restart still waiting would only bring it
        // to the front later, maybe over the device administration or an installation.
        FrameApp.cancelRestart(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        arrangeForOrientation()
        reportWindow()
        // The activity stays through a change of Android's language, which `auto` follows (spec `slideshow-display`,
        // "Change of Android's language").
        val s = settings ?: return
        if (locale(s.language) == shownLocale) return
        applyLanguage(s)
        updateHint()
        updateEmpty()
    }

    /**
     * Tells the core which format the window has (spec `slideshow-display`, "Format the system keeps"; design decision 2
     * of `render-for-window-size`). A window in the requested format is reported at once; one in the other format only
     * once [ORIENTATION_SETTLE_MS] have passed since the request or the start of the display, so that a rotation still
     * under way does not count. Only while the display is attached: a stopped one reports nothing.
     */
    private fun reportWindow() {
        val want = requested ?: return
        val c = core?.takeIf { scope != null } ?: return
        val window =
            if (resources.configuration.orientation ==
                Configuration.ORIENTATION_PORTRAIT
            ) {
                Orientation.PORTRAIT
            } else {
                Orientation.LANDSCAPE
            }
        if (window == want || SystemClock.uptimeMillis() - requestedAtMs >= ORIENTATION_SETTLE_MS) c.reportWindow(want, window)
    }

    override fun onStart() {
        super.onStart()
        // Back in front, the system may still turn the window to the requested format: the settle time starts again.
        requestedAtMs = SystemClock.uptimeMillis()
        if (requested != null) main.postDelayed(settleCheck, ORIENTATION_SETTLE_MS)
        bound = bindService(Intent(this, FrameService::class.java), connection, Context.BIND_AUTO_CREATE)
        clock.start()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        // First, so that nothing below keeps the record open while the slideshow is in front.
        withdrawSystemScreen()
        enterImmersive()
        // Back from the system's screen for modifying system settings: no event reports the permission.
        core?.display?.recheck()
        core?.takeIf { it.ready.value }?.let(::evaluateHomeChoice)
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    /**
     * Opens Android's HOME choice once per installation after an update that lost the HOME preference (spec
     * `kiosk-host`, "HOME choice after an update"; design decisions 6 and 7 of `core-cleanup`). Evaluated while
     * resumed with the core ready: when the core turns ready, in [onResume] and at every change of the display.
     */
    private fun evaluateHomeChoice(c: FrameCore) {
        if (!resumed || !c.ready.value) return
        val app = application as FrameApp
        val store = app.homeChoiceStore
        val installId = app.installId
        val record = HomeChoice.Record.parse(store.read())
        val showing = HomeChoice.displayShowing(resumed, c.display.state.value.on, c.display.dark.value)
        val action =
            HomeChoice.decide(record, installId, c.health.safe, showing) {
                try {
                    app.homeApps().status()
                } catch (e: RuntimeException) {
                    c.log.w("app", "HOME choice waits: the HOME apps could not be read: ${e.message}")
                    null
                }
            }
        when (action) {
            HomeChoice.Action.OPEN -> {
                openHomeChoice(c, store, installId)
            }

            HomeChoice.Action.DROP -> {
                store.write(HomeChoice.Record(installId, done = true).encode())
            }

            HomeChoice.Action.WAIT, HomeChoice.Action.NOTHING -> {}
        }
    }

    /**
     * The record becomes `done` first, so that nothing can open the choice a second time for this installation; only
     * if that write succeeds does the choice open, as a system screen from the device menu (decision 7).
     */
    private fun openHomeChoice(
        c: FrameCore,
        store: HomeChoice.Store,
        installId: String,
    ) {
        if (!store.write(HomeChoice.Record(installId, done = true).encode())) {
            c.log.w("app", "HOME choice not opened: its record could not be written")
            return
        }
        c.systemScreenOpened("home choice")
        c.log.i("app", "Opening Android's HOME choice after the update: no HOME app is chosen")
        try {
            startActivity(HomeChoice.homeIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            // No activity, or a vendor's resolver that refuses the start (SecurityException): nothing opened, so
            // nothing is held; the record stays done.
            c.systemScreenClosed()
            c.log.w("app", "Android's HOME choice could not be opened: ${e.message}")
        }
    }

    /**
     * The slideshow is in front again (design decision 3 of `open-android-settings`): an open system-screen record is
     * withdrawn at once through the app's health, also before the service connection brings the core, so that an end
     * from now on counts as unexplained and a crash restarts the display. The core's part follows when it is there.
     */
    private fun withdrawSystemScreen() {
        val health = (application as FrameApp).health
        if (health.state.value.systemScreenOpen) {
            // A record carried in from the previous run has no hold in this one, and the core's start checked HOME; an
            // expired one ended its hold already, so releasing would end another, such as the installation dialog's.
            val openedHere = health.systemScreenOpenedInThisRun
            releaseSystemScreenHold = releaseSystemScreenHold || (openedHere && health.systemScreenValid())
            checkHomeAfterSystemScreen = checkHomeAfterSystemScreen || openedHere
            health.cancelSystemScreen()
        }
        core?.let(::finishSystemScreen)
    }

    /** Ends the display hold of the system screen and logs when openframe is no longer the HOME app (decision 6). */
    private fun finishSystemScreen(core: FrameCore) {
        if (releaseSystemScreenHold) core.systemScreenClosed()
        if (checkHomeAfterSystemScreen) BootReceiver.logHome(this)
        releaseSystemScreenHold = false
        checkHomeAfterSystemScreen = false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersive()
    }

    override fun onStop() {
        main.removeCallbacks(settleCheck)
        clock.stop()
        scope?.cancel()
        scope = null
        pairingSync?.send(false)
        // A pending auto-hide of the hint still hides it, but tells the core nothing until the next attach.
        pairingSync = null
        if (bound) unbindService(connection)
        bound = false
        renderer?.clear()
        super.onStop()
    }

    override fun onDestroy() {
        renderer?.release()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /**
     * As the HOME launcher the Back button leads nowhere, it only closes the hint.
     * From API 33 through the OnBackInvokedCallback in onCreate; below that there is only this way without AndroidX.
     */
    @SuppressLint("GestureBackNavigation")
    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            setHintVisible(false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // Touches keep a woken display on at night; the core throttles them.
        core?.display?.userActivity()
        // A touch on the black display of a dark wake only wakes it, as the power button would.
        if (dark.visibility == View.VISIBLE) return true
        // A 3-second press in a corner opens the device menu.
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                if (inCorner(event.x, event.y)) main.postDelayed(longPress, CORNER_PRESS_MS)
            }

            MotionEvent.ACTION_MOVE -> {
                val slop = ViewConfiguration.get(this).scaledTouchSlop
                if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) main.removeCallbacks(longPress)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacks(longPress)
            }
        }
        if (!menuOpen) gestures.onTouchEvent(event)
        return super.dispatchTouchEvent(event)
    }

    private var downX = 0f
    private var downY = 0f

    private fun inCorner(
        x: Float,
        y: Float,
    ): Boolean {
        val w = window.decorView.width
        val h = window.decorView.height
        val cx = w * CORNER_FRACTION
        val cy = h * CORNER_FRACTION
        return (x < cx || x > w - cx) && (y < cy || y > h - cy)
    }

    private fun attach(core: FrameCore) {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope?.cancel()
        scope = s
        pairingSync = PairingShownSync(core.pairing::setShownOnFrame)
        s.launch {
            // Wait only for the core, not for server or network.
            core.ready.filter { it }.first()
            launch { core.settings.settings.collect(::applySettings) }
            val renderer = renderer
            if (renderer == null) {
                showSafeMode()
            } else {
                // GpuProbe and the slideshow only outside safe mode.
                launch { core.transitions.judgementDue.collect { if (it) judgeTransitions(core) } }
                launch { core.slideshow.state.collect(::render) }
                launch { core.caption.collect(caption::update) }
                launch { core.slideshow.nextUp.collect { renderer.preload(it) } }
                videoLayer?.let { layer ->
                    // The video follows the format the frame shows in, as the photos do (design decision 3 of
                    // `render-for-window-size`).
                    launch { core.shownOrientation.drop(1).collect { layer.relayout() } }
                    // Pause holds the video; while the display is off or dark it stops (spec `video-playback`).
                    launch { core.slideshow.paused.collect(layer::setPaused) }
                    launch { core.slideshow.resting.collect(layer::setHeld) }
                }
            }
            launch { core.slideshow.paused.collect { updateHint() } }
            launch { core.update.state.collect { updateHint() } }
            launch { followDark(core.display.dark) }
            // Emits the current values at once, so the HOME choice is evaluated as soon as the core is ready.
            launch { combine(core.display.state, core.display.dark) { _, _ -> }.collect { evaluateHomeChoice(core) } }
            launch {
                combine(core.settings.localOnly, core.serverState) { _, _ -> }.collect {
                    syncPairingShown()
                    updateHint()
                    updateEmpty()
                }
            }
            launch {
                combine(core.pairing.display, core.clients.clients) { display, _ -> display }
                    .collect { display ->
                        // On request from the web UI the hint with the code stays up, also one that a tap opened (spec
                        // `admin-access`, "Requested code in an open hint").
                        if (display.requested && (!hintVisible || hintAutoHides)) setHintVisible(true, autoHide = false)
                        if (!display.requested && hintVisible && !hintAutoHides) setHintVisible(false)
                        syncPairingShown()
                        updateHint()
                        updateEmpty()
                    }
            }
        }
    }

    /**
     * During a dark wake black above everything at the lowest window brightness: the display is on only to get the
     * network back (spec `display-schedule`, Dark wake for the network). `0f` would mean off on some devices.
     */
    internal suspend fun followDark(flow: Flow<Boolean>) {
        flow.collect { on ->
            dark.visibility = if (on) View.VISIBLE else View.GONE
            val attributes = window.attributes
            if (on) {
                if (brightnessBeforeDark == null) brightnessBeforeDark = attributes.screenBrightness
                attributes.screenBrightness = DARK_BRIGHTNESS
            } else {
                attributes.screenBrightness = brightnessBeforeDark ?: return@collect
                brightnessBeforeDark = null
            }
            window.attributes = attributes
        }
    }

    /** Measures what a crossfade costs this display while the first photo is up; the best of three runs counts. */
    private suspend fun judgeTransitions(core: FrameCore) {
        delay(JUDGE_DELAY_MS)
        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val frameMs =
            withContext(Dispatchers.Default) {
                (1..3)
                    .mapNotNull {
                        GpuProbe.fadeFrameMs(
                            maxOf(metrics.widthPixels, metrics.heightPixels),
                            minOf(metrics.widthPixels, metrics.heightPixels),
                        )
                    }.minOrNull()
            }
        val refresh = windowManager.defaultDisplay.refreshRate.takeIf { it > 1f } ?: 60f
        core.transitions.judge(frameMs, 1000f / refresh)
    }

    private fun applySettings(s: Settings) {
        val previous = settings
        settings = s
        applyLanguage(s)
        if (requested != s.orientation) {
            requested = s.orientation
            requestedAtMs = SystemClock.uptimeMillis()
            requestedOrientation =
                if (s.orientation == Orientation.LANDSCAPE) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                }
            main.removeCallbacks(settleCheck)
            main.postDelayed(settleCheck, ORIENTATION_SETTLE_MS)
        }
        reportWindow()
        caption.apply(s.caption)
        videoLayer?.setSound(s.videoSound)
        if (previous?.fillMode != s.fillMode) videoLayer?.relayout()
        updateCaptionOffsets()
        updateHint()
        updateEmpty()
    }

    /** The texts and the clock in the language of [s]; the hint and the empty state are filled by their own updates. */
    private fun applyLanguage(s: Settings) {
        val locale = locale(s.language)
        if (locale != shownLocale) {
            shownLocale = locale
            localized = localizedResources(locale)
            loading.text = text(R.string.loading)
            findViewById<TextView>(R.id.empty_title).text = text(if (safeMode) R.string.safe_title else R.string.empty_title)
            emptyCodeLabel.text = text(R.string.pairing_code)
            findViewById<TextView>(R.id.hint_code_label).text = text(R.string.pairing_code)
            emptyQr.text = text(R.string.qr_scan)
            hintQr.text = text(R.string.qr_scan)
        }
        clock.apply(s.clock, locale)
    }

    private fun render(state: SlideState) {
        val s = settings ?: return
        showingEmpty = state == SlideState.Empty
        loading.visibility = if (state == SlideState.Loading) View.VISIBLE else View.GONE
        emptyState.visibility = if (showingEmpty) View.VISIBLE else View.GONE
        when (state) {
            is SlideState.Showing -> {
                // A display that could not keep up with the transitions gets instant changes, the setting stays as it is.
                val transition = if (core?.transitions?.cut?.value == true) Transition.NONE else s.transition
                renderer?.show(
                    state.photo,
                    state.file,
                    state.step,
                    state.seq,
                    transition,
                    s.transitionDurationMs.toLong(),
                    state.video,
                )
            }

            SlideState.Empty -> {
                renderer?.clear()
                caption.clear()
            }

            SlideState.Loading -> {
                Unit
            }
        }
        syncPairingShown()
        updateEmpty()
    }

    /**
     * The part of [photo] the frame shows, computed as the render cache does for the poster, so that the video shows
     * the same part (spec `video-playback` › Presentation of a video), in the picture as shown after its own rotation.
     */
    private fun presentationOf(photo: PhotoEntry): Presentation? {
        val c = core ?: return null
        val s = settings ?: return null
        return Presentation.of(photo.shownWidth, photo.shownHeight, c.shownScreen(), photo.crop, s.fillMode)
    }

    /** Tells the core whether the hint or the empty state shows pairing now ([pairingShownOnFrame]). */
    private fun syncPairingShown() {
        val c = core ?: return
        pairingSync?.send(
            pairingShownOnFrame(
                localOnly = c.settings.localOnly.value,
                hintVisible = hintVisible,
                showingEmpty = showingEmpty,
                noClients =
                    c.clients.clients.value
                        .isEmpty(),
            ),
        )
    }

    private var hintAutoHides = true

    private fun setHintVisible(
        visible: Boolean,
        autoHide: Boolean = true,
    ) {
        hintVisible = visible
        hintAutoHides = autoHide
        // The hint covers the corner of the clock, so the clock steps aside for as long as it is up. This also
        // holds for a hint asked for through `POST /api/v1/pairing/code`.
        clock.hidden = visible
        caption.hidden = visible
        hint.visibility = if (visible) View.VISIBLE else View.GONE
        main.removeCallbacks(hideHint)
        if (visible && autoHide) main.postDelayed(hideHint, HINT_MS)
        syncPairingShown()
        updateHint()
        updateEmpty()
    }

    /** The caption's place next to the clock when the two share a corner ([cornerOffsets]). */
    private fun updateCaptionOffsets() {
        val s = settings ?: return
        val clockView = findViewById<View>(R.id.clock)
        val gap = (CAPTION_GAP_DP * resources.displayMetrics.density).toInt()
        caption.setOffsets(cornerOffsets(s.clock.position, s.clock.enabled, clockView.height, s.caption.position, gap))
    }

    private fun updateHint() {
        val c = core ?: return
        val s = settings ?: return
        hintName.text = s.name
        hintAddress.text =
            when {
                c.settings.localOnly.value -> text(R.string.hint_local_only)
                else -> c.adminUrl()?.let { "${text(R.string.hint_address)}: $it" } ?: unreachable(c)
            }
        val shown = c.pairing.display.value
        val localOnly = c.settings.localOnly.value
        hintCodeBox.visibility = if ((shown.code != null || shown.codeLocked) && !localOnly) View.VISIBLE else View.GONE
        showCode(hintCode, shown, HINT_CODE_SP)
        showQr(hintQr, shown.url.takeIf { !localOnly })
        hintPause.text = if (c.slideshow.paused.value) text(R.string.hint_resume) else text(R.string.hint_pause)
        val ready =
            c.update.state.value
                .takeIf { it.phase == UpdatePhase.READY }
                ?.readyVersion
        hintUpdate.visibility = if (ready != null) View.VISIBLE else View.GONE
        ready?.let { hintUpdate.text = text(R.string.hint_update, it) }
    }

    /** Why there is no address to show: no network, or the port could not be bound (spec "Server port unavailable"). */
    private fun unreachable(c: FrameCore) =
        if (c.serverState.value is ServerState.Failed) text(R.string.hint_port_taken) else text(R.string.hint_no_network)

    /** Safe mode: the empty state as a static notice with the address, the pairing code while nobody is paired. */
    private fun showSafeMode() {
        showingEmpty = true
        loading.visibility = View.GONE
        emptyState.visibility = View.VISIBLE
        findViewById<TextView>(R.id.empty_title).text = text(R.string.safe_title)
        updateEmpty()
    }

    private fun updateEmpty() {
        val c = core ?: return
        val address = c.adminUrl()
        val localOnly = c.settings.localOnly.value
        val reachable = address != null && !localOnly
        val portTaken = c.serverState.value is ServerState.Failed
        if (safeMode) {
            emptyBody.text = if (reachable) text(R.string.safe_body, address!!) else text(R.string.safe_body_unreachable)
            updateEmptyPairing(c)
            return
        }
        // The real folder: on shared storage as USB shows it; the internal one is not reachable over USB at all.
        val root = c.photoFolder
        val shared = Environment.getExternalStorageDirectory()
        emptyBody.text =
            if (root.absolutePath.startsWith(filesDir.absolutePath)) {
                when {
                    reachable -> text(R.string.empty_body_internal, address!!)
                    localOnly -> text(R.string.empty_local_only_internal)
                    portTaken -> text(R.string.empty_port_taken_internal)
                    else -> text(R.string.empty_no_network_internal)
                }
            } else {
                val folder = if (root.absolutePath.startsWith(shared.absolutePath)) root.relativeTo(shared).path else root.path
                when {
                    reachable -> text(R.string.empty_body, address!!, folder)
                    localOnly -> text(R.string.empty_local_only, folder)
                    portTaken -> text(R.string.empty_port_taken, folder)
                    else -> text(R.string.empty_no_network, folder)
                }
            }
        updateEmptyPairing(c)
    }

    private fun updateEmptyPairing(c: FrameCore) {
        val shown = c.pairing.display.value
        // Pairing appears in the empty state only as long as no device is paired, and not while the hint is up:
        // the hint shows the same code and QR code, and the two would be drawn on top of each other.
        val pairing =
            pairingInEmptyState(
                localOnly = c.settings.localOnly.value,
                hintVisible = hintVisible,
                noClients =
                    c.clients.clients.value
                        .isEmpty(),
            )
        showCode(emptyCode, shown, EMPTY_CODE_SP)
        emptyCode.visibility = if (pairing && (shown.code != null || shown.codeLocked)) View.VISIBLE else View.GONE
        emptyCodeLabel.visibility = emptyCode.visibility
        showQr(emptyQr, shown.url.takeIf { pairing })
    }

    /** The code in groups of three, or the lockout in its place at a smaller size and without the code's letter spacing. */
    private fun showCode(
        view: TextView,
        shown: PairingDisplay,
        sizeSp: Float,
    ) {
        if (shown.codeLocked) {
            view.text = text(R.string.code_locked)
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp * LOCKED_TEXT_SCALE)
            view.letterSpacing = 0f
        } else {
            view.text = shown.code?.chunked(3)?.joinToString(" ") ?: ""
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            view.letterSpacing = CODE_LETTER_SPACING
        }
    }

    /** Shows the QR code for [url] above the label of [view], or hides it for `null`. Renders only when the URL changes. */
    private fun showQr(
        view: TextView,
        url: String?,
    ) {
        view.visibility = if (url != null) View.VISIBLE else View.GONE
        if (url == null) return
        if (url != qrUrl) {
            // The whole screen, system bars included: 40 % of the short side as the frame shows it.
            val metrics =
                DisplayMetrics().also {
                    @Suppress("DEPRECATION")
                    windowManager.defaultDisplay.getRealMetrics(it)
                }
            qrImage = QrBitmap.render(QrMatrix.encode(url), QrBitmap.minSide(metrics.widthPixels, metrics.heightPixels))
            qrUrl = url
        }
        val bitmap = qrImage!!
        if ((view.compoundDrawables[1] as? BitmapDrawable)?.bitmap !== bitmap) {
            // Whole pixels per module, drawn 1:1 without smoothing.
            val drawable =
                BitmapDrawable(resources, bitmap).apply {
                    isFilterBitmap = false
                    setAntiAlias(false)
                    setBounds(0, 0, bitmap.width, bitmap.height)
                }
            view.setCompoundDrawables(null, drawable, null, null)
        }
    }

    /** Inter by role on the hint and the empty state; the clock and the caption set theirs ([FrameType]). */
    private fun applyTypefaces() {
        FrameType.apply(FrameType.Weight.SEMIBOLD, hintName, findViewById(R.id.empty_title))
        FrameType.apply(
            FrameType.Weight.REGULAR,
            loading,
            hintAddress,
            hintUpdate,
            findViewById(R.id.hint_code_label),
            hintQr,
            emptyBody,
            emptyCodeLabel,
            emptyQr,
        )
        FrameType.apply(FrameType.Weight.MEDIUM, hintCode, emptyCode, hintPause)
        FrameType.tabular(hintCode, emptyCode)
    }

    /**
     * Landscape: the QR code to the right of the empty state's text and at the end of the hint row.
     * Portrait: the QR code above both. In landscape the text column has a weight, so that the row measures the QR code
     * first and the text wraps into the rest, however few dp the screen has (spec `slideshow-display`, "QR code next to
     * the text of the empty state").
     */
    private fun arrangeForOrientation() {
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        if (arrangedPortrait == portrait) return
        arrangedPortrait = portrait
        emptyState.orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        emptyState.removeView(emptyQr)
        emptyState.addView(emptyQr, if (portrait) 0 else 1)
        findViewById<View>(R.id.empty_text).layoutParams =
            if (portrait) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            } else {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        (hintQr.parent as LinearLayout).removeView(hintQr)
        if (portrait) hint.addView(hintQr, 0) else hintRow.addView(hintQr)
    }

    /** The start page of Android's settings in a task of its own, cleared each time; `null` without an activity for it. */
    private fun androidSettingsIntent(): Intent? =
        Intent(AndroidSettings.ACTION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .takeIf(::resolves)

    /** Whether the device has an activity for [intent] (spec `kiosk-host`, "System screen that cannot be opened"). */
    private fun resolves(intent: Intent): Boolean = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null

    /**
     * Opens the system screen [intent] of the device menu with a system-screen record for [reason]. A start that fails
     * withdraws the record and leaves the slideshow in front (spec `kiosk-host`, "System screen that cannot be opened").
     */
    private fun openSystemScreen(
        core: FrameCore,
        reason: String,
        intent: Intent,
    ) {
        core.systemScreenOpened(reason)
        try {
            startActivity(intent)
        } catch (e: RuntimeException) {
            // Gone between the check and the start, or refused by the system: nothing opened, so nothing is held.
            core.systemScreenClosed()
            core.log.w("app", "The system screen ($reason) could not be opened: ${e.message}")
        }
    }

    private fun openDeviceMenu() {
        val c = core ?: return
        if (menuOpen) return
        menuOpen = true
        val localOnly = c.settings.localOnly.value
        val power = (application as FrameApp).displayPower
        val admin = power.available
        val brightness = (application as FrameApp).screenBrightness
        val update = c.update.state.value
        // A list of entries: "Start normally" only in safe mode (spec `kiosk-host`, "Leaving safe mode"), the update
        // only while one is ready (spec `app-update`, "Ready update on the frame").
        val entries =
            listOfNotNull(
                (text(R.string.menu_start_normally) to { c.leaveSafeMode("menu") }).takeIf { c.health.safe },
                text(if (localOnly) R.string.menu_local_only_on else R.string.menu_local_only_off) to {
                    c.setLocalOnly(!localOnly).also { updateHint() }
                },
                // Withdrawing device administration opens no screen; allowing it needs Android's screen for it.
                if (admin) {
                    text(R.string.menu_admin_on) to { confirmAdminOff(power) }
                } else {
                    power.activationIntent(text(R.string.admin_explanation)).takeIf(::resolves)?.let { intent ->
                        // The Frameo's firmware may end the app when another activity starts: a planned end, not a crash.
                        text(R.string.menu_admin_off) to { openSystemScreen(c, "device administration", intent) }
                    }
                },
                brightness.permissionIntent()?.takeIf(::resolves)?.let { intent ->
                    text(if (brightness.available) R.string.menu_brightness_on else R.string.menu_brightness_off) to {
                        // As for device administration, the Frameo's firmware may end the app when the screen opens.
                        openSystemScreen(c, "brightness permission", intent)
                    }
                },
                // Android's settings (spec `kiosk-host`, "Android settings from the device menu"), also in safe mode.
                androidSettingsIntent().takeIf { c.androidSettingsOffered }?.let { intent ->
                    text(R.string.menu_android_settings) to { openSystemScreen(c, "android settings", intent) }
                },
                text(R.string.menu_reset) to { confirmReset(c) },
                (text(R.string.menu_update, update.readyVersion.orEmpty()) to { installUpdate(c) })
                    .takeIf { update.phase == UpdatePhase.READY },
                text(R.string.menu_info) to { showInfo(c) },
            )
        showImmersive(
            AlertDialog
                .Builder(this, R.style.Theme_OpenFrame_Dialog)
                .setTitle(text(R.string.menu_title))
                .setItems(entries.map { it.first }.toTypedArray()) { _, which -> entries[which].second() }
                .setNegativeButton(text(R.string.menu_close), null)
                .setOnDismissListener {
                    menuOpen = false
                    enterImmersive()
                },
        )
    }

    /**
     * Opens Android's installation dialog for the ready update, or says why not (design decision 9). Never opens the
     * system settings, which would leave the kiosk; [FrameCore.update] does the file work on its own scope.
     */
    private fun installUpdate(c: FrameCore) {
        val notice =
            when (c.update.install(null)) {
                InstallRequest.Accepted -> return
                InstallRequest.NotAllowed -> R.string.update_not_allowed
                InstallRequest.InProgress -> R.string.update_in_progress
                InstallRequest.NotReady, InstallRequest.Cooldown -> R.string.update_not_ready
            }
        showImmersive(
            AlertDialog
                .Builder(this, R.style.Theme_OpenFrame_Dialog)
                .setMessage(text(notice))
                .setPositiveButton(text(R.string.menu_close), null)
                .setOnDismissListener { enterImmersive() },
        )
    }

    private fun confirmReset(c: FrameCore) {
        showImmersive(
            AlertDialog
                .Builder(this, R.style.Theme_OpenFrame_Dialog)
                .setMessage(text(R.string.confirm_reset))
                .setPositiveButton(text(R.string.confirm_reset_yes)) { _, _ ->
                    c.resetAllPairings()
                    setHintVisible(true, autoHide = false)
                }.setNegativeButton(text(R.string.cancel), null)
                .setOnDismissListener { enterImmersive() },
        )
    }

    /** Ends device administration after asking: the display schedule stops, and openframe can be uninstalled. */
    private fun confirmAdminOff(power: AndroidDisplayPower) {
        showImmersive(
            AlertDialog
                .Builder(this, R.style.Theme_OpenFrame_Dialog)
                .setMessage(text(R.string.confirm_admin_off))
                .setPositiveButton(text(R.string.confirm_admin_off_yes)) { _, _ -> power.deactivate() }
                .setNegativeButton(text(R.string.cancel), null)
                .setOnDismissListener { enterImmersive() },
        )
    }

    private fun showInfo(c: FrameCore) {
        val message =
            text(
                R.string.info_text,
                c.platform.appVersion,
                c.platform.model,
                c.platform.androidVersion,
                c.adminUrl() ?: unreachable(c),
                c.identity.id,
            )
        showImmersive(
            AlertDialog
                .Builder(this, R.style.Theme_OpenFrame_Dialog)
                .setTitle(text(R.string.menu_info))
                .setMessage(message)
                .setPositiveButton(text(R.string.menu_close), null)
                .setOnDismissListener { enterImmersive() },
        )
    }

    /**
     * Shows a dialog without the system bars. A dialog window gets focus first, which would make the
     * navigation bar appear, so it is shown unfocused, made immersive and only then focused.
     */
    @Suppress("DEPRECATION")
    private fun showImmersive(builder: AlertDialog.Builder) {
        val dialog = builder.create()
        val window = dialog.window
        window?.let { w -> w.callback = reportingTouches(w.callback) { core?.display?.userActivity() } }
        window?.setFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        dialog.show()
        window?.decorView?.systemUiVisibility = IMMERSIVE_FLAGS
        window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }

    @Suppress("DEPRECATION")
    private fun enterImmersive() {
        window.decorView.systemUiVisibility = IMMERSIVE_FLAGS
    }

    /** Language on the frame, the same as for the core's place names; it changes without restart. */
    private fun locale(language: FrameLanguage): Locale = language.locale((application as FrameApp).core.platform)

    private fun localizedResources(locale: Locale): Resources {
        val config = Configuration(resources.configuration)
        config.setLocale(locale)
        return createConfigurationContext(config).resources
    }

    private fun text(
        id: Int,
        vararg args: Any,
    ): String = (localized ?: resources).getString(id, *args)

    /** Whether [event], in the coordinates of the window, lies on this view. */
    private fun View.covers(event: MotionEvent): Boolean {
        val (left, top) = IntArray(2).also(::getLocationInWindow)
        return event.x >= left && event.x < left + width && event.y >= top && event.y < top + height
    }

    private inner class GestureListener : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            // The button has taken the tap already (spec `slideshow-display`, "Pause button in the hint").
            if (hintPause.isShown && hintPause.covers(e)) return true
            val requested =
                core
                    ?.pairing
                    ?.display
                    ?.value
                    ?.requested == true
            setHintVisible(!hintVisible, autoHide = !requested)
            return true
        }

        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float,
        ): Boolean {
            if (abs(velocityX) < abs(velocityY)) return false
            val slideshow = core?.slideshow ?: return false
            if (velocityX < 0) slideshow.next() else slideshow.previous()
            return true
        }
    }

    private companion object {
        const val OVERLAY_Z = 10f
        const val VIDEO_Z = 2f
        const val DARK_Z = 20f
        const val DARK_BRIGHTNESS = 0.01f
        const val CAPTION_GAP_DP = 8f
        const val HINT_MS = 8_000L
        const val JUDGE_DELAY_MS = 5_000L

        @Suppress("DEPRECATION")
        const val IMMERSIVE_FLAGS =
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        const val REIMMERSE_MS = 3_000L

        /** How long a window in the other format than the requested one waits before it counts (design decision 2). */
        const val ORIENTATION_SETTLE_MS = 2_000L
        const val CORNER_PRESS_MS = 3_000L
        const val CORNER_FRACTION = 0.15f
        const val HINT_CODE_SP = 34f
        const val EMPTY_CODE_SP = 44f

        /** As in the style `FrameText.Code`. */
        const val CODE_LETTER_SPACING = 0.2f

        /** "Code locked" is a word, not six digits, and gets a smaller size than the code. */
        const val LOCKED_TEXT_SCALE = 0.55f
    }
}
