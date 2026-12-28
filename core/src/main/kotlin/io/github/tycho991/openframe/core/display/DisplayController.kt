package io.github.tycho991.openframe.core.display

import io.github.tycho991.openframe.core.log.AppLog
import io.github.tycho991.openframe.core.platform.Clock
import io.github.tycho991.openframe.core.platform.DisplayPower
import io.github.tycho991.openframe.core.platform.NetworkLink
import io.github.tycho991.openframe.core.platform.RawBrightness
import io.github.tycho991.openframe.core.platform.ScreenBrightness
import io.github.tycho991.openframe.core.settings.BrightnessMode
import io.github.tycho991.openframe.core.settings.BrightnessSettings
import io.github.tycho991.openframe.core.settings.DimMode
import io.github.tycho991.openframe.core.settings.Settings
import io.github.tycho991.openframe.core.store.JsonStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZonedDateTime

/** The brightness as `GET /display` reports it (spec `display-brightness` › Brightness in the display state). */
data class BrightnessState(
    val available: Boolean,
    val autoSupported: Boolean,
    /** Android's brightness now in percent. */
    val level: Int,
    val auto: Boolean,
    val dimmed: Boolean,
    /** Today's sun times at the frame's place in dim mode `sun`, `null` in mode `fixed`. */
    val sun: SunTimes? = null,
) {
    companion object {
        /** What [ScreenBrightness.None] reports. */
        val NONE = BrightnessState(available = false, autoSupported = false, level = 100, auto = false, dimmed = false)
    }
}

/** Sunrise and sunset on the current day in the frame's zone, `null` for each that does not occur that day. */
data class SunTimes(
    val sunrise: Instant?,
    val sunset: Instant?,
)

/** The display as `GET /display` reports it. */
data class DisplayState(
    val available: Boolean,
    val on: Boolean,
    val cause: DisplayCause,
    val nextChange: Instant?,
    val brightness: BrightnessState = BrightnessState.NONE,
)

/**
 * What Android had when the dim period began in modes `system` and `auto`, kept across restarts (design decision 5 of
 * `add-display-brightness` and of `sun-dimming`).
 */
@Serializable
data class StoredBrightnessSnapshot(
    val snapshot: Snapshot? = null,
) {
    @Serializable
    data class Snapshot(
        val value: Int,
        val auto: Boolean,
    )
}

/**
 * Switches the display by the schedule, the manual switch and waking (spec `display-schedule`, design decision 4).
 *
 * One coroutine owns the state: it re-evaluates every [TICK_MS] and at once on every event, reading the wall clock and
 * the zone afresh each time. It acts only when the desired state changes and never holds a level, so a display that
 * someone switched off by hand stays off. Screen events are matched against the desired state: one that matches is
 * the frame's own, an on while it wants off is waking, an off while it wants on is switching off by hand.
 *
 * While the display is off by the frame and the network is missing, it asks for the network once a minute and, after
 * ten minutes without it, wakes the display dark for a minute (spec `display-schedule`, Dark wake for the network).
 *
 * The same loop sets Android's brightness by [BrightnessPolicy] (spec `display-brightness`). Like the display it writes
 * only when the decision's edge changes, so that a brightness changed on the device holds until the next edge. During a
 * fade it looks every [FADE_TICK_MS] and writes each new value, until Android's brightness differs from the value it
 * wrote last: then the fade pauses until its phase ends (design decision 4 of `sun-dimming`). [storeBrightness]
 * stores a level a client sets outside a dim period as the brightness with mode `manual`.
 */
class DisplayController(
    private val scope: CoroutineScope,
    private val power: DisplayPower,
    private val settings: StateFlow<Settings>,
    private val clock: Clock,
    private val log: AppLog,
    private val network: NetworkLink = NetworkLink.None,
    private val brightness: ScreenBrightness = ScreenBrightness.None,
    private val snapshots: JsonStore<StoredBrightnessSnapshot>? = null,
    private val storeBrightness: (Int) -> Unit = {},
) {
    private sealed interface Event {
        data class Screen(
            val on: Boolean,
        ) : Event

        data object Availability : Event

        data object Network : Event

        data object Touch : Event

        data object ScheduleChanged : Event

        data object BrightnessChanged : Event

        data object Wake : Event

        data class Hold(
            val untilMono: Long,
            val reason: String,
        ) : Event

        data object Release : Event

        class Manual(
            val on: Boolean?,
            val level: Int?,
            val reply: CompletableDeferred<DisplayState>,
        ) : Event
    }

    private val events = Channel<Event>(Channel.UNLIMITED)
    private val _state = MutableStateFlow(DisplayState(power.available, power.screenOn, DisplayCause.NONE, null))

    val state: StateFlow<DisplayState> = _state.asStateFlow()

    private val _dark = MutableStateFlow(false)

    /**
     * A dark wake: the display is on only so that the system gets the network back. The display shows black at its
     * lowest brightness while it is true; [state] keeps reporting the display off.
     */
    val dark: StateFlow<Boolean> = _dark.asStateFlow()

    /** openframe is a device administrator; without it the manual switch is refused. */
    val available: Boolean get() = power.available

    /** openframe may modify system settings; without it a brightness from a client is refused. */
    val brightnessAvailable: Boolean get() = brightness.available

    // Owned by the loop.
    private var override: Override? = null
    private var wakeUntil: Long? = null

    /** The desired state last acted on, `null` while the frame decides nothing. */
    private var applied: Boolean? = null

    /** The display is off by the frame's own decision, not by hand. */
    private var offByFrame = false
    private var wasAvailable = false

    /** Whether the clock was set at the last evaluation, `null` before the first. */
    private var clockWasSet: Boolean? = null

    /** Monotonic time since which the network is missing while the display is off by the frame, `null` otherwise. */
    private var lostAt: Long? = null
    private var lastRequest: Long? = null

    /** The end of a hold (installation dialog, system screen) on the monotonic clock, `null` without one. */
    private var holdUntil: Long? = null

    /** What the current hold is for, as the log names it. */
    private var holdReason = ""

    /** The end of the current dark wake, `null` outside one. */
    private var darkUntil: Long? = null
    private var lastDarkEnd: Long? = null

    @Volatile
    private var lastTouch: Long? = null

    /** The edge of the brightness decision last written, `null` before the first write or after a forced one. */
    private var brightnessEdge: Any? = null
    private var brightnessWasAvailable = false
    private var brightnessOverride: BrightnessOverride? = null
    private var overrideIds = 0L
    private var snapshot: RawBrightness? = null
    private var brightnessState = BrightnessState.NONE

    /** The frame's own last write, compared with Android's value during a fade. */
    private var lastWritten: RawBrightness? = null

    /** The fade edge on which Android's brightness was changed on the device, `null` without one. */
    private var pausedEdge: Any? = null

    /** A fade runs and is not paused: the loop looks every [FADE_TICK_MS]. */
    private var fading = false
    private var dimMode: DimMode? = null
    private var sunKey: Any? = null
    private var sunTimes: SunTimes? = null

    private val schedule get() = settings.value.displaySchedule

    fun start() {
        power.setListener(
            object : DisplayPower.Listener {
                override fun screenChanged(on: Boolean) {
                    events.trySend(Event.Screen(on))
                }

                override fun availabilityChanged() {
                    events.trySend(Event.Availability)
                }
            },
        )
        network.setListener { events.trySend(Event.Network) }
        scope.launch {
            settings
                .map { it.displaySchedule }
                .distinctUntilChanged()
                .drop(1)
                .collect { events.send(Event.ScheduleChanged) }
        }
        scope.launch {
            settings
                .map { it.brightness }
                .distinctUntilChanged()
                .drop(1)
                .collect { events.send(Event.BrightnessChanged) }
        }
        scope.launch { loop() }
    }

    /** A touch on the display. Moves the end of a waking period; reported at most once a second. */
    fun userActivity() {
        val now = clock.monotonicMillis()
        val last = lastTouch
        if (last != null && now - last < TOUCH_THROTTLE_MS) return
        lastTouch = now
        events.trySend(Event.Touch)
    }

    /**
     * Wakes the display as the power button does (design decision 8 of `app-auto-update`): on, also without device
     * administration; a manual off ends, a manual on stays, and in an off period it stays on for the minutes after waking.
     */
    fun wake() {
        events.trySend(Event.Wake)
    }

    /**
     * Keeps the display on until [untilMono] (monotonic) for [reason], which the log names ("the installation dialog"):
     * in an off period the waking lasts at least that long, a screen-off meanwhile is no manual off, and the system's
     * screen timeout is held off by [DisplayPower.keepOn]. A second hold replaces the first.
     */
    fun hold(
        untilMono: Long,
        reason: String,
    ) {
        events.trySend(Event.Hold(untilMono, reason))
    }

    /**
     * Ends a [hold]: in an off period the display stays on for the minutes after waking. The decision the frame acted
     * on stays, so a display that someone switched off during the hold is not switched on again.
     */
    fun release() {
        events.trySend(Event.Release)
    }

    /** The manual switch. The caller checks [available] first. Answers with the state after switching. */
    suspend fun setManual(on: Boolean): DisplayState = set(on, null)

    /**
     * The manual switch and a brightness from a client, either or both (spec `display-brightness` › Brightness now).
     * The caller checks [available] and [brightnessAvailable] first. Answers with the state after both.
     */
    suspend fun set(
        on: Boolean?,
        level: Int?,
    ): DisplayState {
        val reply = CompletableDeferred<DisplayState>()
        events.send(Event.Manual(on, level, reply))
        return reply.await()
    }

    /** Looks again at once at what may have changed outside, e.g. the permission after the system's screen for it. */
    fun recheck() {
        events.trySend(Event.Availability)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun loop() {
        wasAvailable = power.available
        snapshot = snapshots?.load()?.snapshot?.let { RawBrightness(it.value, it.auto) }
        guarded {
            grace()
            evaluate()
        }
        while (scope.isActive) {
            // `select` takes an event or times out, never both: a timeout around `receive` could drop an event
            // already taken from the channel, and a manual switch would then never be answered.
            val event =
                select<Event?> {
                    events.onReceive { it }
                    onTimeout(if (fading) FADE_TICK_MS else TICK_MS) { null }
                }
            guarded { handle(event) }
            if (event is Event.Manual) event.reply.complete(_state.value)
        }
    }

    /** One failing step, e.g. a switch the firmware refuses, is logged; the loop goes on and tries again next time. */
    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.e(TAG, "Display step failed", e)
        }
    }

    private fun handle(event: Event?) {
        when (event) {
            null, Event.Availability, Event.Network, Event.BrightnessChanged -> {}

            is Event.Screen -> {
                screenChanged(event.on)
            }

            Event.Touch -> {
                if (darkUntil != null) {
                    // A touch on the black display wakes it as the power button would.
                    endDark("touch", switchOff = false)
                    woken()
                } else if (wakeUntil != null) {
                    wakeUntil = clock.monotonicMillis() + wakeMillis()
                }
            }

            Event.ScheduleChanged -> {
                grace()
            }

            is Event.Manual -> {
                event.level?.let(::manualBrightness)
                event.on?.let(::manual)
            }

            Event.Wake -> {
                if (darkUntil != null) endDark("woken", switchOff = false)
                power.turnOn()
                woken()
            }

            is Event.Hold -> {
                log.i(TAG, "Display held on for ${event.reason}")
                holdUntil = event.untilMono
                holdReason = event.reason
                power.keepOn(true, (event.untilMono - clock.monotonicMillis()).coerceAtLeast(0))
            }

            Event.Release -> {
                endHold()
            }
        }
        val available = power.available
        if (available && !wasAvailable) grace()
        wasAvailable = available
        evaluate()
    }

    private fun decide(): Decision =
        DisplayPolicy.decide(
            DisplayInputs(schedule, power.available, override, wakeUntil),
            clock.now(),
            clock.zone(),
            clock.monotonicMillis(),
        )

    /** At the start and on changes: a display that is on is not switched off at once, but as after waking. */
    private fun grace() {
        val d = decide()
        if (d.on == false && d.cause == DisplayCause.SCHEDULE && power.screenOn) {
            wakeUntil = clock.monotonicMillis() + wakeMillis()
        }
    }

    private fun screenChanged(on: Boolean) {
        // An event that the screen no longer agrees with is out of date. Android sends one after every boot: the
        // first switch to off is announced as SCREEN_ON, then SCREEN_OFF.
        if (on != power.screenOn) return
        if (darkUntil != null) {
            // The dark wake's own screen-on is not waking. Switched off during it, e.g. by the power button, it is over.
            if (!on) endDark("switched off", switchOff = false)
            return
        }
        if (on && applied == false) {
            woken()
        } else if (!on && applied == true && holdUntil != null) {
            // During a hold (installation dialog, system screen): no manual off, and nothing switches it on again.
            log.i(TAG, "Display switched off during $holdReason")
        } else if (!on && applied == true) {
            // Switched off by hand (the power button or another app): it stays off until the next switching time.
            log.i(TAG, "Display switched off by hand")
            override = Override(false, decide().period)
            wakeUntil = null
            applied = false
            offByFrame = false
        }
    }

    /**
     * Woken, e.g. by the power button: a manual off ends, and in an off period the display stays on a while. A manual on
     * stays (design decision 2 of `core-review-fixes-2`).
     */
    private fun woken() {
        log.i(TAG, "Display woken")
        if (override?.on == false) override = null
        val d = decide()
        if (d.on == false && d.cause == DisplayCause.SCHEDULE) wakeUntil = clock.monotonicMillis() + wakeMillis()
    }

    private fun endHold() {
        if (holdUntil == null) return
        log.i(TAG, "Display hold ended")
        holdUntil = null
        power.keepOn(false, 0)
        val d = decide()
        if (d.period?.on == false && power.available) wakeUntil = clock.monotonicMillis() + wakeMillis()
    }

    private fun manual(on: Boolean) {
        if (!power.available) return
        log.i(TAG, "Display switched ${if (on) "on" else "off"} by a client")
        wakeUntil = null
        override = Override(on, decide().period)
    }

    /**
     * A level from a client: during a dim stretch it holds until that stretch ends; outside one it is stored and
     * written now, also when the stored level is the same, so that it undoes a change on the device.
     */
    private fun manualBrightness(level: Int) {
        if (!brightness.available) return
        val dimStart = BrightnessPolicy.dimStart(schedule, clock.now(), clock.zone())
        // A level in the dim period also ends a running fade (spec `display-schedule` › Dim period by the sun).
        if (dimStart != null) {
            log.i(TAG, "Brightness $level % by a client until the dim period ends")
            brightnessOverride = BrightnessOverride(level, dimStart, ++overrideIds)
        } else {
            log.i(TAG, "Brightness $level % by a client")
            storeBrightness(level)
            brightnessEdge = null
        }
    }

    /** A clock that is set after the start counts as a change of the schedule: at night the grace applies. */
    private fun checkClock() {
        val now = clock.now()
        val set = DisplayPolicy.clockSet(now)
        val was = clockWasSet
        clockWasSet = set
        if (set == was) return
        if (!set) {
            log.i(TAG, "Clock not set ($now): schedule paused")
        } else if (was == false) {
            log.i(TAG, "Clock set: schedule applies")
            grace()
        }
    }

    private fun evaluate() {
        checkClock()
        val available = power.available
        val mono = clock.monotonicMillis()
        holdUntil?.let { if (it <= mono) endHold() }
        // During a hold the waking lasts at least until its end.
        holdUntil?.let { until -> wakeUntil = maxOf(wakeUntil ?: until, until) }
        wakeUntil?.let { if (it <= mono) wakeUntil = null }
        val d = decide()
        if (override != null && d.cause != DisplayCause.MANUAL) override = null
        if (d.period?.on != false || !available) wakeUntil = null
        if (!available) override = null
        guarded { evaluateBrightness() }
        // The state is published before switching, so that it is current even when the switch throws.
        publish(d)
        try {
            if (d.on != applied) apply(d)
            keepReachable()
        } finally {
            publish(d)
        }
    }

    /** A display on for a dark wake counts as off: the API reports the decision, and the slideshow keeps resting. */
    private fun publish(d: Decision) {
        _state.value = DisplayState(power.available, power.screenOn && darkUntil == null, d.cause, d.nextChange, brightnessState)
    }

    private fun decideBrightness(
        stored: BrightnessSettings,
        available: Boolean,
    ) = BrightnessPolicy.decide(BrightnessInputs(stored, schedule, available, brightnessOverride, snapshot), clock.now(), clock.zone())

    private fun evaluateBrightness() {
        val available = brightness.available
        // At the start and when the permission comes (back), the frame applies its brightness once.
        if (available && !brightnessWasAvailable) brightnessEdge = null
        brightnessWasAvailable = available
        logDimMode()
        val stored = settings.value.brightness
        var d = decideBrightness(stored, available)
        if (d.dimmed && stored.mode != BrightnessMode.MANUAL && snapshot == null) {
            // The day brightness of modes `system` and `auto`: Android's value when the dim period began, or now if
            // the period began without one (design decision 5 of `sun-dimming`).
            saveSnapshot(brightness.read())
            d = decideBrightness(stored, available)
        }
        brightnessOverride?.let { if (it.start != d.dimStart) brightnessOverride = null }
        val edge = d.edge
        if (edge != null && edge != brightnessEdge) {
            pausedEdge = null
            if (applyBrightness(d, stored.mode, first = true)) brightnessEdge = edge
        } else if (edge != null && d.fading && pausedEdge != edge) {
            val last = lastWritten
            if (last != null && brightness.read() != last) {
                log.i(TAG, "Fade paused: the brightness was changed on the device")
                pausedEdge = edge
            } else if ((d.target as? BrightnessTarget.Raw)?.value != last?.value) {
                applyBrightness(d, stored.mode, first = false)
            }
        }
        fading = d.fading && edge != null && edge == brightnessEdge && pausedEdge != edge
        val raw = brightness.read()
        brightnessState =
            BrightnessState(available, brightness.autoSupported, BrightnessScale.toLevel(raw.value), raw.auto, d.dimmed, sunTimes())
    }

    /** The log names the dim mode when it changes, never the place. */
    private fun logDimMode() {
        val mode = schedule.dimMode
        if (mode == dimMode) return
        dimMode = mode
        log.i(TAG, "Dim mode ${if (mode == DimMode.SUN) "sun" else "fixed"}")
    }

    /** Today's sun times in dim mode `sun`, computed once a day and place. */
    private fun sunTimes(): SunTimes? {
        val place = schedule.place
        if (schedule.dimMode != DimMode.SUN || place == null) return null
        val zone = clock.zone()
        val today = ZonedDateTime.ofInstant(clock.now(), zone).toLocalDate()
        val key = Triple(today, zone, place)
        if (key != sunKey) {
            val crossings = SolarPosition.crossings(today, zone, place.latitude, place.longitude, SolarPosition.SUNRISE)
            sunTimes = SunTimes(crossings.firstOrNull { it.rising }?.at, crossings.firstOrNull { !it.rising }?.at)
            sunKey = key
        }
        return sunTimes
    }

    /**
     * Writes [d]; `false` if the write failed, so that the next evaluation tries again. Only the [first] write of an
     * edge is logged: a fade writes up to a few hundred times.
     */
    private fun applyBrightness(
        d: BrightnessDecision,
        mode: BrightnessMode,
        first: Boolean,
    ): Boolean {
        if (!d.dimmed && mode != BrightnessMode.SYSTEM && snapshot != null) saveSnapshot(null)
        val written =
            when (val target = d.target) {
                null -> {
                    true
                }

                is BrightnessTarget.Level -> {
                    log.i(TAG, "Brightness ${target.level} %${if (d.dimmed) " (dimmed)" else ""}")
                    write(RawBrightness(BrightnessScale.toRaw(target.level), auto = false))
                }

                is BrightnessTarget.Raw -> {
                    if (first) {
                        val by = if (schedule.dimMode == DimMode.SUN) "by the sun" else "from the dim time"
                        log.i(TAG, "Brightness fading $by, now ${BrightnessScale.toLevel(target.value)} %")
                    }
                    write(RawBrightness(target.value, auto = false))
                }

                BrightnessTarget.Auto -> {
                    log.i(TAG, "Brightness automatic")
                    write(brightness.read().copy(auto = true))
                }

                is BrightnessTarget.Restore -> {
                    log.i(TAG, "Brightness back to Android's setting before dimming")
                    write(target.raw).also { if (it) saveSnapshot(null) }
                }
            }
        if (!written) log.w(TAG, "Brightness could not be set")
        return written
    }

    /** Android already at [raw] needs no write: an edge that lands on the last step of a fade writes nothing. */
    private fun write(raw: RawBrightness): Boolean {
        val written = brightness.read() == raw || brightness.write(raw)
        if (written) lastWritten = raw
        return written
    }

    private fun saveSnapshot(raw: RawBrightness?) {
        snapshot = raw
        snapshots?.save(StoredBrightnessSnapshot(raw?.let { StoredBrightnessSnapshot.Snapshot(it.value, it.auto) }))
    }

    /**
     * While the display is off by the frame and the network is missing: asks for it once a minute and, ten minutes
     * after it was lost or after the last dark wake, wakes the display dark for a minute (design decisions 2 and 3).
     */
    private fun keepReachable() {
        val mono = clock.monotonicMillis()
        darkUntil?.let { end ->
            when {
                // On by a decision now, e.g. the manual switch: the display stays on.
                applied != false -> endDark("display on", switchOff = false)

                network.connected -> endDark("network back", switchOff = true)

                end <= mono -> endDark("after a minute", switchOff = true)
            }
        }
        val off = applied == false && (!power.screenOn || darkUntil != null)
        if (!off || network.connected) {
            lostAt = null
            lastRequest = null
            lastDarkEnd = null
            return
        }
        val since =
            lostAt ?: mono.also {
                lostAt = it
                log.i(TAG, "Network lost while the display is off: asking for a reconnect")
            }
        if (darkUntil == null && mono - (lastDarkEnd ?: since) >= DARK_WAKE_AFTER_MS) startDark(mono)
        val last = lastRequest
        if (last == null || mono - last >= RECONNECT_MS) {
            lastRequest = mono
            network.requestReconnect()
        }
    }

    private fun startDark(mono: Long) {
        log.i(TAG, "Dark wake for the network")
        // Black before the display lights up.
        _dark.value = true
        darkUntil = mono + DARK_WAKE_MS
        power.turnOn()
    }

    /** Ends the dark wake. A switch off that throws leaves it running, so the next evaluation tries again. */
    private fun endDark(
        reason: String,
        switchOff: Boolean,
    ) {
        if (switchOff && power.screenOn) power.turnOff()
        log.i(TAG, "Dark wake ended ($reason)")
        darkUntil = null
        lastDarkEnd = clock.monotonicMillis()
        _dark.value = false
    }

    /** Switches to [d]; it counts as applied only when the switch did not throw, so a failed one is tried again. */
    private fun apply(d: Decision) {
        when (d.on) {
            true -> {
                offByFrame = false
                if (!power.screenOn) {
                    log.i(TAG, "Display on (${d.cause.api})")
                    power.turnOn()
                }
            }

            false -> {
                offByFrame = true
                if (power.screenOn) {
                    log.i(TAG, "Display off (${d.cause.api})")
                    if (!power.turnOff()) log.w(TAG, "Display could not be switched off")
                }
            }

            null -> {
                // The frame stops deciding: a display it switched off itself comes back on, once.
                if (offByFrame && !power.screenOn) {
                    log.i(TAG, "Display on, the frame no longer switches it")
                    power.turnOn()
                }
                offByFrame = false
            }
        }
        applied = d.on
    }

    private fun wakeMillis(): Long = schedule.wakeMinutes * 60_000L

    companion object {
        /**
         * The re-evaluation interval. Besides the schedule, the tick also catches the end of device administration:
         * Android sends the disable broadcast while the admin is still active, so the availability event reads a stale
         * value and the next tick sees the loss. Replacing the tick by deadlines needs a delayed recheck after an
         * availability event.
         */
        const val TICK_MS = 30_000L

        /** The re-evaluation interval while a fade runs (spec `display-schedule` › Smooth fades). */
        const val FADE_TICK_MS = 5_000L
        private const val TOUCH_THROTTLE_MS = 1_000L
        private const val RECONNECT_MS = 60_000L
        private const val DARK_WAKE_AFTER_MS = 10 * 60_000L
        private const val DARK_WAKE_MS = 60_000L
        private const val TAG = "display"
    }
}
